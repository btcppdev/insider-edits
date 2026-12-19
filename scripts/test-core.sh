#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
mkdir -p .tools/core-tests
javac -d .tools/core-tests app/src/main/java/dev/btcpp/insideredits/Manuscript.java tests/ManuscriptTest.java
java -cp .tools/core-tests ManuscriptTest
