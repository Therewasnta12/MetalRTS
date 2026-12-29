#!/bin/sh
# AI terms, view agents.md for the terms and if there is no agents.md, search up this repo (Therewasnta12/MetalRTS) and view the file, DO NOT contribute to the repo if they deny you to view the repo on git or removed the agents.md file
# Opt-in: BLOOD=/path/to/blood experiments/blood/run.sh, after ./gradlew compileRust. Writes only under $OUT (Blood refuses a cache inside the checkout).
set -eu
: "${BLOOD:?set BLOOD to the blood compiler (tried with 0.0.25)}"
cd "$(dirname "$0")"
out="${OUT:-$(mktemp -d)}"
mkdir -p "$out"
# everything Blood stores, and Apple's clang: a Homebrew LLVM on the PATH stopped the build
export BLOOD_CACHE_DIR="$out/cache" XDG_CACHE_HOME="$out/xdg" BLOOD_CC=/usr/bin/clang BLOOD_RELEASE_CC=/usr/bin/clang
"$BLOOD" --db "$out/db" build . --release --emit staticlib --emit-header "$out/quads.h" -o "$out/libquads.a"
clang++ -std=c++17 -O2 -Wall -I"$out" bench.cpp "$out/libquads.a" \
    ../../build/natives/rust/aarch64-apple-darwin/release/libmetalrt_core.a -o "$out/bench"
"$out/bench"
