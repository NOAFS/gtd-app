# What the app is made with

The app is free software under the GPL 3.0 or later. Everything it carries has a licence that is compatible with it:

| What | Licence |
| --- | --- |
| Kotlin, kotlinx, Compose Multiplatform, AndroidX, OkHttp, Okio, Guava's ListenableFuture, JSpecify, hkdf, kage, Conscrypt and the BoringSSL inside it | Apache 2.0 |
| SQLite, inside `androidx.sqlite:sqlite-bundled` | Public domain |
| Protocol Buffers, inside `androidx.glance:glance-appwidget` | BSD, 3 clauses |
| Bouncy Castle | Bouncy Castle Licence, the same as MIT |
| kotlin-result | ISC |
| The list of domain suffixes of publicsuffix.org, inside OkHttp | MPL 2.0 |
| The lists of words for passwords, the BIP 39 ones as published in [python-mnemonic](https://github.com/trezor/python-mnemonic); in Spanish without accents and with 40 words changed | MIT |

The program for the computer also carries OpenJDK (GPL 2 with the Classpath Exception), Skiko and JNA
(Apache 2.0), and Skia (BSD, 3 clauses).

All come from Maven Central and Google Maven. There are no Google services, advertising or tracking.

To list them again: `./gradlew :app:dependencies --configuration releaseRuntimeClasspath`.

python-mnemonic asks to keep its notice: The MIT License (MIT), Copyright (c) 2013-2016 Pavol Rusnak.

The texts are in `app/src/main/assets/licenses`, and the app shows them in Settings, «About».
