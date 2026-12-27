import csv
import io
import os
import unittest
from unittest.mock import patch

from statement import accounts, collect, write_csv


class StatementTest(unittest.TestCase):
    def test_mercury_paging_and_reversal(self):
        account = "00000000-0000-0000-0000-000000000001"
        items = [dict(accountId=account, postedAt="2026-04-01T00:00:00Z",
                      id=str(i), amount=value, status=status, counterpartyName="Test, Store")
                 for i, (value, status) in enumerate([(45, "sent"), (-4, "sent"), (-1, "pending"), (9, "failed")])]

        def api(path, params, mercury):
            i = params["offset"]
            return {"total": len(items), "transactions": items[i:i+1]}

        def sync(old):
            return collect("mercury", None, account, old, "2026-04-01", "2026-04-30", api)

        first = sync({})
        self.assertEqual(first, sync(first))
        self.assertEqual([r[1] for r in first["rows"].values()], ["45.00", "-4.00"])
        items[2]["status"] = "sent"
        items[0]["status"] = "reversed"
        second = sync(first)
        self.assertIn("0", second["corrections"])
        csv = io.StringIO()
        write_csv(second, csv)
        self.assertNotIn("45.00", csv.getvalue())
        self.assertIn('-1.00,"Test, Store"', csv.getvalue())

    @patch.dict(os.environ, PLAID_SANDBOX_ACCESS_TOKEN="synthetic")
    def test_plaid_cursor_and_corrections(self):
        for bank in ("macu", "bluevine"):
            t = dict(transaction_id="1", account_id="A", amount=8, name="Cafe",
                     date="2026-04-09", pending=False, iso_currency_code="USD")
            pages = [
                dict(added=[dict(t, pending=True, transaction_id="p")], modified=[], removed=[], next_cursor="1", has_more=True),
                dict(added=[dict(t, pending_transaction_id="p"), dict(t, transaction_id="2", amount=-10)],
                     modified=[], removed=[{"transaction_id":"p"}], next_cursor="2", has_more=False),
                dict(added=[], modified=[dict(t, amount=9)], removed=[{"transaction_id":"2"}], next_cursor="3", has_more=False)
            ]

            def api(path, params):
                return pages[int(params.get("cursor", 0))]

            first = collect(bank, "i", "A", {}, call=api)
            self.assertEqual(first["cursor"], "2")
            self.assertEqual([r[1] for r in first["rows"].values()], ["-8.00", "10.00"])
            updated = collect(bank, "i", "A", first, call=api)
            self.assertEqual(len(updated["corrections"]), 2)
            self.assertEqual(first["cursor"], "2")
            with self.assertRaises(ValueError):
                collect(bank, "i", "B", first, call=api)

    @patch.dict(os.environ, PLAID_SANDBOX_ACCESS_TOKEN="synthetic")
    def test_failed_page_replays_from_last_complete_statement(self):
        previous = dict(binding=["macu", "i", "A"], cursor="saved", corrections={},
                        rows={"old": ["2026-04-01", "-5.00", "Market"]})
        item = dict(transaction_id="new", account_id="A", amount=8, name="Cafe",
                    date="2026-04-09", pending=False, iso_currency_code="USD")
        cursors = []

        def api(path, params):
            self.assertEqual(path, "transactions/sync")
            cursors.append(params["cursor"])
            if params["cursor"] == "saved":
                return dict(added=[item], modified=[], removed=[{"transaction_id": "old"}],
                            next_cursor="middle", has_more=True)
            if len(cursors) == 2:
                raise TimeoutError("Second page lost")
            return dict(added=[], modified=[dict(item, amount=9)], removed=[],
                        next_cursor="complete", has_more=False)

        with self.assertRaisesRegex(TimeoutError, "Second page lost"):
            collect("macu", "i", "A", previous, call=api)
        self.assertEqual(previous["cursor"], "saved")
        self.assertEqual(previous["rows"], {"old": ["2026-04-01", "-5.00", "Market"]})
        self.assertEqual(previous["corrections"], {})

        recovered = collect("macu", "i", "A", previous, call=api)
        self.assertEqual(cursors, ["saved", "middle", "saved", "middle"])
        self.assertEqual(recovered["cursor"], "complete")
        self.assertEqual(recovered["corrections"], {
            "old": {"original": ["2026-04-01", "-5.00", "Market"], "replacement": None}
        })
        out = io.StringIO()
        write_csv(recovered, out)
        out.seek(0)
        self.assertEqual([(r["Date"], r["Amount"], r["Description"]) for r in csv.DictReader(out)],
                         [("2026-04-09", "-9.00", "Cafe")])

    @patch.dict(os.environ, PLAID_SANDBOX_ACCESS_TOKEN="synthetic")
    def test_institution_mismatch(self):
        def api(path, params):
            if path == "institutions/search":
                return {"institutions":[dict(name="Bluevine", institution_id="i", products=["transactions"])]}
            return {"item":{"institution_id":"other"}}
        with self.assertRaises(ValueError):
            list(accounts("bluevine", "i", api))

    def test_mantle_fixture(self):
        from pathlib import Path
        fixture = Path(__file__).with_name("sample.csv")
        state = {"binding":["mercury", None, "sample"], "corrections":{}, "rows":{
            "1":["2028-01-05","-12.30","Market"],
            "2":["2028-02-05","-12.30","Market"],
            "3":["2028-02-07","80.50","Work"],
            "4":["2028-02-09","-50.00","Move"]
        }}
        out = io.StringIO()
        write_csv(state, out)
        self.assertEqual(fixture.read_text().splitlines(), out.getvalue().splitlines())

    def test_bound_snapshot_excludes_provider_secrets_and_refuses_rebinding(self):
        import json
        import tempfile
        from pathlib import Path
        from statement import publish
        state = {"binding": ["macu", "institution", "private-account"], "rows": {"posted": ["2028-01-01", "5.25", "Shop"]},
                 "cursor": "private-cursor", "corrections": {}}
        with tempfile.TemporaryDirectory() as directory:
            publish(state, directory, "ExampleOrg", "Checking", "15.50")
            raw = (Path(directory) / "ExampleOrg" / "Checking.json").read_text()
            self.assertNotIn("private-", raw)
            self.assertEqual(json.loads(raw)["balance"], "15.50")
            self.assertIn("Shop", json.loads(raw)["csv"])
            state["binding"][0] = "bluevine"
            with self.assertRaises(ValueError):
                publish(state, directory, "ExampleOrg", "Checking", "1.00")

    def test_snapshot_inbox(self):
        from pathlib import Path
        from refresh import snapshot_inbox
        state = Path("/private/state")
        for checkout in ("/app", "/work/projects/components/finance"):
            self.assertEqual(snapshot_inbox(Path(checkout) / "feeds/refresh.py", state),
                             Path("/private/inbox"))
        script = Path("/app/runtime/components/addon/mr-home/feeds/refresh.py")
        self.assertEqual(snapshot_inbox(script, state), Path("/app/runtime/tmp/mr-finance"))

    def test_refresh_continues_after_independent_failure(self):
        import contextlib
        import tempfile
        from pathlib import Path
        from subprocess import CompletedProcess
        from refresh import refresh
        calls = []

        def execute(command, **kwargs):
            calls.append(command)
            return CompletedProcess(command, int(len(calls) == 1), b"", b"")

        config = [dict(bank=bank, account="example", organization="Example", method=bank,
                       institution="test", start="2026-01-01") for bank in ("mercury", "macu", "bluevine")]
        with patch.dict(os.environ, MACU_SANDBOX_ACCESS_TOKEN="test", BLUEVINE_SANDBOX_ACCESS_TOKEN="test"), \
                tempfile.TemporaryDirectory() as folder, contextlib.redirect_stdout(io.StringIO()), \
                contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(refresh(config, Path(folder), execute), 1)
        self.assertEqual([cmd[3] for cmd in calls], ["mercury", "macu", "bluevine"])
