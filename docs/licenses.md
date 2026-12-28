# What the app is made with

The app is free software under the GPL 3.0 or later. Everything it carries has a licence that is compatible with it:

| What | Licence |
| --- | --- |
| Kotlin, kotlinx, Compose Multiplatform, AndroidX, OkHttp, Okio, Guava's ListenableFuture, JSpecify, kage, Conscrypt and the BoringSSL inside it | Apache 2.0 |
| SQLite, inside `androidx.sqlite:sqlite-bundled` | Public domain |
| Protocol Buffers, inside `androidx.glance:glance-appwidget` | BSD, 3 clauses |
| Bouncy Castle | Bouncy Castle Licence, the same as MIT |
| kotlin-result | ISC |
| The list of domain suffixes of publicsuffix.org, inside OkHttp | MPL 2.0 |
| The lists of words for passwords, the BIP 39 ones as published in [python-mnemonic](https://github.com/trezor/python-mnemonic); in Spanish without accents and with 40 words changed | MIT |

The program for the computer also carries OpenJDK (GPL 2 with the Classpath Exception), Skiko and, as the assistant, JNA and sqlite-jdbc
(Apache 2.0, with parts under BSD, 2 clauses), SQLite3 Multiple Ciphers (MIT), and Skia (BSD, 3 clauses).

All come from Maven Central and Google Maven. There are no Google services, advertising or tracking.

HKDF, which kage takes from a library of its own, is done here by Bouncy Castle: see
[`HKDF.kt`](../sync/src/jvmMain/kotlin/at/favre/lib/hkdf/HKDF.kt).

## Checking that nobody has changed them

`gradle/verification-metadata.xml` keeps the SHA-256 of every file that the build downloads, the tools
included. If one is not the same, or a new one appears, the build stops. It does not say that a version
is good, only that it is the one we chose. After changing a version on purpose, write the new sums and
look at what has changed in that file before keeping it:

```sh
GRADLE_USER_HOME=$(mktemp -d) ./gradlew --write-verification-metadata sha256 jvmTest :desktop:test :assistant:test :app:testDebugUnitTest \
  :app:assembleRelease :app:assembleDebug :app:assembleDebugAndroidTest :sync-android:assembleDebugAndroidTest \
  :desktop:jarsLinux :desktop:jarsWindows :assistant:installDist
```

The empty folder makes it download everything again: what is already there is not written down, and the
build then stops on a machine that starts from nothing.

It has been written on Linux. On another system, `aapt2` has another file, and it has to be added.
The actions of GitHub are fixed by their commit, for the same reason.

To list them again: `./gradlew :app:dependencies --configuration releaseRuntimeClasspath`.

python-mnemonic asks to keep its notice: The MIT License (MIT), Copyright (c) 2013-2016 Pavol Rusnak.

The texts are in `app/src/main/assets/licenses`, and the app shows them in Settings, «About».
