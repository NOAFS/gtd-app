#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Makes the converter for Linux and for Windows, with the Java that each needs inside. See docs/converter.md.
# Leaves them in converter/build/packages. Needs the same as desktop-package.sh, except for Pillow.
set -euo pipefail
cd "$(dirname "$0")/.."
export LC_ALL=C TZ=UTC
# The same Java as the program for the computer.
source <(grep -E '^(linux|windows)_(url|sum)=' tools/desktop-package.sh)
out=$PWD/converter/build/packages
work=$(mktemp -d)
trap 'rm -rf "${work:?}"' EXIT
downloads=${GTD_DOWNLOADS:-$PWD/desktop/build/downloads}
mkdir -p "$out" "$downloads"

download() {
    local file=$downloads/${1##*/}
    echo "$2  $file" | sha256sum -c --status 2>/dev/null || curl -fsSL "$1" -o "$file"
    echo "$2  $file" | sha256sum -c --quiet
}
download "$linux_url" "$linux_sum" & a=$!
download "$windows_url" "$windows_sum" & b=$!
./gradlew :converter:installDist --console=plain -q
wait $a; wait $b

dpkg-deb -x "$downloads/${linux_url##*/}" "$work/jdk-linux"
mkdir "$work/conda" "$work/jdk-windows"
python3 -I -c 'import sys, zipfile; zipfile.ZipFile(sys.argv[1]).extractall(sys.argv[2])' "$downloads/${windows_url##*/}" "$work/conda"
zstd -dcq "$work"/conda/pkg-*.tar.zst | tar -x -C "$work/jdk-windows"
java_linux=$(echo "$work"/jdk-linux/usr/lib/jvm/*) java_windows=$work/jdk-windows/Library/lib/jvm

make_for() { # <system> <modules of the system> <more modules>
    local folder=$work/$1/urdimbre-converter
    mkdir -p "$folder"
    env -u JAVA_TOOL_OPTIONS -u _JAVA_OPTIONS "$java_linux/bin/jlink" --module-path "$2" \
        --add-modules "java.desktop,java.logging,java.management,java.naming,jdk.unsupported,jdk.crypto.ec$3" \
        --strip-java-debug-attributes --no-header-files --no-man-pages --compress zip-6 --output "$folder/java"
    cp -r converter/build/install/urdimbre-converter/lib "$folder/lib"
    cp LICENSE "$folder"
}
options='-Xshare:auto -XX:TieredStopAtLevel=1 --enable-native-access=ALL-UNNAMED'
make_for linux "$java_linux/jmods" ""
cat > "$work/linux/urdimbre-converter/urdimbre-converter" <<E
#!/bin/sh
here=\$(dirname "\$(readlink -f "\$0")")
exec "\$here/java/bin/java" $options -cp "\$here/lib/*" gtd.converter.MainKt "\$@"
E
chmod 755 "$work/linux/urdimbre-converter/urdimbre-converter"
make_for windows "$java_windows/jmods" ,jdk.crypto.mscapi
# With pause, so that the window stays when it is opened with the mouse.
printf '%s\r\n' '@echo off' 'chcp 65001 > nul' \
    "\"%~dp0java\\bin\\java\" $options -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp \"%~dp0lib\\*\" gtd.converter.MainKt %*" 'pause' \
    > "$work/windows/urdimbre-converter/urdimbre-converter.bat"

tar -C "$work/linux" --owner=0 --group=0 --numeric-owner -czf "$out/urdimbre-converter-linux.tar.gz" urdimbre-converter
rm -f "$out/urdimbre-converter-windows.zip"
(cd "$work/windows" && zip -9qrX "$out/urdimbre-converter-windows.zip" urdimbre-converter)
ls -l "$out"
