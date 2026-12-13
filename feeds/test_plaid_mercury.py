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
