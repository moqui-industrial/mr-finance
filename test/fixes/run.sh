#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
android_jar=${ANDROID_JAR:-${ANDROID_HOME:-/nonexistent}/platforms/android-35/android.jar}
jars="${KOTLIN_JARS:-${XDG_CACHE_HOME:-$HOME/.cache}/mr-finance-journeys}"
compiler="$jars/kotlin-compiler-embeddable-2.1.0.jar"
stdlib="$jars/kotlin-stdlib-2.1.0.jar"
coroutines="$jars/kotlinx-coroutines-core-jvm-1.9.0.jar"
gson="$jars/gson-2.13.2.jar"
kotlin_cp="$compiler:$stdlib:$coroutines:$jars/kotlin-script-runtime-2.1.0.jar:$jars/kotlin-reflect-2.1.0.jar:$jars/kotlin-daemon-embeddable-2.1.0.jar:$jars/trove4j-1.0.20200330.jar:$jars/annotations-13.0.jar"
kotlinc() { java -cp "$kotlin_cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn -jvm-target 11 "$@"; }

support="$root/test/journeys/support"
classpath="$stdlib:$gson:$android_jar"
mkdir -p "$work/fakes" "$work/clocked" "$work/release" "$work/fixes"
javac -nowarn -encoding UTF-8 -d "$work/fakes" -cp "$android_jar" $(find "$support/fakes" -name '*.java') "$support/Journey.java" 2>/dev/null
javac -nowarn -d "$work/clocked" -cp "$compiler" "$support/Clocked.java"
kotlinc -module-name finance -cp "$work/fakes:$classpath" -d "$work/release" "$root"/android/phone/src/main/java/*.kt
java -cp "$compiler:$work/clocked" journeys.Clocked "$work/release"
kotlinc -module-name fixes -Xfriend-paths="$work/release" -cp "$work/release:$work/fakes:$classpath" -d "$work/fixes" \
    "$support"/kotlin/*.kt "$root/test/fixes/LockDuringLinkTest.kt"
java -Duser.language=en -Duser.country=US -Duser.timezone=America/Denver -Djourney.root="$root" \
    -cp "$work/fixes:$work/release:$work/fakes:$classpath" journeys.Journey fixes.LockDuringLinkTest
