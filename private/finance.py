"""Foreground desktop finance commands. Keep sensitive arguments out of shell history."""

import argparse
import datetime
import decimal
import fcntl
import json
import os
import resource
import signal
import subprocess
import sys
from pathlib import Path

import pair
from vault import HOME, Record, pack, seal, unseal, write

decimal.getcontext().prec = decimal.MAX_PREC
D = decimal.Decimal
BACKUP = b"MF1/recovery"
FIELDS = ("accounts", "rows", "checked", "budgets", "rules", "review")


def empty():
    return dict(
        accounts={}, rows={}, checked="", budgets={}, rules={}, review=[], cursor=None
    )


def connector(op, cursor):
    read, send = os.pipe()
    receive, out = os.pipe()
    with os.fdopen(send, "wb") as target, os.fdopen(receive, "rb") as source:
        proc = subprocess.Popen(
            [
                sys.executable,
                "-E",
                "-s",
                str(Path(__file__).with_name("connector.py")),
                str(read),
                str(out),
            ],
            pass_fds=(read, out),
        )
        os.close(read)
        os.close(out)
        with target:
            target.write(pack(dict(op=op, cursor=cursor)))
        result = source.read()
        if proc.wait():
            raise SystemExit("Ledger unchanged.")
        return json.loads(result)


def merge(book, delta):
    rows = book["rows"]
    for ident in set(delta["removed"]) | delta["rows"].keys():
        old = rows.get(ident)
        new = delta["rows"].get(ident)
        if (
            old
            and old.get("reconciled")
            and any(old[k] != v for k, v in (new or {}).items())
        ):
            book["review"].append(old)
        if not new:
            if old and old.get("reconciled"):
                book["review"].append(old)
            rows.pop(ident, None)
            continue
        datetime.date.fromisoformat(new["date"])
        if not D(new["amount"]).is_finite() or new["account"] not in delta["accounts"]:
            raise ValueError()
        if old:
            if all(old[k] == v for k, v in new.items()):
                continue
            if "category" in old:
                new["category"] = old["category"]
        rows[ident] = new
    book.update({key: delta[key] for key in ("cursor", "accounts", "checked")})


def report(book, month):
    accounts, rows, totals, spent = [], [], {}, {}
    for account in book["accounts"].values():
        accounts.append(
            dict(
                name=account["name"] + " • " + (account["mask"] or ""),
                value=account["balance"] or "Unavailable",
                detail=account["currency"],
            )
        )
    for ident, row in sorted(
        book["rows"].items(), key=lambda x: x[1]["date"], reverse=True
    ):
        if not row["date"].startswith(month):
            continue
        amount, unit = D(row["amount"]), row["currency"]
        category = row.get("category") or book["rules"].get(
            row["name"].casefold(), "Uncategorized"
        )
        status = (
            "Pending"
            if row["pending"]
            else "Reconciled"
            if row.get("reconciled")
            else category
        )
        rows.append(
            dict(
                name=row["name"],
                value=row["amount"],
                detail=f"{row['date']} · {unit} · {status}",
            )
        )
        if not row["pending"] and category != "Transfer":
            sums = totals.setdefault(unit, [D(0), D(0)])
            sums[int(amount < 0)] += amount
            if amount < 0:
                spent[unit, category] = spent.get((unit, category), D(0)) - amount
    flow = [
        dict(name=name, value=format(value, "f"), detail=unit)
        for unit, (income, expense) in totals.items()
        for name, value in [
            ("Income", income),
            ("Expenses", expense),
            ("Net cash flow", income + expense),
        ]
    ]
    budgets = []
    for unit, limits in book["budgets"].items():
        for category, limit in limits.items():
            used = spent.get((unit, category), D(0))
            budgets.append(
                dict(
                    name=category,
                    detail=f"{unit} · {used:f} of {limit}",
                    value=format(D(limit) - used, "f") + " left",
                )
            )
    return {
        "month": month,
        "checked": book["checked"],
        "Accounts": accounts,
        "Transactions": rows,
        "Cash flow": flow,
        "Budget": budgets,
    }


def prompt(label):
    value = input(label + " ").strip()
    if not value or not value.isprintable():
        raise ValueError()
    return value


def show(view):
    print(view["month"], "· Last bank check", view["checked"] or "Never")
    for page in ("Accounts", "Cash flow", "Budget", "Transactions"):
        print(page)
        for row in view[page]:
            print(*(ascii(row[k]) for k in ("name", "detail", "value")))


def edit(book, op):
    if op == "budget":
        unit = prompt("Currency code")
        category = prompt("Category")
        amount = D(prompt("Monthly limit"))
        if not amount.is_finite() or amount < 0 or abs(amount.adjusted()) > 1000:
            raise ValueError()
        book["budgets"].setdefault(unit, {})[category] = format(amount, "f")
        return
    query = prompt("Find merchant or date").casefold()
    matches = [
        r
        for r in book["rows"].values()
        if query in (r["name"] + " " + r["date"]).casefold()
    ]
    for i, row in enumerate(matches, 1):
        print(i, ascii(row))
    if op == "search" or not matches:
        return
    index = int(prompt("Row number"))
    if not 1 <= index <= len(matches):
        raise ValueError()
    row = matches[index - 1]
    if op == "reconcile":
        if row["pending"]:
            raise SystemExit("Pending items cannot be reconciled.")
        row["reconciled"] = not row.get("reconciled")
    elif op == "rule":
        book["rules"][row["name"].casefold()] = prompt("Default merchant category")
    else:
        row["category"] = prompt("Category")


def backup(book, archive, keyfile):
    if archive.parent.stat().st_dev == keyfile.parent.stat().st_dev:
        raise SystemExit("Use separate mounted media for the backup and recovery key.")
    key = os.urandom(32)
    encrypted = seal(key, pack({k: book[k] for k in FIELDS}), BACKUP)
    write(keyfile, key)
    write(archive, encrypted)


def restore(archive, keyfile):
    payload = json.loads(unseal(keyfile.read_bytes(), archive.read_bytes(), BACKUP))
    if set(payload) != set(FIELDS):
        raise ValueError()
    return dict(empty(), **payload)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "op",
        choices="init dashboard connect sync disconnect report search category rule budget reconcile review invite pair export revoke backup restore".split(),
    )
    parser.add_argument("files", nargs="*", type=Path)
    parser.add_argument("--month", default=datetime.date.today().isoformat()[:7])
    args = parser.parse_args()
    op, files = args.op, args.files
    count = (
        2 if op in ("backup", "restore") else int(op in ("invite", "pair", "export"))
    )
    if len(files) != count:
        parser.error(f"{op} needs {count} file path(s)")
    datetime.date.fromisoformat(args.month + "-01")
    if not sys.stdin.isatty() or not sys.stdout.isatty():
        raise SystemExit("Use a private interactive terminal.")
    os.umask(0o077)
    resource.setrlimit(resource.RLIMIT_CORE, (0, 0))
    signal.alarm(600)
    HOME.mkdir(mode=0o700, parents=True, exist_ok=True)
    lock = (HOME / "lock").open("a")
    fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    if op in ("init", "restore"):
        Record("ledger", empty() if op == "init" else restore(*files))
        print("Books ready. Run connect to authorize Mercury.")
        return
    record = Record("ledger")
    book = record.data
    if op in ("connect", "sync", "disconnect"):
        delta = connector(op, book["cursor"])
        if op == "disconnect":
            book["cursor"] = None
        else:
            if book["accounts"].keys() != delta["accounts"].keys():
                for account in delta["accounts"].values():
                    print(ascii(account["name"]), ascii(account["mask"]))
                if book["accounts"] and book["rows"]:
                    raise SystemExit(
                        "Account IDs changed. Import stopped to prevent duplicate history."
                    )
                if input("Type IMPORT to include these accounts. ") != "IMPORT":
                    raise SystemExit("No import. Use disconnect to revoke the grant.")
            merge(book, delta)
            print("Last bank check", book["checked"], ascii(delta["status"]))
        record.save(book)
    elif op == "dashboard":
        from dashboard import dashboard

        dashboard(report(book, args.month))
    elif op == "report":
        show(report(book, args.month))
    elif op == "review":
        for row in book["review"]:
            print(ascii(row))
    elif op == "invite":
        pair.invite(record, *files)
    elif op == "pair":
        pair.accept(record, *files)
    elif op == "export":
        if (
            input("Type EXPORT to send this month and balances to your paired phone. ")
            == "EXPORT"
        ):
            pair.export(record, report(book, args.month), *files)
    elif op == "revoke":
        book.pop("peer", None)
        book.pop("invitation", None)
        record.save(book)
    elif op == "backup":
        if input("Type BACKUP to create a recovery copy. ") == "BACKUP":
            backup(book, *files)
    else:
        edit(book, op)
        if op != "search":
            record.save(book)


if __name__ == "__main__":
    try:
        main()
    except FileExistsError:
        sys.exit("Destination already exists. No overwrite allowed.")
    except FileNotFoundError:
        sys.exit("Missing file. Use init for new books.")
    except (KeyboardInterrupt, Exception):
        sys.exit(
            "Operation stopped. Check input, permissions, hardware and data integrity."
        )
