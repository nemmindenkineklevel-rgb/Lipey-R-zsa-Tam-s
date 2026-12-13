# Organizational Case Manager

An offline-first Android case, task and records management application for small civic groups, associations and volunteer teams.

**Source snapshot:** 2.1.0 (October 23, 2026). This is a publication candidate extracted from the original Android Studio project. The original signing key and signing credentials have been removed. Source code is included; no production records, backups or signed APKs are included. Licensing is pending the owner's decision.

[Hungarian documentation](README.hu.md)

## Features

- Cases, reports and events with statuses, priorities, deadlines, assigned members and activity history.
- Customizable categories, roles, organization name and local reminders.
- Photos, attachments, one-time location capture, multi-page PDF reports and CSV exports.
- Separate internal and public-facing descriptions and selective export.
- Encrypted local storage and password-protected backup/restore.
- Manually approved, QR-paired local Wi-Fi synchronization with conflict handling and deletion markers.
- No account or cloud server required for normal application use.

## Technology

Kotlin, Jetpack Compose, Android SQLite, Android Keystore, AES-GCM, Gradle 8.9, Android Gradle Plugin 8.7.3. Minimum Android 8 (API 26); compile and target SDK 35. JDK 17 and Android SDK 35 are required for development.

## Build and test

Open this directory in Android Studio and synchronize Gradle. First dependency download requires Internet access.

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
./gradlew connectedDebugAndroidTest
```

The debug APK is written to `app/build/outputs/apk/debug/`. `assembleRelease` builds an unsigned release; signing must be handled privately. A debug APK or an APK signed with a different key cannot update an existing release signed with the original key.

## Architecture

- `domain/`: domain models, validation and public export projection.
- `data/`: local persistence, photos, documents and location capture.
- `security/`: device encryption and portable encrypted backups.
- `sync/`: local pairing, authenticated exchange and conflict resolution.
- `export/`: native PDF reporting.
- `notifications/`: local reminders.
- `ui/`: Compose screens and view models.
- `app/src/test/`, `app/src/androidTest/`: original unit and instrumented tests.

See the original [local synchronization technical description](docs/Helyi_szinkron_technikai_leiras.md) and [October 2026 release test report](docs/Tesztelesi_eredmenyek_2.1.0.txt). The historical report records 76 passing JVM/Robolectric/Compose tests and 3 passing selected Android emulator tests; it does not establish that this sanitized snapshot has been rebuilt or independently security-audited. Two physical devices over Wi-Fi/hotspot still require testing.

## Privacy and limitations

The application stores sensitive organizational information. Paired peers receive the shared dataset; local member selection is not a permission boundary. Review exports and images before disclosure. Do not upload real reports, attachments, backups, device databases or signing material to this repository. See [SECURITY.md](SECURITY.md).

## License and contributions

No open-source license is granted by this draft. The owner must confirm copyright and dependency licensing and select a license before public release. Do not claim adoption, contributor counts or security certification without supporting evidence.
