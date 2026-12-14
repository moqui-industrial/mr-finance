"""Scope Android permission handling to the Finance build of the shared client."""
from pathlib import Path
import subprocess
import sys


def customize(source):
    resume = "    askForCallsOnce()\n    tellForceStopOnce()"
    start = "  /**\n   * What calls need, asked once"
    end = "  /**\n   * Android 14+ lets the user turn off the full-screen intent"
    if any(source.count(marker) != 1 for marker in (resume, start, end)):
        raise RuntimeError("Unsupported mobile client. Check the pinned framework revision.")
    snippet = Path(__file__).with_name("network.kt").read_text()
    source = source.replace(resume, "    checkFinanceNetwork()")
    return source[:source.index(start)] + snippet + "\n" + source[source.index(end):]


if __name__ == "__main__":
    activity = Path("crates/moqui-mobile/gen/android/app/src/main/java/org/moqui/mobile/MainActivity.kt")
    original = activity.read_text()
    staged = customize(original)
    try:
        activity.write_text(staged)
        sys.exit(subprocess.call(sys.argv[1:]))
    finally:
        if activity.read_text() == staged:
            activity.write_text(original)
        else:
            raise RuntimeError("Activity changed during build. Check it before restoring.")
