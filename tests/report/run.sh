#!/bin/sh
# Compile and run the host report checks. No device or emulator.
# Needs a JDK 17+, the Android API jar and an org.json jar:
#   ANDROID_JAR=/path/android.jar JSON_JAR=/path/json.jar sh tests/report/run.sh
set -eu
root=$(cd "$(dirname "$0")/../.." && pwd)
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
cp "$root/android/phone/src/main/java/IssueReport.java" "$out/IssueReport.java"
cp="$JSON_JAR:$ANDROID_JAR"
javac -J-Xmx256m --release 8 -nowarn -cp "$cp" -d "$out" "$out/IssueReport.java" \
    "$root/tests/report/ReportContract.java" "$root/tests/report/ReportOutcomes.java"
java -cp "$cp:$out" org.moqui.mobile.ReportContract
java -cp "$cp:$out" org.moqui.mobile.ReportOutcomes
