#!/bin/sh
set -eu
scripts/core.sh
cmake -G Ninja -S app/src/main/cpp -B build/host -DCMAKE_BUILD_TYPE=Release
cmake --build build/host -j3
javac -d build/host app/src/main/java/io/noa/pocket/*.java app/src/androidTest/java/io/noa/pocket/Tone.java tests/Smoke.java
java -ea -Djava.library.path=build/host -cp build/host io.noa.pocket.Smoke
