#!/bin/sh
# Native tests (host g++): sh native/tests/run.sh from android2/desktop, or from here.
set -e
cd "$(dirname "$0")"
out=${TMPDIR:-/tmp}/libretherm_native_tests
mkdir -p "$out"
g++ -std=c++17 -O2 -Wall -o "$out/sr_core_test" sr_core_test.cpp
"$out/sr_core_test"
