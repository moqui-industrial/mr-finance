import hashlib
import json
import os
import subprocess
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch

import connector
import finance
import pair
import vault
from asn1crypto import core, parser
from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives import serialization as ser
from cryptography.hazmat.primitives.asymmetric import ec, rsa

HERE = Path(__file__).resolve().parent


def fake_key(name, handle=None):
    return {"purpose": name}, hashlib.sha256(name.encode()).digest()


class Private(unittest.TestCase):
    def setUp(self):
        folder = TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.path = Path(folder.name)
        for p in (
            patch.object(vault, "HOME", self.path),
            patch.object(vault, "authorize", fake_key),
        ):
            p.start()
            self.addCleanup(p.stop)

    def test_storage(self):
        vault.Record("ledger", {"row": "synthetic-merchant"})
        vault.Record("connector", {"secret": "synthetic-token"})
        for f in self.path.iterdir():
            self.assertNotIn(b"synthetic-", f.read_bytes())
            self.assertEqual(f.stat().st_mode & 0o777, 0o600)
        self.assertEqual(vault.Record("ledger").data["row"], "synthetic-merchant")
        ledger = self.path / "ledger"
        ledger.write_bytes((self.path / "connector").read_bytes())
        with self.assertRaises(InvalidTag):
            vault.Record("ledger")

    def test_recovery(self):
        archive = self.path / "archive"
        with TemporaryDirectory(dir="/dev/shm") as tmp:
            key = Path(tmp) / "key"
            book = dict(
                finance.empty(),
                peer={"private": "excluded"},
                cursor="excluded",
                invitation="excluded",
            )
            finance.backup(book, archive, key)
            self.assertEqual(finance.restore(archive, key), finance.empty())
            key.write_bytes(os.urandom(32))
            with self.assertRaises(InvalidTag):
                finance.restore(archive, key)

    def test_sync(self):
        book = finance.empty()

        def bank(route, **args):
            if route == "accounts/get":
                return dict(
                    item=dict(institution_id="mercury"),
                    accounts=[
                        dict(
                            account_id="a",
                            name="Checking",
                            type="depository",
                            balances=dict(current=0, iso_currency_code="USD"),
                        )
                    ],
                )
            pending = not args.get("cursor")
            row = dict(
                transaction_id="pending" if pending else "posted",
                pending=pending,
                amount="123456789012345678901234567890.123456",
                name="Market",
                date="2025-02-02",
                account_id="a",
                iso_currency_code="USD",
            )
            if not pending:
                row["pending_transaction_id"] = "pending"
            return dict(
                removed=[], added=[row], modified=[], next_cursor="c", has_more=False
            )

        for n in range(3):
            delta = connector.changes(
                bank, dict(institution="mercury", token="synthetic"), book["cursor"]
            )
            finance.merge(book, delta)
            self.assertEqual(len(book["rows"]), 1)
            view = finance.report(book, "2025-02")
            self.assertNotIn("synthetic", json.dumps(view))
            if not n:
                self.assertFalse(view["Cash flow"])
        self.assertEqual(
            view["Cash flow"][2]["value"], "-123456789012345678901234567890.123456"
        )
        book["rows"]["posted"]["reconciled"] = True
        finance.merge(book, dict(delta, removed=["posted"], rows={}))
        self.assertEqual(len(book["review"]), 1)

    def test_policy(self):
        def seq(*values):
            return parser.emit(0, 1, 16, b"".join(values))

        def single(value):
            return parser.emit(0, 1, 17, value)

        def enum(value):
            return parser.emit(0, 0, 10, bytes([value]))

        def tag(n, value):
            return parser.emit(2, 1, n, value)

        def num(n):
            return core.Integer(n).dump()

        def octets(b):
            return core.OctetString(b).dump()

        def policy(signer=pair.SIGNER, boot=0, level=2):
            app = seq(single(seq(octets(pair.PACKAGE), num(1))), single(octets(signer)))
            root = seq(
                octets(b"key"), core.Boolean(True).dump(), enum(boot), octets(b"hash")
            )
            return seq(
                num(100),
                enum(level),
                num(100),
                enum(level),
                octets(b"nonce"),
                octets(b""),
                seq(tag(709, octets(app))),
                seq(tag(504, num(2)), tag(702, num(0)), tag(704, root)),
            )

        pair.verify_policy(policy(), b"nonce")
        for raw in [policy(boot=1), policy(level=1), policy(signer=b"other")]:
            with self.assertRaises(ValueError):
                pair.verify_policy(raw, b"nonce")
        with self.assertRaises(ValueError):
            pair.verify_policy(policy(), b"wrong")

    def test_dashboard(self):
        import dashboard

        self.assertEqual(
            len(dashboard.pages(finance.report(finance.empty(), "2025-03"))), 5
        )
        self.assertNotIn(chr(27), dashboard.display("Merchant" + chr(27)))

    def test_android(self):
        def private(k):
            return k.private_bytes(
                ser.Encoding.DER, ser.PrivateFormat.PKCS8, ser.NoEncryption()
            )

        def public(k):
            return k.public_key().public_bytes(
                ser.Encoding.DER, ser.PublicFormat.SubjectPublicKeyInfo
            )

        phone = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        desktop = ec.generate_private_key(ec.SECP256R1())
        peer = dict(
            private=vault.encode(private(desktop)),
            phone=vault.encode(public(phone)),
            sequence=0,
            previous="0" * 64,
        )
        view = finance.report(finance.empty(), "2025-01")
        one = pair.envelope(peer, view)
        two = pair.envelope(
            dict(peer, sequence=1, previous=hashlib.sha256(one).hexdigest()), view
        )
        for name, data in dict(
            desktop=public(desktop),
            rsa=private(phone),
            plain=vault.pack(view),
            one=one,
            two=two,
        ).items():
            (self.path / name).write_bytes(data)
        subprocess.run(
            [
                "javac",
                "--release",
                "8",
                "-d",
                self.path,
                HERE / "android/Packet.java",
                HERE / "PacketTest.java",
            ],
            check=True,
        )
        subprocess.run(
            ["java", "org.moqui.finance.privatebooks.PacketTest"],
            check=True,
            cwd=self.path,
        )


if __name__ == "__main__":
    unittest.main()
