"""Build the Finance launcher alongside a dedicated copy of the MR mobile client."""
from contextlib import ExitStack
from pathlib import Path
import subprocess
import sys

HERE = Path(__file__).resolve().parent


def customize(source):
    resume = "    askForCallsOnce()\n    tellForceStopOnce()"
    start = "  /**\n   * What calls need, asked once"
    end = "  /**\n   * Android 14+ lets the user turn off the full-screen intent"
    if any(source.count(marker) != 1 for marker in (resume, start, end)):
        raise RuntimeError("Unsupported mobile client. Check the pinned framework revision.")
    snippet = (HERE / "network.kt").read_text()
    source = source.replace(resume, "    checkFinanceNetwork()")
    return source[:source.index(start)] + snippet + "\n" + source[source.index(end):]


def launcher(source):
    start = source.index('            <intent-filter>\n                <action android:name="android.intent.action.MAIN"')
    end = source.index('            </intent-filter>', start) + len('            </intent-filter>')
    original = source[start:end]
    activity = """
        <activity android:name=".PairScanner" android:exported="false"
            android:theme="@style/zxing_CaptureTheme" android:screenOrientation="portrait"/>
        <activity android:name=".FinanceActivity" android:exported="true"
            android:windowSoftInputMode="adjustResize" android:label="Mr. Finance">
""" + original + """
        </activity>
"""
    return (source[:start] + source[end:]).replace("</application>", activity + "    </application>")


def stage(stack, path, content):
    original = path.read_bytes() if path.exists() else None
    def restore():
        if path.read_bytes() != content:
            raise RuntimeError(f"Concurrent modification of {path}. Check before restoring.")
        if original is None:
            path.unlink()
        else:
            path.write_bytes(original)
    path.write_bytes(content)
    stack.callback(restore)


if __name__ == "__main__":
    app = Path("crates/moqui-mobile/gen/android/app")
    java = app / "src/main/java/org/moqui/mobile"
    activity = java / "MainActivity.kt"
    manifest = app / "src/main/AndroidManifest.xml"
    gradle = app / "build.gradle.kts"
    with ExitStack() as stack:
        stage(stack, activity, customize(activity.read_text()).encode())
        stage(stack, manifest, launcher(manifest.read_text()).encode())
        stage(stack, gradle, gradle.read_bytes() + b'\ndependencies { implementation("com.plaid.link:sdk-core:6.4.0"); implementation("com.journeyapps:zxing-android-embedded:4.3.0") }\n')
        for name in ("FinanceActivity.kt", "FinanceClient.kt"):
            if (java / name).exists():
                raise RuntimeError(f"Unexpected {name} in build checkout")
            stage(stack, java / name, (HERE / name).read_bytes())
        sys.exit(subprocess.call(sys.argv[1:]))
