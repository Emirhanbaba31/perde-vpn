#!/usr/bin/env bash
# libam-go.so: amneziawg-android v2.3.7 çekirdeği + DNS süzgeci.
# Kullanım: native/derle.sh <abi|test> <çıktı klasörü>   (Linux, ANDROID_NDK_HOME gerekli)
set -euo pipefail
ABI=$1; CIKTI=$(mkdir -p "$2" && cd "$2" && pwd); KOK=$(cd "$(dirname "$0")" && pwd)
SURUM=v2.3.7; GO=1.24.4; GO_SHA=77e5da33bb72aeaef1ba4418b6fe511bc4d041873cbf82e5aa6318740df98717
IS=${IS_KLASORU:-$KOK/.is}; mkdir -p "$IS"; cd "$IS"
[ -d kaynak ] || git clone -q --depth 1 -b $SURUM https://github.com/zaneschepke/amneziawg-android kaynak
K=$IS/kaynak/tunnel/tools/libwg-go
if [ ! -x go/bin/go ]; then
  curl -sSfLo go.tgz https://dl.google.com/go/go$GO.linux-amd64.tar.gz
  echo "$GO_SHA  go.tgz" | sha256sum -c -; tar xzf go.tgz
  patch -p1 -f -N -d go < "$K/goruntime-boottime-over-monotonic.diff"
fi
export GOROOT=$IS/go PATH=$IS/go/bin:$PATH GOTOOLCHAIN=local
mkdir -p "$K/suzgec"; cp "$KOK"/suzgec/*.go "$K/suzgec/"; cp "$KOK"/kopru/* "$K/vpn/"
# Tek satırlık bağlantı noktası: tünel cihazı süzgeçle sarılır.
grep -q 'suzCihaz{tunnel}' "$K/vpn/vpn.go" || sed -i 's/device\.NewDevice(tunnel,/device.NewDevice(suzCihaz{tunnel},/' "$K/vpn/vpn.go"
grep -q 'suzCihaz{tunnel}' "$K/vpn/vpn.go"
cd "$K"
if [ "$ABI" = test ]; then
  go vet ./suzgec
  go test ./suzgec -race -count=1
  go test ./suzgec -run '^$' -bench . -benchtime 0.3s
  go test ./suzgec -run '^$' -fuzz FuzzPaket -fuzztime 20s
  exit
fi
case $ABI in
  arm64-v8a) export GOARCH=arm64; H=aarch64-linux-android24;;
  armeabi-v7a) export GOARCH=arm GOARM=7; H=armv7a-linux-androideabi24;;
  x86_64) export GOARCH=amd64; H=x86_64-linux-android24;;
  x86) export GOARCH=386; H=i686-linux-android24;;
esac
export GOOS=android CGO_ENABLED=1 CC=$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/$H-clang
export CGO_CFLAGS="-O2 -fPIC" CGO_LDFLAGS="-Wl,-soname=libam-go.so -Wl,--build-id=none -Wl,-z,max-page-size=16384"
mkdir -p "$CIKTI/$ABI"
go build -tags linux,notest,cgo -trimpath -buildvcs=false -buildmode c-shared \
  -ldflags="-s -w -X github.com/amnezia-vpn/amneziawg-go/ipc.socketDirectory=/data/data/app.perde.vpn/cache/amneziawg -buildid=" \
  -o "$CIKTI/$ABI/libam-go.so" .
ls -l "$CIKTI/$ABI"
