#!/usr/bin/env bash
# Run the story journeys (test/journeys) and the contracts (test/contracts) on the host JVM.
# No Gradle build, no emulator, no phone, no network and no Plaid keys. The released Kotlin of android/phone is compiled
# unchanged with the Kotlin compiler against small fakes of the Android, AndroidX and Plaid Link classes it touches
# (test/journeys/support/fakes). A fake Android Keystore provider holds the vault key, and a fake Plaid API answers
# every https request (test/journeys/support/kotlin/FakePlaid.kt). Each step runs on a fixed date, time zone and
# locale: the test build of the released classes reads the journey clock (test/journeys/support/Clocked.java).
#
#   test/run-journeys.sh                 journeys and contracts
#   test/run-journeys.sh --existing      also the older host tests: the JUnit tests of android/phone/src/test that need
#                                        no Robolectric, and the report contract (tests/report)
#   test/run-journeys.sh --planted       also each planted break of test/journeys/planted-breaks.txt: the named
#                                        steps must fail on a copy of the sources with that change
#   test/run-journeys.sh --step <id>     one scenario step id (repeatable)
#
# Environment:
#   ANDROID_JAR   android.jar of API 35 (default: $ANDROID_HOME/platforms/android-35/android.jar)
#   PLANTED_FILE  another list of planted breaks, in the format of test/journeys/planted-breaks.txt (default: that file)
#   KOTLIN_JARS   a folder for the pinned Kotlin, Gson, JUnit and org.json jars (default: a cache folder; missing jars
#                 are downloaded from Maven Central and checked against their SHA-256)
# Exit 1 when any test fails.
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
existing=0 planted=0
steps=()
while [ $# -gt 0 ]; do
    case "$1" in
        --existing) existing=1 ;;
        --planted) planted=1 ;;
        --step) steps+=(--step "$2"); shift ;;
        *) echo "Unknown option $1" >&2; exit 2 ;;
    esac
    shift
done
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
android_jar=${ANDROID_JAR:-${ANDROID_HOME:-/nonexistent}/platforms/android-35/android.jar}
[ -f "$android_jar" ] || { echo "No android.jar: set ANDROID_JAR" >&2; exit 2; }

# Pinned tools: Maven Central path and SHA-256.
jars="${KOTLIN_JARS:-${XDG_CACHE_HOME:-$HOME/.cache}/mr-finance-journeys}"
mkdir -p "$jars"
fetch() {
    local file="$jars/${1##*/}"
    if [ ! -f "$file" ]; then
        curl -fsSL "https://repo1.maven.org/maven2/$1" -o "$file.part"
        mv "$file.part" "$file"
    fi
    echo "$2  $file" | sha256sum --check --quiet
    printf '%s' "$file"
}
compiler=$(fetch org/jetbrains/kotlin/kotlin-compiler-embeddable/2.1.0/kotlin-compiler-embeddable-2.1.0.jar c1b139a6f251c3b99e92befa326cb75d93a001d74c3ac601155a8cdb0d253783)
stdlib=$(fetch org/jetbrains/kotlin/kotlin-stdlib/2.1.0/kotlin-stdlib-2.1.0.jar d6f91b7b0f306cca299fec74fb7c34e4874d6f5ec5b925a0b4de21901e119c3f)
coroutines=$(fetch org/jetbrains/kotlinx/kotlinx-coroutines-core-jvm/1.9.0/kotlinx-coroutines-core-jvm-1.9.0.jar ad89c2892235e670f222d819cb3d81188143cb19a05b59df9889ae4269f5c70a)
kotlin_cp="$compiler:$stdlib:$coroutines"
kotlin_cp="$kotlin_cp:$(fetch org/jetbrains/kotlin/kotlin-script-runtime/2.1.0/kotlin-script-runtime-2.1.0.jar 15a2b82119e9f145ea028029bd31166584648a419157c20948c124fa33d40e50)"
kotlin_cp="$kotlin_cp:$(fetch org/jetbrains/kotlin/kotlin-reflect/2.1.0/kotlin-reflect-2.1.0.jar b5f608edfa98a8cfa2372cc12d18ada974be1c56c1093eff06cc061f4fc088b2)"
kotlin_cp="$kotlin_cp:$(fetch org/jetbrains/kotlin/kotlin-daemon-embeddable/2.1.0/kotlin-daemon-embeddable-2.1.0.jar 6aa581bd53c3500e380e4bb6b2407f6d233910012f425349c2ed5a8ddbe29eac)"
kotlin_cp="$kotlin_cp:$(fetch org/jetbrains/intellij/deps/trove4j/1.0.20200330/trove4j-1.0.20200330.jar c5fd725bffab51846bf3c77db1383c60aaaebfe1b7fe2f00d23fe1b7df0a439d)"
kotlin_cp="$kotlin_cp:$(fetch org/jetbrains/annotations/13.0/annotations-13.0.jar ace2a10dc8e2d5fd34925ecac03e4988b2c0f851650c94b8cef49ba1bd111478)"
gson=$(fetch com/google/code/gson/gson/2.13.2/gson-2.13.2.jar dd0ce1b55a3ed2080cb70f9c655850cda86c206862310009dcb5e5c95265a5e0)
kotlinc() { java -cp "$kotlin_cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn -jvm-target 11 "$@"; }

# The released sources. Paths under $src are those of planted-breaks.txt. IssueReport.java is replaced by a fake menu
# button (its packet and receipt have their own contract in tests/report).
src="$work/src"
mkdir -p "$src"
cp -r "$root/android/phone/src/main/java" "$src/java"
released=(AttemptEmitter.kt Plaid.kt Connections.kt Ledger.kt Planning.kt Dashboard.kt Envelope.kt Vault.kt VaultCheck.kt FinanceActivity.kt)
classpath="$stdlib:$gson:$android_jar"

support="$root/test/journeys/support"
fakes="$work/fakes"
mkdir -p "$fakes"
javac -nowarn -encoding UTF-8 -d "$fakes" -cp "$android_jar" $(find "$support/fakes" -name '*.java') "$support/Journey.java" \
    2> >(grep -v '^Note:' >&2)
clocked="$work/clocked"
mkdir -p "$clocked"
javac -nowarn -d "$clocked" -cp "$compiler" "$support/Clocked.java"

# The released code from the sources in $1, into $2.
build() {
    mkdir -p "$2"
    kotlinc -module-name finance -cp "$fakes:$classpath" -d "$2" "${released[@]/#/$1/java/}"
    # The phone's fixed calendar: the class files (not the sources) read fake.Clock in place of the system clock.
    java -cp "$compiler:$clocked" journeys.Clocked "$2"
}
build "$src" "$work/release"
journeys="$work/journeys"
mkdir -p "$journeys"
kotlinc -module-name journeys -Xfriend-paths="$work/release" -cp "$work/release:$fakes:$classpath" -d "$journeys" \
    "$root"/test/journeys/*.kt "$root"/test/contracts/*.kt "$support"/kotlin/*.kt
listings=()
for f in "$root"/test/journeys/*.kt; do listings+=("journeys.$(basename "$f" .kt)"); done
for f in "$root"/test/contracts/*.kt; do listings+=("contracts.$(basename "$f" .kt)"); done
run() { # <released classes> [--step id]...
    local classes=$1
    shift
    java -Duser.language=en -Duser.country=US -Duser.timezone=America/Denver -Djourney.root="$root" -cp "$journeys:$classes:$fakes:$classpath" journeys.Journey "${listings[@]}" "$@"
}

status=0
run "$work/release" "${steps[@]}" || status=1

if [ "$planted" = 1 ]; then
    echo "# planted breaks"
    n=0 caught=0
    while IFS='|' read -r ids file change; do
        ids=$(echo "$ids" | tr -d ' ') file=$(echo "$file" | tr -d ' ') change=$(echo "$change" | sed 's/^ *//;s/ *$//')
        case "$ids" in ''|\#*) continue ;; esac
        n=$((n + 1))
        copy="$work/planted$n"
        mkdir -p "$copy"
        cp -r "$src" "$copy/src"
        CHANGE="$change" perl -0pi -e 'eval "\$_ =~ $ENV{CHANGE}" or die "no match\n"' "$copy/src/$file" 2>/dev/null || true
        if cmp -s "$src/$file" "$copy/src/$file"; then
            echo "not ok planted $n: the change does not apply to $file: $change"; status=1; continue
        fi
        args=()
        for id in ${ids//,/ }; do args+=(--step "$id"); done
        log="$copy/log"
        if ! build "$copy/src" "$copy/classes" > "$log" 2>&1; then
            echo "not ok planted $n: the copy does not compile with $file: $change"; grep -m 5 error "$log" | sed 's/^/    /' || true
            status=1; rm -rf "$copy"; continue
        fi
        run "$copy/classes" "${args[@]}" >> "$log" 2>&1 || true
        missed=()
        for id in ${ids//,/ }; do grep -q "^not ok [A-Za-z]* $id " "$log" || missed+=("$id"); done
        if [ ${#missed[@]} -eq 0 ]; then
            caught=$((caught + 1))
            echo "ok planted $n ($ids): $(grep -c '^not ok' "$log") step(s) fail with $file: $change"
        else
            echo "not ok planted $n: still passing: ${missed[*]} with $file: $change"; status=1
        fi
        rm -rf "$copy"
    done < "${PLANTED_FILE:-$root/test/journeys/planted-breaks.txt}"
    echo "# planted breaks: $caught of $n caught"
fi

if [ "$existing" = 1 ]; then
    junit=$(fetch junit/junit/4.13.2/junit-4.13.2.jar 8e495b634469d64fb8acfa3495a065cbacc8a0fff55ce1e31007be4c16dc57d3)
    junit="$junit:$(fetch org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar 66fdef91e9739348df7a096aa384a5685f4e875584cce89386a7a47251c4d8e9)"
    tests=(ConnectionsTest PlaidTest PlanningTest LedgerTest EnvelopeTest)
    echo "# existing: the host JUnit tests of android/phone (${tests[*]}); DashboardUiTest needs Robolectric and Gradle"
    unit="$work/unit"
    mkdir -p "$unit"
    sources=()
    for t in "${tests[@]}"; do sources+=("$root/android/phone/src/test/java/$t.kt"); done
    (kotlinc -cp "$junit:$stdlib:$gson" -d "$unit" "$src"/java/{Plaid,Connections,Ledger,Planning,Dashboard,Envelope}.kt "${sources[@]}" \
        && java -cp "$unit:$junit:$stdlib:$gson" org.junit.runner.JUnitCore "${tests[@]/#/org.moqui.mrfinance.}") || status=1
    echo "# existing: the report contract (tests/report)"
    json=$(fetch org/json/json/20240303/json-20240303.jar 3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed)
    report="$work/report"
    mkdir -p "$report"
    (javac --release 8 -nowarn -cp "$json:$android_jar" -d "$report" "$root/android/phone/src/main/java/IssueReport.java" \
        "$root/tests/report/ReportContract.java" 2>/dev/null \
        && java -cp "$json:$android_jar:$report" org.moqui.mobile.ReportContract && echo "report contract passed") || status=1
fi
exit $status
