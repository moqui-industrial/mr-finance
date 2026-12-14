"""Single-owner Android connector. Run on the trusted computer, never the accounting server."""
import argparse
import base64
import collections
import fcntl
import getpass
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import sys
import tempfile
import time
from http.server import BaseHTTPRequestHandler, HTTPServer

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from pair_code import render
from plaid_mercury import PlaidError, client, mercury, snapshot

HOME = Path.home() / ".local/share/mr-finance/mobile"
BOOKS = ("personal", "company")


class Vault:
    def __init__(self, env):
        HOME.mkdir(mode=0o700, parents=True, exist_ok=True)
        self.path = HOME / (env + ".cred")
        self.lock = open(HOME / (env + ".lock"), "a")
        fcntl.flock(self.lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        self.name = "mr-finance-" + env

    def crypt(self, op, data):
        return subprocess.run(["systemd-creds", op, "--user", "--name=" + self.name, "-", "-"],
                              input=data, stdout=subprocess.PIPE, check=True).stdout

    def load(self):
        return json.loads(self.crypt("decrypt", self.path.read_bytes())) if self.path.exists() else {}

    def save(self, state):
        sealed = self.crypt("encrypt", json.dumps(state).encode())
        with tempfile.NamedTemporaryFile(dir=HOME, delete=False) as f:
            f.write(sealed)
            f.flush()
            os.fsync(f.fileno())
        os.replace(f.name, self.path)


def decode(s):
    return base64.b64decode(s, validate=True)


class Mobile:
    def __init__(self, origin, env, state, save, call, clock=time.monotonic):
        self.origin, self.env, self.state = origin, env, state
        self.save, self.call, self.clock = save, call, clock
        self.nonces = collections.OrderedDict()
        self.pending, self.cache = {}, {}

    def challenge(self):
        nonce = secrets.token_urlsafe(32)
        self.nonces[nonce] = self.clock() + 45
        if len(self.nonces) > 128:
            self.nonces.popitem(last=False)
        return {"nonce": nonce}

    def commit(self, **changes):
        state = dict(self.state, **changes)
        self.save(state)
        self.state = state

    def handle(self, packet):
        raw = decode(packet["body"])
        msg = json.loads(raw)
        if msg["origin"] != self.origin or self.nonces.pop(msg["nonce"], 0) <= self.clock():
            raise PermissionError()
        device = msg["device"]
        pub = serialization.load_der_public_key(decode(device))
        if not isinstance(pub, ec.EllipticCurvePublicKey) or not isinstance(pub.curve, ec.SECP256R1):
            raise PermissionError()
        pub.verify(decode(packet["signature"]), raw, ec.ECDSA(hashes.SHA256()))
        op, args = msg["action"], msg["args"]
        if op == "pair":
            invite = self.state.get("invite") or {}
            if not invite or invite["until"] <= time.time() or not secrets.compare_digest(
                    invite["code"], args["code"]):
                raise PlaidError("Invitation invalid or expired. Create a new invitation on your computer.")
            self.commit(device=device, invite=None)
            if sys.stdout.isatty():
                print("Phone paired. Keep this window open. Tap Add account with Plaid.", flush=True)
            self.pending.clear()
            return {"paired": True}
        if device != self.state.get("device"):
            raise PermissionError()
        book = args["book"]
        if book not in BOOKS:
            raise PermissionError()
        return self.bank(op, book, args)

    def bank(self, op, book, args):
        item = self.state.get(book)
        if op == "refresh":
            result = {"sandbox": self.env == "sandbox"}
            if item:
                try:
                    data = snapshot(self.call, item["token"], item["institution"], self.cache.get(book, {}))
                except PlaidError as exc:
                    if str(exc) in ("ITEM_LOGIN_REQUIRED", "PENDING_EXPIRATION", "PENDING_DISCONNECT"):
                        return dict(result, accounts={}, rows=[], reconnect=True)
                    raise
                self.cache[book] = data
                result.update(accounts=data["accounts"], checked=data["checked"], status=data["status"],
                              rows=sorted(data["rows"].values(), key=lambda row: row["date"], reverse=True))
            return result
        if op == "start":
            if args["update"] is not bool(item):
                raise PlaidError("Account status changed. Sign in to refresh.")
            fields = dict(client_name="Mr. Finance", country_codes=["US"], language="en",
                          android_package_name="org.moqui.mrfinance", user={"client_user_id": self.state["user"]})
            if item:
                fields.update(access_token=item["token"], update={"account_selection_enabled": True})
                options = [item["institution"]]
            else:
                options = list(mercury(self.call))
                if not options:
                    raise PlaidError("Mercury is unavailable for this Plaid project.")
                fields.update(products=["transactions"], transactions={"days_requested": 730})
            link = self.call("link/token/create", **fields)["link_token"]
            attempt = secrets.token_urlsafe(24)
            self.pending[book] = (attempt, options, self.clock() + 1800)
            return {"link": link, "attempt": attempt, "institutions": options}
        if op != "finish" or book not in self.pending:
            raise PlaidError("Start again from Add account.")
        attempt, options, until = self.pending[book]
        if args["attempt"] != attempt or self.clock() >= until:
            raise PlaidError("Link session expired. Try again.")
        if item:
            # Update mode changes consent on the existing Item. Never exchange a second token.
            self.cache.pop(book, None)
        else:
            token = self.call("item/public_token/exchange", public_token=args["public"])["access_token"]
            try:
                inst = self.call("item/get", access_token=token)["item"]["institution_id"]
                if inst not in options:
                    raise PlaidError("Choose Mercury in Plaid.")
                self.commit(**{book: {"institution": inst, "token": token}})
            except Exception:
                self.call("item/remove", access_token=token)
                raise
        del self.pending[book]
        return {"connected": True}


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_POST(self):
        api = self.server.api
        try:
            size = int(self.headers["Content-Length"])
            if (self.headers.get("Origin") or self.headers.get_content_type() != "application/json"
                    or self.headers.get("Transfer-Encoding") or not 0 < size <= 16384):
                raise PermissionError()
            data = json.loads(self.rfile.read(size))
            if self.path == "/challenge":
                result = api.challenge()
            elif self.path == "/bank":
                result = api.handle(data)
            else:
                raise PermissionError()
        except (PermissionError, KeyError, ValueError, TypeError, InvalidSignature):
            result = {"error": "This device is not authorized. Pair it again."}
        except PlaidError as err:
            result = {"error": str(err)}
        except Exception:
            result = {"error": "Connection interrupted. Check the desktop connector and try again."}
        response = json.dumps(result).encode()
        self.send_response(200)
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(response)))
        self.end_headers()
        self.wfile.write(response)


class Server(HTTPServer):
    def get_request(self):
        sock, address = super().get_request()
        sock.settimeout(8)
        return sock, address

    def handle_error(self, request, client_address):
        print("Interrupted request.", file=sys.stderr)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["configure", "invite", "serve", "unpair", "disconnect"])
    parser.add_argument("--sandbox", action="store_true")
    parser.add_argument("--book", choices=BOOKS)
    parser.add_argument("--if-needed", action="store_true")
    args = parser.parse_args()
    env = "sandbox" if args.sandbox else "production"
    os.umask(0o077)
    vault = Vault(env)
    state = vault.load()
    if args.action == "configure":
        if not sys.stdin.isatty():
            raise PlaidError("Use a private terminal to enter your keys.")
        print("Open https://dashboard.plaid.com/developers/keys on this computer.")
        print("Paste each key and press Enter. Input stays hidden. Never enter a bank password here.")
        cid = getpass.getpass("Plaid client ID: ").strip()
        secret = getpass.getpass("Plaid " + env + " secret: ").strip()
        if state.get("client", cid) != cid and any(state.get(book) for book in BOOKS):
            raise PlaidError("Disconnect existing accounts before changing Plaid projects.")
        if not mercury(client(env, cid, secret)):
            raise PlaidError("Mercury Transactions unavailable. Configuration unchanged.")
        vault.save(dict(state, client=cid, secret=secret, user=state.get("user") or secrets.token_hex(16)))
        print("Mercury Transactions available. Configuration saved.")
        return
    if not state:
        raise PlaidError("Configure Plaid first.")
    call = client(env, state["client"], state["secret"])
    if args.action == "disconnect":
        if not args.book or not state.get(args.book):
            raise PlaidError("Select a connected book with --book.")
        call("item/remove", access_token=state[args.book]["token"])
        vault.save(dict(state, **{args.book: None}))
        return
    if args.action == "unpair":
        vault.save(dict(state, invite=None, device=None))
        return
    host = json.loads(subprocess.check_output(["tailscale", "status", "--json"]))["Self"]["DNSName"].rstrip(".")
    if not re.fullmatch(r"[a-z0-9.-]+[.]ts[.]net", host):
        raise PlaidError("Check the Tailscale DNS name.")
    origin = "https://" + host + ":9443"
    if args.action == "invite":
        if args.if_needed and state.get("device"):
            print("Phone paired. Keep this window open. Tap Sign in to accounts on your phone.")
            return
        if not sys.stdout.isatty():
            raise PlaidError("Open a private terminal to issue an invitation.")
        invite = dict(code=secrets.token_urlsafe(32), until=time.time()+600)
        vault.save(dict(state, invite=invite))
        invitation = origin + "#" + invite["code"]
        print("Keep this window open. This private code expires in 10 minutes.")
        print("Pairing replaces the previous phone. For Paste invitation, copy the line below.")
        print(invitation)
        try:
            qr = render(invitation)
            print("In Mr. Finance tap Scan pairing code. Check the name and unlock your phone.")
            print(qr)
        except (OSError, UnicodeError, AttributeError):
            print("Use Paste invitation or install libqrencode for QR codes.")
        return
    with Server(("127.0.0.1", 19443), Handler) as server:
        server.api = Mobile(origin, env, state, vault.save, call)
        server.serve_forever()


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        sys.exit(130)
    except BlockingIOError:
        sys.exit("Stop the running connector before changing its settings.")
    except PlaidError as exc:
        sys.exit(str(exc))
