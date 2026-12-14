"""Mr. Finance read-only Mercury connector. No credentials or live records enter Moqui."""
import argparse
import datetime as dt
import json
import os
import re
import secrets
import sys
import time
import webbrowser
from decimal import Decimal
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from urllib.error import HTTPError
from urllib.parse import urlsplit
from urllib.request import Request, build_opener

from statement import NoRedirect

ROOT = Path(__file__).resolve().parent
ROUTES = frozenset({
    "institutions/search", "link/token/create", "link/token/get", "item/public_token/exchange",
    "accounts/get", "transactions/sync", "item/get", "item/remove"
})


class PlaidError(Exception):
    pass


def client(environment, client_id, secret):
    if environment not in ("sandbox", "production") or not client_id or not secret:
        raise PlaidError("Configure the Plaid developer keys for this environment.")

    def call(route, **fields):
        if route not in ROUTES:
            raise PlaidError("Unsupported operation")
        body = json.dumps(dict(fields, client_id=client_id, secret=secret)).encode()
        request = Request(f"https://{environment}.plaid.com/{route}", body,
                          {"Content-Type": "application/json", "Plaid-Version": "2020-09-14"})
        try:
            with build_opener(NoRedirect()).open(request, timeout=35) as response:
                return json.load(response, parse_float=Decimal)
        except HTTPError as error:
            try:
                code = json.load(error)["error_code"]
            except (ValueError, KeyError):
                code = "HTTP_ERROR"
            raise PlaidError(code if re.fullmatch("[A-Z0-9_]+", code) else "PLAID_ERROR") from None
    return call


def mercury(call):
    rows = call("institutions/search", query="Mercury", products=["transactions"], country_codes=["US"])
    return {i["institution_id"]: i["name"] for i in rows["institutions"]
            if "transactions" in i["products"] and re.search(r"\bMercury\b", i["name"], re.I)}


def exact(value):
    if value is None:
        return None
    amount = Decimal(str(value))
    if not amount.is_finite():
        raise PlaidError("Invalid provider amount")
    return format(amount, "f")


def currency(row):
    return row.get("iso_currency_code") or row.get("unofficial_currency_code") or "Unknown"


def snapshot(call, token, institution, saved):
    accounts = call("accounts/get", access_token=token)
    if accounts["item"]["institution_id"] != institution:
        raise PlaidError("Mercury institution changed. Reconnect.")
    labels = {}
    for a in accounts["accounts"]:
        b = a["balances"]
        labels[a["account_id"]] = {
            "name": a["name"], "mask": a.get("mask"), "type": a["type"], "currency": currency(b),
            "balance": exact(b["current"]), "available": exact(b.get("available"))
        }
    # Stage a whole delta before replacing the last successful cursor.
    for attempt in range(3):
        rows = dict(saved.get("rows", {}))
        cursor = saved.get("cursor")
        seen = set()
        try:
            while True:
                params = {"access_token": token, "count": 500}
                if cursor:
                    params["cursor"] = cursor
                data = call("transactions/sync", **params)
                for t in data["removed"]:
                    rows.pop(t["transaction_id"], None)
                for t in data["added"] + data["modified"]:
                    if t.get("pending_transaction_id"):
                        rows.pop(t["pending_transaction_id"], None)
                    # Plaid expenses are positive. Copy the sign without decimal context rounding.
                    amount = Decimal(str(t["amount"]))
                    rows[t["transaction_id"]] = {
                        "account": t["account_id"], "date": t["date"],
                        "name": t.get("merchant_name") or t["name"], "pending": t["pending"],
                        "currency": currency(t), "amount": exact(amount.copy_negate() if amount else Decimal(0))
                    }
                cursor = data["next_cursor"]
                if not data["has_more"]:
                    break
                if not cursor or cursor in seen:
                    raise PlaidError("Incomplete transaction history. Refresh again.")
                seen.add(cursor)
            break
        except PlaidError as error:
            if str(error) != "TRANSACTIONS_SYNC_MUTATION_DURING_PAGINATION" or attempt == 2:
                raise
    return {"rows": {k: v for k, v in rows.items() if v["account"] in labels}, "accounts": labels,
            "cursor": cursor, "status": data.get("transactions_update_status", "UNKNOWN"),
            "checked": dt.datetime.now(dt.timezone.utc).isoformat()}


class Link:
    def __init__(self, call, user, store, item=None):
        self.call = call
        self.user = user
        self.store = store
        self.item = item
        self.saved = {}
        self.pending = None

    def start(self, institution):
        if self.item:
            raise PlaidError("Disconnect the current item before replacing it.")
        options = mercury(self.call)
        if institution not in options:
            raise PlaidError("Choose a Mercury institution with Transactions support.")
        result = self.call("link/token/create", client_name="Mr. Finance", country_codes=["US"],
                           language="en", products=["transactions"], user={"client_user_id": self.user},
                           hosted_link={}, transactions={"days_requested": 730})
        url = urlsplit(result["hosted_link_url"])
        if url.scheme != "https" or url.netloc != "secure.plaid.com":
            raise PlaidError("Unexpected Link destination")
        self.pending = (institution, result["link_token"])
        return {"url": url.geturl()}

    def finish(self):
        if not self.pending or self.item:
            raise PlaidError("Start a new Link session.")
        institution, link_token = self.pending
        result = self.call("link/token/get", link_token=link_token)
        matches = [m for s in result.get("link_sessions", [])
                   for m in (s.get("results") or {}).get("item_add_results") or []]
        if not matches:
            raise PlaidError("Complete Plaid Link, then select Finish again.")
        if len(matches) != 1 or matches[0]["institution"]["institution_id"] != institution:
            raise PlaidError("The selected institution did not match. Start again and select Mercury.")
        token = self.call("item/public_token/exchange", public_token=matches[0]["public_token"])["access_token"]
        self.item = {"token": token, "institution": institution}
        self.pending = None
        self.store(self.item)
        return self.refresh()

    def refresh(self):
        if not self.item:
            raise PlaidError("Connect Mercury first.")
        self.saved = snapshot(self.call, self.item["token"], self.item["institution"], self.saved)
        return {"accounts": self.saved["accounts"], "checked": self.saved["checked"],
                "rows": sorted(self.saved["rows"].values(), key=lambda r: r["date"], reverse=True),
                "status": self.saved["status"]}

    def disconnect(self):
        if self.item:
            self.call("item/remove", access_token=self.item["token"])
        self.item, self.pending, self.saved = None, None, {}
        self.store(None)
        return {"disconnected": True}


def connection(env, client_id, secret, remember):
    call = client(env, client_id, secret)
    state = {"user": secrets.token_hex(16)}
    if remember:
        from keyring.backends.SecretService import Keyring
        vault = Keyring()
        service = "Mr. Finance Plaid " + env
        state = json.loads(vault.get_password(service, client_id) or json.dumps(state))

    def save(item):
        if remember:
            vault.set_password(service, client_id, json.dumps({"user": state["user"], "item": item}))

    return Link(call, state["user"], save, state.get("item"))


def elapsed():
    # Include time asleep on Linux. On other platforms use the monotonic clock.
    if hasattr(time, "CLOCK_BOOTTIME"):
        return time.clock_gettime(time.CLOCK_BOOTTIME)
    return time.monotonic()


class LocalViewer(HTTPServer):
    """One launch, one tab. Only a completed, authorized request renews access."""
    lifetime = 600

    def __init__(self, link, env, clock=elapsed):
        super().__init__(("127.0.0.1", 0), Viewer)
        self.host = "127.0.0.1:" + str(self.server_port)
        self.link, self.env, self.clock = link, env, clock
        self.launch = secrets.token_urlsafe(32)
        self.key = None
        self.deadline = clock() + self.lifetime

    def get_request(self):
        sock, address = super().get_request()
        sock.settimeout(5)
        return sock, address

    def valid(self, path, key):
        expected = self.launch if path == "/open" else self.key
        return (self.clock() < self.deadline and bool(expected) and key.isascii()
                and secrets.compare_digest(expected, key))

    def end(self):
        self.deadline = 0
        self.launch = self.key = None
        self.link.saved = {}
        self.link.pending = None

    def run(self):
        # Block until a request arrives or the single inactivity deadline expires.
        while (remaining := self.deadline - self.clock()) > 0:
            self.timeout = remaining
            self.handle_request()

    def handle_error(self, request, client_address):
        print("Local viewer request interrupted.", file=sys.stderr)


class Viewer(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def reply(self, body, kind="application/json", code=200):
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'unsafe-inline'; "
                         "connect-src 'self'; img-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'")
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        files = {"/": (ROOT / "mercury.html", "text/html; charset=utf-8"),
                 "/view.js": (ROOT / "mercury.js", "text/javascript"),
                 "/icon.png": (ROOT.parent / "screen/Finance/butler.png", "image/png")}
        if self.path not in files or self.headers.get("Host") != self.server.host:
            return self.reply(b"", code=404)
        path, kind = files[self.path]
        self.reply(path.read_bytes(), kind)

    def do_POST(self):
        if (self.headers.get("Host") != self.server.host or self.headers.get("Origin") != "http://" + self.server.host
                or not self.server.valid(self.path, self.headers.get("X-Viewer", ""))):
            return self.reply(b"", code=403)
        try:
            size = int(self.headers["Content-Length"])
            if not 0 < size <= 2048:
                raise PlaidError("Invalid request")
            params = json.loads(self.rfile.read(size))
            link = self.server.link
            if self.server.clock() >= self.server.deadline:
                return self.reply(b"", code=403)
            if self.path == "/open":
                self.server.launch = None
                self.server.key = secrets.token_urlsafe(32)
                result = {"key": self.server.key, "idleSeconds": self.server.lifetime}
            elif self.path == "/close":
                self.server.end()
                return self.reply(b'{"closed":true}')
            elif self.path == "/state":
                result = {"connected": bool(link.item), "environment": self.server.env}
            elif self.path == "/institutions":
                result = {"choices": mercury(link.call)}
            elif self.path == "/start":
                result = link.start(params["institution"])
            elif self.path == "/finish":
                result = link.finish()
            elif self.path == "/refresh":
                result = link.refresh()
            elif self.path == "/disconnect":
                result = link.disconnect()
            else:
                return self.reply(b"", code=404)
        except PlaidError as error:
            result = {"error": str(error)}
        except Exception:
            result = {"error": "Could not refresh. Check Plaid access, the network and the system keyring."}
        if self.server.clock() >= self.server.deadline:
            self.server.end()
            return self.reply(b"", code=403)
        if "error" not in result:
            self.server.deadline = self.server.clock() + self.server.lifetime
        self.reply(json.dumps(result).encode())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sandbox", action="store_true")
    parser.add_argument("--check", action="store_true", help="Check Mercury support only")
    parser.add_argument("--remember", action="store_true", help="Save the Plaid item in the desktop Secret Service")
    args = parser.parse_args()
    env = "sandbox" if args.sandbox else "production"
    # Do not pass Plaid credentials to the process that opens the browser.
    client_id = os.environ.pop("PLAID_CLIENT_ID", None)
    credentials = {name: os.environ.pop("PLAID_" + name + "_SECRET", None)
                   for name in ("SANDBOX", "PRODUCTION")}
    secret = credentials[env.upper()]
    del credentials
    if not client_id or not secret:
        if not sys.stdin.isatty():
            raise PlaidError("Set PLAID_CLIENT_ID and PLAID_" + env.upper() + "_SECRET")
        from getpass import getpass
        client_id = client_id or getpass("Plaid client ID: ")
        secret = secret or getpass("Plaid " + env + " secret: ")
    link = connection(env, client_id, secret, args.remember)
    if args.check:
        print(json.dumps(mercury(link.call)))
        return
    with LocalViewer(link, env) as server:
        try:
            url = "http://" + server.host + "/#" + server.launch
            if not webbrowser.open(url):
                if not sys.stdout.isatty():
                    raise PlaidError("Start the viewer in a private terminal.")
                print("Open this one-time link in your local browser:", url)
            del url
            server.run()
        except KeyboardInterrupt:
            pass
        finally:
            server.end()
            if link.item and not args.remember:
                try:
                    link.disconnect()
                except Exception:
                    print("Could not revoke access. Check your connection in Plaid Portal.", file=sys.stderr)


if __name__ == "__main__":
    try:
        main()
    except PlaidError as error:
        sys.exit(str(error))
    except Exception:
        sys.exit("Could not start. Check provider access and desktop keyring availability.")
