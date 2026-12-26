#!/bin/sh
set -eu
test -d vendor/mgba || git clone --depth 1 -b 0.10.5 https://github.com/mgba-emu/mgba.git vendor/mgba
test "$(git -C vendor/mgba rev-parse HEAD)" = 26b7884bc25a5933960f3cdcd98bac1ae14d42e2
git -C vendor/mgba diff --quiet HEAD
