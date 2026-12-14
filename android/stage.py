"""Create a separate Finance frontend from the mobile shell staged by moq."""
import json
import os
import sys
import shutil
from pathlib import Path


def stage(target):
    here = Path(__file__).resolve().parent
    dest = target / "finance-shell"
    shutil.copytree(target / "mobile-shell", dest)
    shell = dest / "shell"
    index = shell / "index.html"
    html = index.read_text()
    start = '<script src="/shell/js/shell.js"></script>'
    bundle = shell / "js/bundled-screens.js"
    if html.count(start) != 1 or 'moqui.qvtBundled["Shell/SignIn"]' not in bundle.read_text():
        raise RuntimeError("Incompatible MR Moqui shell. Check the pinned framework revision.")
    html = html.replace(start, '<script src="/shell/js/finance.js"></script>\n    ' + start)
    index.write_text(html.replace('class="m-shell-starting">MR Moqui', 'class="m-shell-starting">Mr. Finance'))
    shutil.copyfile(here / "finance.js", shell / "js/finance.js")
    shutil.copyfile(here.parent / "screen/Finance/butler.png", shell / "butler.png")
    with (shell / "shell.css").open("a") as css:
        css.write("\n" + (here / "finance.css").read_text())


if __name__ == "__main__":
    if len(sys.argv) == 3:
        print(json.dumps({
            "version": sys.argv[1],
            "build": {"frontendDist": "../../target/finance-shell",
                      "beforeBuildCommand": 'python3 "$FINANCE_STAGE"'},
            "bundle": {"android": {"versionCode": int(sys.argv[2])}},
        }))
    else:
        stage(Path(os.environ["FINANCE_TARGET"]))
