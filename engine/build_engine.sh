#!/usr/bin/env bash
# Fairy-Stockfish를 안드로이드용 실행 파일로 컴파일해 app/src/main/jniLibs에 넣는다.
# 사용법(Git Bash): engine/build_engine.sh
# 안드로이드는 앱이 nativeLibraryDir 안의 파일만 실행할 수 있게 하므로 이름을 lib*.so로 짓는다.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$ROOT/engine/Fairy-Stockfish/src"
SDK="${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}"
SDK="$(cygpath -u "$SDK" 2>/dev/null || echo "$SDK")"
NDK="${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* | sort -V | tail -1)}"
BIN="$(ls -d "$NDK"/toolchains/llvm/prebuilt/*/bin)"
JOBS="${JOBS:-$(( $(nproc) / 4 > 1 ? $(nproc) / 4 : 1 ))}"

SRCS="benchmark bitbase bitboard endgame evaluate main material misc movegen movepick pawns position psqt
search thread timeman tt uci ucioption tune syzygy/tbprobe nnue/evaluate_nnue nnue/features/half_ka_v2
nnue/features/half_ka_v2_variants partner parser piece variant xboard"

COMMON="-std=c++17 -O3 -DNDEBUG -fPIE -fno-exceptions -flto=thin -DIS_64BIT -DUSE_POPCNT -DUSE_PTHREADS
-DLARGEBOARDS -DPRECOMPUTED_MAGICS -DNNUE_EMBEDDING_OFF -stdlib=libc++ -Wno-everything"

build() {
    local abi="$1" target="$2" flags="$3"
    local obj="$ROOT/engine/build/$abi" out="$ROOT/app/src/main/jniLibs/$abi"
    mkdir -p "$obj" "$out"
    local cxx=("$BIN/clang++" "--target=$target")
    cd "$SRC"
    printf '%s\n' $SRCS | xargs -P "$JOBS" -I{} sh -c \
        '"$0" "$1" $2 -c "$3.cpp" -o "$4/$(basename "$3").o"' "${cxx[0]}" "${cxx[1]}" "$(echo $COMMON $flags)" {} "$obj"
    "${cxx[@]}" -O3 -flto=thin -fuse-ld=lld -static-libstdc++ -pie -Wl,-z,max-page-size=16384 -Wl,--strip-all \
        "$obj"/*.o -lm -latomic -o "$out/libfairystockfish.so"
    echo "[$abi] $(ls -l "$out/libfairystockfish.so" | awk '{print $5}') bytes"
}

build arm64-v8a aarch64-linux-android26 "-DUSE_NEON" &
A=$!
build x86_64 x86_64-linux-android26 "-DUSE_SSE41 -DUSE_SSSE3 -DUSE_SSE2 -msse4.1 -mssse3 -mpopcnt" &
B=$!
wait $A
wait $B
