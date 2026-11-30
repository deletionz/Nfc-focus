# DEV-ONLY Schlüssel

`DEV-ONLY.privkey` ist **absichtlich öffentlich** und nur für Debug-Builds/Tests.
Tags, die damit signiert sind, funktionieren **nicht** mit Release-Builds.

Echten Schlüssel erzeugen (lokal, NIE committen):

    ./gradlew :tagtool:installDist
    tagtool/build/install/tagtool/bin/tagtool keygen ~/nfcfocus/release.privkey
    tagtool/build/install/tagtool/bin/tagtool pubkey ~/nfcfocus/release.privkey

Den Public Key in `~/.gradle/gradle.properties` eintragen:

    nfcfocus.tagPublicKey=<hex>
