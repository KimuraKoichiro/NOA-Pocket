#!/bin/bash
set -eu
# Run after assembleDebug using the same Gradle user home.
stdlib=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/2.2.21" -name kotlin-stdlib-2.2.21.jar | head -1)
cp="app/build/tmp/kotlin-classes/debug:build/host:$stdlib"
javac -cp "$cp" -d build/host docs/verification/Recovery.java
dir=$(mktemp -d)
rc=0
java -ea -cp "$cp" io.noa.pocket.Recovery "$dir" terminate || rc=$?
test "$rc" -eq 86
java -ea -cp "$cp" io.noa.pocket.Recovery "$dir" recover
