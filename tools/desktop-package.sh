#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Makes the program for Linux and for Windows, with the Java that each needs inside, on a Linux
# computer. The same sources give the same files. Leaves them in desktop/build/packages.
# Needs: Java 21 for Gradle, dpkg-deb, zstd, zip, python3 and Pillow.
set -euo pipefail
cd "$(dirname "$0")/.."
export LC_ALL=C TZ=UTC
date=202601010000

# OpenJDK 21.0.13.1: the build of Microsoft for Linux, and that of Azul, from conda-forge, for Windows.
linux_url=https://packages.microsoft.com/ubuntu/22.04/prod/pool/main/m/msopenjdk-21/msopenjdk-21_21.0.13.1-2_amd64.deb
linux_sum=0b8014b75f4b841efebf97d71edba6a14bfc2561c8b6d30e6284886ba2ff4bf4
windows_url=https://conda.anaconda.org/conda-forge/win-64/openjdk-21.0.13.1-h18f690b_22.conda
windows_sum=321db04536d77cc84b792c7ab44441eab69cafcabd6b69cd6be25af347ce6165

root=$PWD out=$PWD/desktop/build/packages
# Each time in a new folder, which goes away at the end.
work=$(mktemp -d)
trap 'rm -rf "${work:?}"' EXIT
downloads=${GTD_DOWNLOADS:-$PWD/desktop/build/downloads}
version=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
mkdir -p "$out" "$downloads"

download() {
    local file=$downloads/${1##*/}
    echo "$2  $file" | sha256sum -c --status 2>/dev/null || curl -fsSL "$1" -o "$file"
    echo "$2  $file" | sha256sum -c --quiet
}
download "$linux_url" "$linux_sum" & a=$!
download "$windows_url" "$windows_sum" & b=$!
./gradlew :desktop:jarsLinux :desktop:jarsWindows --console=plain -q
wait $a; wait $b

dpkg-deb -x "$downloads/${linux_url##*/}" "$work/jdk-linux"
mkdir "$work/conda" "$work/jdk-windows"
python3 -I -c 'import sys, zipfile; zipfile.ZipFile(sys.argv[1]).extractall(sys.argv[2])' "$downloads/${windows_url##*/}" "$work/conda"
zstd -dcq "$work"/conda/pkg-*.tar.zst | tar -x -C "$work/jdk-windows"
java_linux=$(echo "$work"/jdk-linux/usr/lib/jvm/*) java_windows=$work/jdk-windows/Library/lib/jvm

# What the program uses, such as java.sql for the data, and what is only found while running: modern https, the certificates of
# Windows, the screen readers
# and the names of the months in the calendar.
modules=java.desktop,java.sql,java.logging,java.management,java.naming,java.instrument,jdk.unsupported,jdk.crypto.ec,jdk.accessibility,jdk.localedata
runtime() { # <modules of the system> <more modules> <where>
    env -u JAVA_TOOL_OPTIONS -u _JAVA_OPTIONS "$java_linux/bin/jlink" --module-path "$1" --add-modules "$modules$2" \
        --strip-java-debug-attributes --no-header-files --no-man-pages --include-locales=en,es,ca,gl,eu --compress zip-0 --output "$3"
}

# What the launcher of jpackage reads. It starts Java inside itself, with these jars.
configure() { # <app folder>
    {
        echo "[Application]"
        (cd "$1" && ls ./*.jar) | sed 's|^\./|app.classpath=$APPDIR/|'
        printf '%s\n' app.mainclass=gtd.desktop.MainKt "" "[JavaOptions]" \
            java-options=-Xmx768m java-options=-XX:+UseSerialGC java-options=-XX:TieredStopAtLevel=1 \
            java-options=-Xshare:auto java-options=--enable-native-access=ALL-UNNAMED \
            "java-options=-Djpackage.app-version=$version"
    } > "$1/Urdimbre.cfg"
}

launcher() { # <JDK> <where to extract it>
    env -u JAVA_TOOL_OPTIONS -u _JAVA_OPTIONS "$java_linux/bin/jmod" extract --dir "$2" "$1/jmods/jdk.jpackage.jmod"
}
resources=classes/jdk/jpackage/internal/resources

linux=$work/linux/urdimbre
mkdir -p "$linux/bin" "$linux/lib/app"
runtime "$java_linux/jmods" "" "$linux/lib/runtime"
cp desktop/build/jars-linux/*.jar "$linux/lib/app"
configure "$linux/lib/app"
launcher "$java_linux" "$work/launcher-linux"
install -m 755 "$work/launcher-linux/$resources/jpackageapplauncher" "$linux/bin/Urdimbre"
install -m 755 "$work/launcher-linux/$resources/libjpackageapplauncheraux.so" "$linux/lib/libapplauncher.so"
cp desktop/icon/icon.png "$linux/lib/Urdimbre.png"
cp desktop/package/linux/* LICENSE "$linux"
# The classes that the installer prepares, for the program to open sooner: see tools/desktop-classes.sh.
gzip -dc desktop/classes.txt.gz > "$linux/lib/app/classes.txt"
chmod 755 "$linux/instalar.sh"

windows=$work/windows/Urdimbre
mkdir -p "$windows/app"
runtime "$java_windows/jmods" ,jdk.crypto.mscapi "$windows/runtime"
cp desktop/build/jars-windows/*.jar "$windows/app"
configure "$windows/app"
launcher "$java_windows" "$work/launcher-windows"
install -m 644 "$work/launcher-windows/$resources/jpackageapplauncherw.exe" "$windows/Urdimbre.exe"
python3 - "$root/desktop/icon/icon.png" "$work/icons" <<'P'
import sys
from pathlib import Path
from PIL import Image
Path(sys.argv[2]).mkdir()
for size in (16, 24, 32, 48, 64, 256):
    Image.open(sys.argv[1]).convert("RGBA").resize((size, size), Image.LANCZOS).save(f"{sys.argv[2]}/{size}.png")
P
python3 tools/exe-icon.py "$windows/Urdimbre.exe" "$work/icons" Urdimbre "$version"
for file in desktop/package/windows/* LICENSE; do sed 's/$/\r/' "$file" > "$windows/$(basename "$file")"; done

find "$work/linux" "$work/windows" -exec touch -h -t "$date" {} +
tar -C "$work/linux" --sort=name --owner=0 --group=0 --numeric-owner -c urdimbre | gzip -9n > "$out/urdimbre-$version-linux.tar.gz"
rm -f "$out/urdimbre-$version-windows.zip"
(cd "$work/windows" && find Urdimbre | sort | zip -9qX "$out/urdimbre-$version-windows.zip" -@)
(cd "$out" && sha256sum -- *)
ls -l "$out"
