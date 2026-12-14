import base64
import json
from http.client import HTTPConnection
from threading import Thread
import time
import unittest
from unittest.mock import Mock
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.exceptions import InvalidSignature
from mobile import Handler, Mobile, Server
from plaid_mercury import PlaidError
from test_plaid_mercury import ACCOUNTS, BIG, page, tx


def b64(data):
    return base64.b64encode(data).decode()


class MobileTest(unittest.TestCase):
    def setUp(self):
        self.key = ec.generate_private_key(ec.SECP256R1())
        self.provider = Mock()
        self.save = Mock()
        self.api = Mobile("https://example.invalid", "production",
                          {"invite": {"code": "once", "until": time.time()+600}, "user": "opaque"},
                          self.save, self.provider)
        self.request("pair", code="once")

    def packet(self, action, book="personal", nonce=None, **args):
        device = self.key.public_key().public_bytes(serialization.Encoding.DER,
                                                    serialization.PublicFormat.SubjectPublicKeyInfo)
        raw = json.dumps(dict(origin=self.api.origin, action=action, args=dict(args, book=book),
                              nonce=nonce or self.api.challenge()["nonce"], device=b64(device))).encode()
        return dict(body=b64(raw), signature=b64(self.key.sign(raw, ec.ECDSA(hashes.SHA256()))))

    def request(self, *a, **kw):
        return self.api.handle(self.packet(*a, **kw))

    def test_pair_once_signatures_replay_and_isolation(self):
        with self.assertRaises(PlaidError):
            self.request("pair", code="once")
        once = self.packet("refresh")
        self.assertEqual(self.api.handle(once), {"sandbox": False})
        with self.assertRaises(PermissionError):
            self.api.handle(once)
        tampered = self.packet("refresh")
        tampered["body"] = b64(base64.b64decode(tampered["body"]).replace(b"personal",b"company"))
        with self.assertRaises(InvalidSignature):
            self.api.handle(tampered)
        self.key = ec.generate_private_key(ec.SECP256R1())
        with self.assertRaises(PermissionError):
            self.request("refresh")
        self.provider.assert_not_called()

    def begin(self, institution="m"):
        self.provider.side_effect = [
            {"institutions": [{"name":"Mercury","institution_id":"m","products":["transactions"]}]},
            {"link_token":"link"}, {"access_token":"private"}, {"item":{"institution_id":institution}}, {}
        ]
        result = self.request("start", update=False)
        self.assertEqual(self.provider.call_args.kwargs["products"], ["transactions"])
        self.assertEqual(self.provider.call_args.kwargs["android_package_name"], "org.moqui.mrfinance")
        return result["attempt"]

    def test_link_then_select_more_without_second_exchange(self):
        attempt = self.begin()
        with self.assertRaises(PlaidError):
            self.request("finish", book="company", attempt=attempt, public="temp")
        self.request("finish", attempt=attempt, public="temp")
        self.assertEqual(self.request("refresh", book="company"), {"sandbox": False})
        with self.assertRaises(PlaidError):
            self.request("start", update=False)
        self.provider.side_effect = [{"link_token":"update"}, ACCOUNTS, page("c", [tx("a", "2.50")])]
        result = self.request("start", update=True)
        self.assertTrue(self.provider.call_args.kwargs["update"]["account_selection_enabled"])
        self.request("finish", attempt=result["attempt"], public="")
        view = self.request("refresh")
        self.assertEqual(len(view["accounts"]), 2)
        self.assertEqual(view["accounts"]["a"]["balance"], BIG)
        self.assertEqual(view["rows"][0]["amount"], "-2.50")
        self.assertNotIn("private", json.dumps(view))
        self.assertEqual(sum(c.args[0]=="item/public_token/exchange" for c in self.provider.call_args_list),1)

    def test_wrong_bank_is_revoked(self):
        attempt = self.begin("other")
        with self.assertRaises(PlaidError):
            self.request("finish", attempt=attempt, public="temp")
        self.provider.assert_called_with("item/remove", access_token="private")
        self.assertNotIn("personal", self.api.state)

    def test_expired_challenge(self):
        packet = self.packet("refresh")
        self.api.clock = lambda: float("inf")
        with self.assertRaises(PermissionError):
            self.api.handle(packet)

    def test_first_run_over_http_then_return(self):
        server = Server(("127.0.0.1", 0), Handler)
        self.addCleanup(server.server_close)
        server.api = Mobile(self.api.origin, "production", {
            "invite": {"code": "first", "until": time.time()+600}, "user":"owner"
        }, self.save, self.provider)

        def post(path, data):
            worker = Thread(target=server.handle_request, daemon=True)
            worker.start()
            conn = HTTPConnection(*server.server_address, timeout=5)
            try:
                conn.request("POST", path, json.dumps(data), {"Content-Type":"application/json"})
                response = conn.getresponse()
                self.assertEqual(response.status, 200)
                self.assertEqual(response.getheader("Cache-Control"), "no-store")
                body = response.read()
                self.assertNotIn(b"provider-secret", body)
                return json.loads(body)
            finally:
                conn.close()
                worker.join(5)

        def signed(action, **args):
            nonce = post("/challenge", {})["nonce"]
            return post("/bank", self.packet(action, nonce=nonce, **args))

        self.assertIn("error", signed("pair", code="bad"))
        self.assertTrue(signed("pair", code="first")["paired"])
        self.assertNotIn("accounts", signed("refresh"))
        self.provider.side_effect = [
            {"institutions":[{"name":"Mercury","institution_id":"m","products":["transactions"]}]},
            {"link_token":"link"}, {"access_token":"provider-secret"}, {"item":{"institution_id":"m"}},
            ACCOUNTS, page("cursor", [tx("a", "19.95")])
        ]
        start = signed("start", update=False)
        self.assertEqual(start["institutions"], ["m"])
        self.assertTrue(signed("finish", attempt=start["attempt"], public="temporary")["connected"])
        saved = self.save.call_args.args[0]
        self.assertIsNone(saved["invite"])
        server.api = Mobile(self.api.origin, "production", saved, self.save, self.provider)
        self.assertEqual(signed("refresh")["rows"][0]["amount"], "-19.95")
        self.assertEqual(self.provider.call_args.kwargs["access_token"], "provider-secret")
