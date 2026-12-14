"""Refresh configured sandbox accounts once. Run from a scheduler with a private environment."""
import json
import os
import re
import sys
from datetime import datetime, timezone
from pathlib import Path
from subprocess import run


def snapshot_inbox(script, state_root):
    # Keep a symlinked component's installation path when locating its runtime.
    addon = script.absolute().parent.parent.parent
    if addon.parts[-3:] == ("runtime", "components", "addon"):
        return addon.parent.parent / "tmp/mr-finance"
    return state_root.parent / "inbox"


def refresh(config, root, execute=run):
    inbox = snapshot_inbox(Path(__file__), root)
    failures = 0
    seen = set()
    for index, item in enumerate(config, 1):
        try:
            bank = item["bank"]
            destination = item["organization"], item["method"]
            if bank not in ("mercury", "macu", "bluevine") or destination in seen:
                raise ValueError("Provider or destination")
            if not all(re.fullmatch(r"[A-Za-z0-9_-]{1,63}", value) for value in destination):
                raise ValueError("Destination")
            seen.add(destination)
            state = root / destination[0] / (destination[1] + ".json")
            state.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
            command = [sys.executable, "-B", str(Path(__file__).with_name("statement.py")), bank,
                       "--account", item["account"], "--organization", destination[0],
                       "--method", destination[1], "--inbox", str(inbox),
                       "--state", str(state)]
            if not item["account"]:
                raise ValueError("Missing account")
            env = os.environ.copy()
            if bank == "mercury":
                command += ["--start", item["start"], "--end", datetime.now(timezone.utc).date().isoformat()]
            else:
                if not item["institution"]:
                    raise ValueError("Missing institution")
                command += ["--institution", item["institution"]]
                env["PLAID_SANDBOX_ACCESS_TOKEN"] = env[bank.upper() + "_SANDBOX_ACCESS_TOKEN"]
            result = execute(command, env=env, capture_output=True, timeout=300)
            if result.returncode:
                raise RuntimeError("Exporter failed")
            if result.stderr:
                print(f"Account {index} needs correction review", file=sys.stderr)
            else:
                print(f"Account {index} snapshot ready")
        except Exception as error:
            failures += 1
            print(f"Account {index} failed ({type(error).__name__}). Check its configuration and provider.", file=sys.stderr)
    return failures


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: python3 refresh.py /private/directory/accounts.json")
    path = Path(sys.argv[1]).resolve()
    config = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(config, list) or not config:
        raise SystemExit("Supply a nonempty list of accounts")
    sys.exit(int(bool(refresh(config, path.parent / "state"))))
