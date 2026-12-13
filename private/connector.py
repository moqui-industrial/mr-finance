"""One foreground Plaid operation. The ledger never crosses this pipe."""

import json
import os
import resource
import signal
import sys
import webbrowser
from getpass import getpass
from pathlib import Path

from vault import HOME, Record, encode, pack

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "feeds"))
from plaid_mercury import Link, PlaidError, client, mercury


def changes(call, item, cursor):
    removed = set()

    def track(route, **args):
        try:
            result = call(route, **args)
        except PlaidError:
            removed.clear()
            raise
        if route == "transactions/sync":
            removed.update(t["transaction_id"] for t in result["removed"])
            for t in result["added"] + result["modified"]:
                if t.get("pending_transaction_id"):
                    removed.add(t["pending_transaction_id"])
        return result

    link = Link(track, None, None, item)
    link.saved = {"cursor": cursor}
    link.refresh()
    return dict(link.saved, removed=list(removed))


def run(request):
    if not (HOME / "connector").exists():
        if request["op"] != "connect":
            raise SystemExit("Connect Mercury first.")
        record = Record("connector", dict(user=encode(os.urandom(24)), item=None))
    else:
        record = Record("connector")
    state = record.data
    call = client(
        "production", getpass("Plaid client ID "), getpass("Plaid production secret ")
    )

    def save(item):
        record.save(dict(state, item=item))

    link = Link(call, state["user"], save, state["item"])
    if request["op"] == "disconnect":
        link.disconnect()
        return {}
    if not state["item"]:
        if request["op"] != "connect":
            raise SystemExit("Connect Mercury first.")
        options = mercury(call)
        if not options:
            raise SystemExit(
                "No Mercury Transactions institution available for this Plaid app."
            )
        for code, name in options.items():
            print(code, ascii(name))
        url = link.start(input("Mercury institution ID "))["url"]
        if not webbrowser.open(url):
            raise SystemExit("Set a local graphical browser for Plaid Link.")
        input("Complete authorization at Plaid. Press Enter when finished. ")
        link.finish()
        return dict(link.saved, removed=[])
    return changes(call, state["item"], request["cursor"])


if __name__ == "__main__":
    resource.setrlimit(resource.RLIMIT_CORE, (0, 0))
    signal.alarm(480)
    try:
        with (
            os.fdopen(int(sys.argv[1]), "rb") as source,
            os.fdopen(int(sys.argv[2]), "wb") as target,
        ):
            target.write(pack(run(json.load(source))))
    except PlaidError as error:
        sys.exit("Plaid declined this request. " + str(error))
    except Exception:
        sys.exit("Connector stopped. Check provider access and the security key.")
