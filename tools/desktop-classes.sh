#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Writes down which classes of Java the program for Linux uses, in desktop/classes.txt.gz. With that list its
# installer prepares them, and the program opens in half the time. What is new and not in it only opens more
# slowly, so it is enough to do it again now and then, such as when the libraries change.
#
# Needs a screen (Xvfb is enough) and what tools/desktop-test.py needs, which is what uses the program.
# Usage: tools/desktop-classes.sh <folder of the program for Linux> <the rest of what desktop-test.py takes>
set -euo pipefail
work=$(mktemp -d)
trap 'rm -rf "${work:?}"' EXIT
cp -Rp "$1" "$work/program"
shift
# Each time that it opens it writes a list of its own.
cat > "$work/program/bin/listing" <<END
#!/bin/sh
sed "s|^java-options=-Xshare:auto\$|java-options=-Xshare:off\njava-options=-XX:DumpLoadedClassList=$work/\$\$.txt|" "$work/Urdimbre.cfg" > "$work/program/lib/app/Urdimbre.cfg"
exec "$work/program/bin/Urdimbre"
END
chmod +x "$work/program/bin/listing"
cp "$work/program/lib/app/Urdimbre.cfg" "$work"
here=$(cd "$(dirname "$0")" && pwd)
python3 "$here/desktop-test.py" "$work/program/bin/listing" "$@"
# Without the numbers, which are of each run, and in order, so that the same uses give the same file.
cat "$work"/[0-9]*.txt | grep -vE '^#|source:' | sed 's| id: [0-9]*$||' | LC_ALL=C sort -u | gzip -9n > "$here/../desktop/classes.txt.gz"
ls -l "$here/../desktop/classes.txt.gz"
