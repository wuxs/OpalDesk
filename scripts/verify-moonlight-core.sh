#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
ref=bridge/build/gamestream-client-reference
revision=f007641bd148a0d2f3b611178f4f606facb9156b
if [[ ! -d "$ref/.git" ]]; then
    git clone https://github.com/moonlight-stream/moonlight-common-c.git "$ref"
    git -C "$ref" checkout "$revision"
fi
[[ "$(git -C "$ref" rev-parse HEAD)" == "$revision" ]] || { echo "Reference revision mismatch"; exit 2; }
git -C "$ref" submodule update --init enet nanors
openssl="$(brew --prefix openssl@3 2>/dev/null || true)"
if [[ -z "$openssl" || ! -f "$openssl/include/openssl/evp.h" ]]; then
    openssl=bridge/build/gamestream-openssl
    if [[ ! -d "$openssl/.git" ]]; then
        git clone --depth 1 --branch openssl-3.5.0 https://github.com/openssl/openssl.git "$openssl"
    fi
    if [[ ! -f "$openssl/libcrypto.a" ]]; then
        (cd "$openssl" && perl Configure darwin64-arm64-cc no-shared no-tests no-apps no-docs && make -j6 build_libs)
    fi
    crypto_link=("$openssl/libcrypto.a")
else
    crypto_link=(-L"$openssl/lib" -lcrypto)
fi
mkdir -p bridge/build/gamestream
clang -std=gnu11 -O2 -DNDEBUG -DHAS_SOCKLEN_T -DHAS_FCNTL -DHAS_IOCTL -DHAS_POLL \
    -DHAS_GETADDRINFO -DHAS_GETNAMEINFO -DHAS_INET_PTON -DHAS_INET_NTOP -DHAS_MSGHDR_FLAGS \
    -I"$ref/src" -I"$ref/enet/include" -I"$ref/nanors" -I"$ref/nanors/deps/obl" \
    -I"$openssl/include" \
    bridge/native/moonlight_core_test_client.c "$ref"/src/*.c \
    "$ref"/enet/{callbacks,compress,host,list,packet,peer,protocol,unix}.c \
    "$ref"/nanors/rs.c "$ref"/nanors/deps/obl/{oblas_common,oblas_lite}.c \
    "${crypto_link[@]}" -o bridge/build/gamestream/moonlight-core-test
bash scripts/verify-android.sh :bridge:testGameStreamMoonlightCore
