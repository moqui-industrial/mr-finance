#!/usr/bin/env bash
# Run MR Finance Phase P10a telemetry unit and replay tests on the host JVM.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

android_jar=${ANDROID_JAR:-${ANDROID_HOME:-/nonexistent}/platforms/android-35/android.jar}
[ -f "$android_jar" ] || { echo "No android.jar: set ANDROID_JAR" >&2; exit 2; }

jars="${KOTLIN_JARS:-${XDG_CACHE_HOME:-$HOME/.cache}/mr-finance-journeys}"
compiler="$jars/kotlin-compiler-embeddable-2.1.0.jar"
stdlib="$jars/kotlin-stdlib-2.1.0.jar"
coroutines="$jars/kotlinx-coroutines-core-jvm-1.9.0.jar"
gson="$jars/gson-2.13.2.jar"
kotlin_cp="$compiler:$stdlib:$coroutines:$jars/kotlin-script-runtime-2.1.0.jar:$jars/kotlin-reflect-2.1.0.jar:$jars/kotlin-daemon-embeddable-2.1.0.jar:$jars/trove4j-1.0.20200330.jar:$jars/annotations-13.0.jar"
kotlinc() { java -cp "$kotlin_cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn -jvm-target 11 "$@"; }

src="$work/src"
mkdir -p "$src" "$work/fakes" "$work/clocked" "$work/release" "$work/tests"
cp -r "$root/android/phone/src/main/java" "$src/java"
released=(AttemptEmitter.kt Plaid.kt Connections.kt Ledger.kt Planning.kt Dashboard.kt Envelope.kt Vault.kt VaultCheck.kt FinanceActivity.kt)
classpath="$stdlib:$gson:$android_jar"
support="$root/test/journeys/support"

javac -nowarn -encoding UTF-8 -d "$work/fakes" -cp "$android_jar" $(find "$support/fakes" -name '*.java') "$support/Journey.java" \
    2> >(grep -v '^Note:' >&2)
javac -nowarn -d "$work/clocked" -cp "$compiler" "$support/Clocked.java"
kotlinc -module-name finance -cp "$work/fakes:$classpath" -d "$work/release" "${released[@]/#/$src/java/}"
java -cp "$compiler:$work/clocked" journeys.Clocked "$work/release"

kotlinc -module-name telemetry -Xfriend-paths="$work/release" -cp "$work/release:$work/fakes:$classpath" -d "$work/tests" \
    "$root/test/telemetry/AttemptEmitterTest.kt" "$support"/kotlin/*.kt

java -Duser.language=en -Duser.country=US -Duser.timezone=America/Denver -Djourney.root="$root" \
    -cp "$work/tests:$work/release:$work/fakes:$classpath" journeys.Journey telemetry.AttemptEmitterTest
