# Szervezeti Ügykezelő / Organizational Case Manager

Offline-first Android alkalmazás civil közösségek, egyesületek és önkéntes csapatok ügy-, feladat- és dokumentumkezeléséhez.

An offline-first Android case, task and records management application for small civic groups, associations and volunteer teams.

**Latest available source snapshot / Legfrissebb elérhető forrásverzió: 2.1.0 (versionCode 6).**

> Repository status: project documentation is published; the full sanitized Android Studio source snapshot is prepared separately and has not yet been imported.

## Funkciók / Features

- Ügyek, bejelentések, események, állapotok, prioritások, határidők és feladatfelelősök / Cases, reports, events, statuses, priorities, deadlines and assignees.
- Testreszabható kategóriák, szerepkörök és helyi emlékeztetők / Custom categories, roles and local reminders.
- Fényképek, csatolmányok, helyadatok, PDF-jelentések és CSV-export / Photos, attachments, location capture, PDF reports and CSV exports.
- Titkosított helyi tárolás és jelszóvédett mentés / Encrypted local storage and password-protected backup.
- Jóváhagyáshoz kötött, QR-kódos helyi Wi-Fi szinkronizálás / Approved, QR-paired local Wi-Fi synchronization.
- Normál használathoz nem szükséges felhőszolgáltatás vagy fiók / No cloud service or account required for normal use.

## Technology

Kotlin, Jetpack Compose, SQLite, Android Keystore, AES-GCM, Gradle 8.9, Android Gradle Plugin 8.7.3. Minimum Android 8 (API 26), compile and target SDK 35. JDK 17.

## Build and verification

After the complete source has been imported, open the project in Android Studio and run:

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
./gradlew connectedDebugAndroidTest
```

The publication candidate excludes original signing keys, credentials, production records, backups and signed APKs. The sanitized source has not yet been rebuilt or independently security-audited.

## License

A public source distribution is being prepared. No open-source license has yet been selected; no license grant is implied.

## Security

Never submit personal data, signing material or production records to public issues. See SECURITY.md.
