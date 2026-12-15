#!/usr/bin/env bash
# Run from repository root, with TEST_CP pointing to the pinned host dependencies.
set -euo pipefail
: "${TEST_CP:?See tools/download-bench/README.md}"
tool="$(cd "$(dirname "$0")" && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
if [[ -n "${BASELINE:-}" ]]; then
    git archive "$BASELINE" android/app/src/{main,test}/java | tar -x -C "$work"
    cd "$work"
fi
src=android/app/src/main/java
app=$src/webtor/app
test=android/app/src/test/java/webtor/app
mkdir -p "$work/java"
javac -d "$work/java" "$src"/us/shandian/giga/get/CineTorDownload*.java
export CP="$work/kotlin:$work/java:$TEST_CP"
kotlinc -classpath "$work/java:$TEST_CP" -d "$work/kotlin" "$tool"/{Bench,Host}.kt \
    "$app/OnlineMediaPolicy.kt" "$app"/OnlineDownload{Jobs,Runner,Rate,Policy,Parallel,Transfer,HttpTransport,Catalog}.kt \
    "$test"/OnlineDownload*Test.kt
tests=()
for f in "$test"/OnlineDownload*Test.kt; do tests+=("webtor.app.$(basename "$f" .kt)"); done
java -cp "$CP" org.junit.runner.JUnitCore "${tests[@]}" >&2
if [[ " $* " == *" giga "* ]]; then OUT="$work/java" bash "$tool/giga.sh"; fi
python3 "$tool/bench.py" "$@"
