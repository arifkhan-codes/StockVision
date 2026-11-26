#!/bin/sh
cd "$(dirname "$0")" || exit 1
rm -rf out
javac -encoding UTF-8 -d out src/*.java && java -cp out Main
