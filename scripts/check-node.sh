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
(cd "$work"; java -jar "$jar" enqueue) < target/example.frame | grep -Fx SAVED
(cd "$work"; java -jar "$jar" status) | grep -Fx 'Depth(pending=1, quarantined=0)'
