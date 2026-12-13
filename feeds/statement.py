"""Read sandbox deposits into a local review file. Never write bank or ledger records."""
import argparse
import csv
import datetime as dt
import hashlib
import json
import io
import re
import os
import sys
import tempfile
import uuid
from decimal import Decimal
from pathlib import Path
from urllib.parse import urlencode
from urllib.request import HTTPRedirectHandler, Request, build_opener

BANKS = {"macu": "Mountain America Credit Union", "bluevine": "Bluevine"}
MERCURY = "https://api-sandbox.mercury.com/api/v1/"
PLAID = "https://sandbox.plaid.com/"


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def request(path, params, *, mercury=False):
    if mercury:
        url = MERCURY + path + "?" + urlencode(params)
        req = Request(url, headers={"Authorization": "Bearer " + os.environ["MERCURY_SANDBOX_TOKEN"]})
    else:
        body = dict(params, client_id=os.environ["PLAID_CLIENT_ID"], secret=os.environ["PLAID_SANDBOX_SECRET"])
        req = Request(PLAID + path, json.dumps(body).encode(), {"Content-Type": "application/json"})
    with build_opener(NoRedirect()).open(req, timeout=30) as response:
        return json.load(response, parse_float=Decimal)


def institutions(bank, call=request):
    data = call("institutions/search", {"query": BANKS[bank], "products": ["transactions"], "country_codes": ["US"]})
    return [(i["institution_id"], i["name"]) for i in data["institutions"] if "transactions" in i["products"]]


def accounts(bank, institution, call=request):
    if bank == "mercury":
        params = {"limit": 1000}
        while True:
            data = call("accounts", params, mercury=True)
            for a in data["accounts"]:
                yield a["id"], a.get("nickname") or a.get("name"), a.get("currentBalance")
            if len(data["accounts"]) < 1000:
                return
            params["start_after"] = data["accounts"][-1]["id"]
    else:
        if not institution or institution not in dict(institutions(bank, call)):
            raise ValueError("Select a matching institution with Transactions support")
        data = call("accounts/get", {"access_token": os.environ["PLAID_SANDBOX_ACCESS_TOKEN"]})
        if data["item"]["institution_id"] != institution:
            raise ValueError("The selected institution does not match the linked item")
        for a in data["accounts"]:
            if a["type"] == "depository" and a["balances"]["iso_currency_code"] == "USD":
                yield a["account_id"], a["name"], a["balances"]["current"]


def row(day, amount, name):
    amount = Decimal(str(amount))
    if not amount.is_finite() or amount != amount.quantize(Decimal("0.01")):
        raise ValueError("Invalid USD amount")
    return [dt.date.fromisoformat(day).isoformat(), format(amount, ".2f"), " ".join((name or "Unknown").split())[:60]]


def mercury_changes(account, start, end, call):
    offset = 0
    while True:
        data = call("account/" + str(uuid.UUID(account)) + "/transactions",
                    dict(start=start, end=end, limit=500, offset=offset, order="asc"), mercury=True)
        for t in data["transactions"]:
            if t["accountId"] != account or t.get("currency", "USD") != "USD":
                raise ValueError("Unexpected currency or account")
            value = None
            if t["status"] == "sent":
                value = row(t["postedAt"][:10], t["amount"], t["counterpartyName"])
            elif t["status"] not in ("pending", "failed", "blocked", "cancelled", "reversed"):
                raise ValueError("Unknown Mercury status")
            yield t["id"], value
        offset += len(data["transactions"])
        if offset >= data["total"]:
            return
        if not data["transactions"]:
            raise ValueError("Incomplete Mercury page")


def plaid_changes(account, state, call):
    cursor = state.get("cursor")
    while True:
        params = {"access_token": os.environ["PLAID_SANDBOX_ACCESS_TOKEN"], "count": 500}
        if cursor:
            params["cursor"] = cursor
        data = call("transactions/sync", params)
        for t in data["removed"]:
            yield t["transaction_id"], None
        for t in data["added"] + data["modified"]:
            if t["account_id"] != account:
                continue
            if t["iso_currency_code"] != "USD":
                raise ValueError("Expected USD")
            if t.get("pending_transaction_id"):
                yield t["pending_transaction_id"], None
            value = None if t["pending"] else row(t["date"], -Decimal(str(t["amount"])), t["name"])
            yield t["transaction_id"], value
        if not data["has_more"]:
            state["cursor"] = data["next_cursor"]
            return
        if not data["next_cursor"] or cursor == data["next_cursor"]:
            raise ValueError("Incomplete Plaid page")
        cursor = data["next_cursor"]


def collect(bank, institution, account, previous, start=None, end=None, call=request):
    binding = [bank, institution, account]
    if previous and previous["binding"] != binding:
        raise ValueError("This file belongs to another account")
    state = dict(previous, binding=binding, rows=dict(previous.get("rows", {})),
                 corrections=dict(previous.get("corrections", {})))
    if bank == "mercury":
        if not start or not end or dt.date.fromisoformat(start) > dt.date.fromisoformat(end):
            raise ValueError("Supply the first and last dates in order")
        changes = mercury_changes(account, start, end, call)
    else:
        changes = plaid_changes(account, state, call)
    # Collapse a complete update before comparing with any previously exported snapshot.
    for source, value in dict(changes).items():
        if not source:
            raise ValueError("Missing transaction ID")
        old = state["rows"].get(source)
        if old and value != old:
            state["corrections"][source] = {"original": old, "replacement": value}
        elif value:
            state["rows"][source] = value
            state["corrections"].pop(source, None)
    return state


def write_csv(state, output):
    writer = csv.writer(output)
    writer.writerow(["Date", "Amount", "Description", "Reference"])
    for source, values in sorted(state["rows"].items()):
        if source not in state["corrections"]:
            reference = hashlib.sha256(json.dumps(state["binding"] + [source]).encode()).hexdigest()[:48]
            writer.writerow([*values, reference])


def publish(state, directory, organization, method, balance):
    """Write an atomic, account-bound inbox snapshot without a provider cursor or token."""
    for value in (organization, method):
        if not value or not re.fullmatch(r"[A-Za-z0-9_-]{1,63}", value):
            raise ValueError("Choose a valid organization and payment method")
    directory = Path(directory) / organization
    directory.mkdir(mode=0o700, parents=True, exist_ok=True)
    output = io.StringIO()
    write_csv(state, output)
    data = {
        "organization": organization, "method": method, "provider": state["binding"][0],
        "source": hashlib.sha256(json.dumps(state["binding"]).encode()).hexdigest(),
        "asOf": dt.datetime.now(dt.timezone.utc).isoformat(timespec="microseconds"),
        "balance": None if balance is None else str(balance), "csv": output.getvalue(),
        "corrections": list(state["corrections"].values())
    }
    path = directory / (method + ".json")
    if path.exists():
        prior = json.loads(path.read_text(encoding="utf-8"))
        if prior["source"] != data["source"]:
            raise ValueError("Destination is bound to a different source")
    with tempfile.NamedTemporaryFile(mode="w", dir=directory, delete=False) as temp:
        json.dump(data, temp)
    os.replace(temp.name, path)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bank", choices=["mercury", *BANKS])
    parser.add_argument("--institution")
    parser.add_argument("--account")
    parser.add_argument("--state", type=Path)
    parser.add_argument("--start")
    parser.add_argument("--end")
    parser.add_argument("--inbox", type=Path)
    parser.add_argument("--organization")
    parser.add_argument("--method")
    args = parser.parse_args()
    if args.bank in BANKS and not args.institution:
        for item in institutions(args.bank):
            print(*item)
        return
    options = list(accounts(args.bank, args.institution))
    if not args.account:
        for item in options:
            print(*item)
        return
    if not args.state or args.account not in [a[0] for a in options]:
        parser.error("Choose a listed account and a private state file")
    previous = json.loads(args.state.read_text()) if args.state.exists() else {}
    state = collect(args.bank, args.institution, args.account, previous, args.start, args.end)
    with tempfile.NamedTemporaryFile(mode="w", dir=args.state.parent, delete=False) as temp:
        json.dump(state, temp)
    os.replace(temp.name, args.state)
    if state["corrections"]:
        print(len(state["corrections"]), "changes need manual review in the state file", file=sys.stderr)
    if args.inbox:
        balance = next(a[2] for a in options if a[0] == args.account)
        publish(state, args.inbox, args.organization, args.method, balance)
    else:
        write_csv(state, sys.stdout)


if __name__ == "__main__":
    main()
