#!/usr/bin/env bash
set -euo pipefail
src="$1"
out="$2"
compiler="$3"
mkdir -p "$out"
cd "$out"
if [[ "$compiler" == *aarch64-linux-android* ]]; then
  bin="$(dirname "$compiler")"
  CC="$compiler" AR="$bin/llvm-ar" RANLIB="$bin/llvm-ranlib" CFLAGS="-O2 -fPIC" \
    bash "$src/configure" --host=aarch64-linux-android --disable-maintainer-mode --disable-shared --enable-static --disable-doc --disable-extra-programs --disable-rtcd
else
  CC="$compiler" CFLAGS="-O2 -fPIC" bash "$src/configure" --disable-maintainer-mode --disable-shared --enable-static --disable-doc --disable-extra-programs
fi
make -j 8 libopus.la
