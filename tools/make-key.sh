#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Makes the key that signs the versions of the app, on the computer of whoever is going to keep it.
# Only the person who publishes the app needs it, once. Needs openssl: any Linux has it, and on
# Windows it comes with Git Bash. See docs/signing.md.
set -euo pipefail
export MSYS_NO_PATHCONV=1
umask 077
folder=${1:-$HOME/urdimbre-key}
if [ -e "$folder" ]; then echo "$folder already exists, and a key is never written over." >&2; exit 1; fi

read -rsp "Password for the key, 12 characters or more: " PASSWORD; echo
[ ${#PASSWORD} -ge 12 ] || { echo "It is too short." >&2; exit 1; }
read -rsp "Again: " again; echo
[ "$PASSWORD" = "$again" ] || { echo "They are not the same." >&2; exit 1; }
export PASSWORD

mkdir -p "$folder"
work=$(mktemp -d)
trap 'rm -rf "${work:?}"' EXIT
# Without the name of anybody: it can be read in every copy of the app. Android wants it to last for decades.
openssl req -x509 -newkey rsa:4096 -sha256 -days 36500 -subj "/CN=Urdimbre" \
    -keyout "$work/key.pem" -out "$work/certificate.pem" -passout env:PASSWORD 2>/dev/null
openssl pkcs12 -export -name urdimbre -inkey "$work/key.pem" -in "$work/certificate.pem" \
    -passin env:PASSWORD -passout env:PASSWORD -out "$folder/urdimbre.p12"
openssl base64 -A -in "$folder/urdimbre.p12" -out "$folder/for-github.txt"
# So that a terminal does not show its own text on the same line, and it gets copied too.
echo >> "$folder/for-github.txt"
sum=$(openssl x509 -in "$work/certificate.pem" -outform DER | openssl dgst -sha256 -r | cut -d' ' -f1)
echo "$sum" > "$folder/fingerprint.txt"

echo
echo "Done, in $folder:"
echo "  urdimbre.p12     the key. Keep it in two places, and the password in your password manager."
echo "  for-github.txt   the same key as text, to paste in GitHub. Delete it afterwards."
echo "  fingerprint.txt  this can be public: $sum"
