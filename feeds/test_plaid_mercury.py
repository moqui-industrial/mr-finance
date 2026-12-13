import json
import unittest
from decimal import Decimal
from unittest.mock import Mock

from plaid_mercury import Link, PlaidError, client, exact, snapshot

BIG = '1234567890123456789012345678901234567890.00000001'
ACCOUNTS = {'item': {'institution_id': 'm'}, 'accounts': [
    {'account_id': i, 'name': i, 'type': 'depository',
     'balances': {'current': Decimal(BIG), 'available': 0, 'iso_currency_code': 'USD'}}
    for i in ['a', 'b']]}


def tx(name, value, **other):
    return dict({'account_id': 'a', 'transaction_id': name, 'date': '2026-01-01', 'name': name,
                 'pending': False, 'amount': Decimal(value), 'iso_currency_code': 'USD'}, **other)


def page(cursor, added=(), modified=(), removed=(), more=False):
    return dict(added=list(added), modified=list(modified), removed=list(removed), next_cursor=cursor, has_more=more)


class MercuryTests(unittest.TestCase):
    def test_amounts(self):
        values = [BIG, '-' + BIG, '0', '0.00000000000000000001', '-0.01']
        rows = [tx(str(i), v, account_id='b' if i else 'a') for i, v in enumerate(values)]
        call = Mock(side_effect=[ACCOUNTS, page('1', rows)])
        result = snapshot(call, 'token', 'm', {})
        self.assertEqual(result['accounts']['b']['balance'], BIG)
        self.assertEqual(result['accounts']['a']['available'], '0')
        self.assertEqual([r['amount'] for r in result['rows'].values()],
                         ['-' + BIG, BIG, '0', '-0.00000000000000000001', '0.01'])
        with self.assertRaises(PlaidError):
            exact('NaN')

    def test_replay_pending_and_removal(self):
        first = page('x', [tx('p', '2', pending=True), tx('old', '1')])
        posted = tx('posted', '3', pending_transaction_id='p')
        call = Mock(side_effect=[ACCOUNTS, first, ACCOUNTS, page('y', [posted], more=True),
                                 page('z', modified=[tx('posted', '4')], removed=[{'transaction_id':'old'}]),
                                 ACCOUNTS, page('z', [tx('posted', '4')])])
        saved = snapshot(call, 'token', 'm', {})
        self.assertTrue(saved['rows']['p']['pending'])
        for _ in range(2):
            saved = snapshot(call, 'token', 'm', saved)
            self.assertEqual(list(saved['rows']), ['posted'])
            self.assertEqual(saved['rows']['posted']['amount'], '-4')

    def test_restart_from_original_cursor(self):
        saved = {'cursor': 'previous', 'rows': {}}
        call = Mock(side_effect=[ACCOUNTS, page('next', [tx('discard','1')], more=True),
                                 PlaidError('TRANSACTIONS_SYNC_MUTATION_DURING_PAGINATION'), page('final')])
        self.assertEqual(snapshot(call, 'token', 'm', saved)['rows'], {})
        self.assertEqual(call.call_args.kwargs['cursor'], 'previous')
        self.assertEqual(saved, {'cursor': 'previous', 'rows': {}})

    def test_hosted_link(self):
        search = {'institutions': [{'name':'Mercury', 'institution_id':'m', 'products':['transactions']}]}
        start = {'hosted_link_url':'https://secure.plaid.com/hl/test', 'link_token':'test'}
        def finish(bank):
            result = {'institution':{'institution_id':bank}, 'public_token':'public'}
            return {'link_sessions':[{'results':{'item_add_results':[result]}}]}
        call = Mock(side_effect=[search,start,finish('other'),finish('m'),{'access_token':'private'},
                                 ACCOUNTS,page('cursor'),{}])
        store = Mock()
        link = Link(call, 'user', store)
        link.start('m')
        self.assertEqual(call.call_args.kwargs['products'], ['transactions'])
        with self.assertRaises(PlaidError):
            link.finish()
        store.assert_not_called()
        self.assertNotIn('private', json.dumps(link.finish()))
        link.disconnect()
        store.assert_called_with(None)
        self.assertIsNone(link.item)
        self.assertEqual(link.saved, {})
        self.assertEqual(call.call_args.args[0], 'item/remove')

    def test_read_only(self):
        with self.assertRaises(PlaidError):
            client('production','fake','fake')('transfer/create')
        with self.assertRaises(PlaidError):
            snapshot(Mock(return_value=ACCOUNTS), 'token', 'other', {})


class ViewerLifecycle(unittest.TestCase):
    def setUp(self):
        from plaid_mercury import LocalViewer
        self.clock = 100
        self.link = Link(Mock(), 'user', Mock(), {'token':'fixture', 'institution':'m'})
        self.server = LocalViewer(self.link, 'sandbox', clock=lambda: self.clock)
        self.addCleanup(self.server.server_close)

    def post(self, path, key):
        import http.client
        from threading import Thread
        server = self.server
        thread = Thread(target=server.handle_request)
        thread.start()
        with self.subTest(path=path):
            conn = http.client.HTTPConnection(server.host, timeout=5)
            try:
                conn.request('POST', path, '{}', {'Origin':'http://' + server.host, 'X-Viewer':key})
                response = conn.getresponse()
                self.assertEqual(response.getheader('Cache-Control'), 'no-store')
                body = response.read()
                self.assertNotIn(b'fixture', body)
                return response.status, json.loads(body or '{}')
            finally:
                conn.close()
                thread.join()

    def test_single_launch_and_close(self):
        launch = self.server.launch
        status, session = self.post('/open', launch)
        self.assertEqual(status, 200)
        self.assertIsNone(self.server.launch)
        self.assertEqual(self.post('/open', launch)[0], 403)
        key = session['key']
        self.assertTrue(self.post('/state', key)[1]['connected'])
        self.link.saved = {'rows': {'sample': {}}}
        self.assertEqual(self.post('/close', key)[0], 200)
        self.assertIsNone(self.server.key)
        self.assertEqual(self.link.saved, {})
        self.assertFalse(self.server.valid('/state', key))

    def test_expiry_is_enforced_by_server(self):
        key = self.post('/open', self.server.launch)[1]['key']
        self.clock += 599
        self.assertEqual(self.post('/state', key)[0], 200)
        self.clock += 600
        self.assertEqual(self.post('/refresh', key)[0], 403)
        self.link.call.assert_not_called()

    def test_expired_response_is_discarded(self):
        key = self.post('/open', self.server.launch)[1]['key']
        def delayed():
            self.clock += 610
            self.link.saved = {'rows': {'private': {}}}
            return self.link.saved
        self.link.refresh = delayed
        self.assertEqual(self.post('/refresh', key), (403, {}))
        self.assertEqual(self.link.saved, {})

    def test_browser_does_not_inherit_developer_settings(self):
        import os
        from unittest.mock import patch
        from plaid_mercury import main
        env = dict(PLAID_CLIENT_ID='client', PLAID_PRODUCTION_SECRET='private', PLAID_SANDBOX_SECRET='test')
        def launch(url):
            self.assertTrue(url.startswith('http://127.0.0.1:'))
            self.assertFalse(set(env).intersection(os.environ))
            return True
        with patch.dict(os.environ, env), patch('sys.argv',['viewer']), patch('webbrowser.open',launch), \
                patch('plaid_mercury.LocalViewer.run',side_effect=KeyboardInterrupt), \
                patch('plaid_mercury.connection',return_value=self.link):
            main()
        self.link.call.assert_called_once_with('item/remove',access_token='fixture')
