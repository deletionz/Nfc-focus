# DEV-ONLY Schlüssel

`DEV-ONLY.privkey` ist **absichtlich öffentlich** und nur für Debug-Builds/Tests.
Tags, die damit signiert sind, funktionieren **nicht** mit Release-Builds.

Echten Schlüssel erzeugen (lokal, NIE committen):

    ./gradlew :tagtool:installDist
    tagtool/build/install/tagtool/bin/tagtool keygen ~/nfcfocus/release.privkey
    tagtool/build/install/tagtool/bin/tagtool pubkey ~/nfcfocus/release.privkey

Den Public Key in `~/.gradle/gradle.properties` eintragen:

    nfcfocus.tagPublicKey=<hex>

# Release-Build für Google Play

Einmalig einen Upload-Schlüssel erzeugen (lokal sichern, NIE committen):

    keytool -genkeypair -v -keystore ~/nfcfocus/upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000

In `~/.gradle/gradle.properties`:

    nfcfocus.tagPublicKey=<Public Key aus tagtool pubkey>
    nfcfocus.uploadStoreFile=/home/<du>/nfcfocus/upload.jks
    nfcfocus.uploadStorePassword=...
    nfcfocus.uploadKeyPassword=...

Bauen (App Bundle für Play):

    ./gradlew :app:bundleCustomerRelease
    # -> app/build/outputs/bundle/customerRelease/app-customer-release.aab

Google Play signiert die App selbst neu (Play App Signing); der Upload-Schlüssel dient nur dem Hochladen
und kann bei Verlust über die Play Console zurückgesetzt werden.
