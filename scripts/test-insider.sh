#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
# Android's org.json implementation for JVM tests only. No extra dependency in the APK.
jar=.tools/android-json.jar
mkdir -p .tools/core-tests
if [ ! -f "$jar" ]; then
    curl -fsS --max-time 60 -o "$jar" https://repo.maven.apache.org/maven2/com/vaadin/external/google/android-json/0.0.20131108.vaadin1/android-json-0.0.20131108.vaadin1.jar
fi
echo "dfb7bae2f404cfe0b72b4d23944698cb716b7665171812a0a4d0f5926c0fac79  $jar" | shasum -a 256 -c -
src=app/src/main/java/dev/btcpp/insideredits
javac --release 17 -encoding UTF-8 -cp "$jar" -d .tools/core-tests \
    "$src/Manuscript.java" "$src/Api.java" "$src/DeviceLogin.java" "$src/Insider.java" "$src/Review.java" "$src/DraftList.java" "$src/Suggestions.java" \
    "$src/Reading.java" "$src/ProofMark.java" "$src/NoteMarkers.java" "$src/ConnectionInfo.java" "$src/Writing.java" tests/InsiderTest.java tests/EditingTest.java tests/WritingTest.java tests/SuggestionsTest.java
java -cp ".tools/core-tests:$jar" dev.btcpp.insideredits.InsiderTest
java -cp ".tools/core-tests:$jar" dev.btcpp.insideredits.EditingTest
java -cp ".tools/core-tests:$jar" dev.btcpp.insideredits.WritingTest
java -cp ".tools/core-tests:$jar" dev.btcpp.insideredits.SuggestionsTest
