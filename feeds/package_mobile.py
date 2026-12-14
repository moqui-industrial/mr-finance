"""Build the Linux connector with an explicit list of source files."""
from pathlib import Path
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

source = Path(__file__).resolve().parent
target = source.parent / "build/mr-finance.pyz"
files = ("connect", "mobile.py", "pair_code.py", "plaid_mercury.py", "statement.py")
launcher = '''import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

if sys.argv[1:] in (["-h"], ["--help"]):
    print("Mr. Finance Connect — python3 mr-finance.pyz [start|pair|configure|unpair|disconnect --book personal|company]")
    sys.exit()
with tempfile.TemporaryDirectory() as folder:
    with zipfile.ZipFile(sys.argv[0]) as archive:
        for name in %r:
            (Path(folder) / name).write_bytes(archive.read(name))
    try:
        status = subprocess.call(["bash", str(Path(folder) / "connect"), *sys.argv[1:]])
        if status and status != 130 and sys.stdin.isatty():
            input("Press Enter to close.")
        sys.exit(status)
    except KeyboardInterrupt:
        sys.exit(130)
''' % (files,)

target.parent.mkdir(exist_ok=True)
with target.open("wb") as stream:
    stream.write(b"#!/usr/bin/env python3\n")
    with ZipFile(stream, "w") as archive:
        archive.writestr(ZipInfo("__main__.py"), launcher, ZIP_DEFLATED)
        for name in files:
            archive.writestr(ZipInfo(name), (source / name).read_bytes(), ZIP_DEFLATED)
target.chmod(0o755)
