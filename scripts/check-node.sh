#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p target
flags=(-std=c17 -Wall -Wextra -Wconversion -Werror -pedantic)
cc "${flags[@]}" -fsanitize=undefined -fno-sanitize-recover=all node/frame.c node/test.c -o target/test-node
target/test-node
cc "${flags[@]}" node/frame.c node/sample.c -o target/sample
target/sample > target/example.frame
jar="$PWD/target/minerelay-1.0.0-cli.jar"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
frame="$PWD/target/example.frame"
cd "$work"

java -jar "$jar" enqueue < "$frame" | grep -Fx SAVED
java -jar "$jar" enqueue < "$frame" | grep -Fx DUPLICATE
if java -jar "$jar" enqueue < /dev/null 2> error.log; then
    echo "An empty frame should have failed" >&2
    exit 1
fi
grep -q '28-byte sensor frame' error.log
java -jar "$jar" status | grep -Fx '1 pending, 0 quarantined'
