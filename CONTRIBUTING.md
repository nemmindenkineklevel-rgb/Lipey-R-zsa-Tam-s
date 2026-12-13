# Contributing / Közreműködés

Thank you for helping improve this offline Android application. Please open a focused issue or pull request with a clear reproduction, expected behavior, test results and a description of the affected Android versions.

- Use JDK 17, Android SDK 35 and the provided Gradle wrapper.
- Run `./gradlew assembleDebug testDebugUnitTest lintDebug` before submitting changes; run relevant Android instrumented tests when a device/emulator is available.
- Use synthetic records, never real case data, names, locations, exports, backups or personal photographs in public issues or tests.
- Review local sync, encryption, data export and migration changes particularly carefully. Do not present local profile filters as access-control roles.
- Contributions to project-owned code are submitted under the MIT license; only submit material you have the right to contribute. Respect third-party licenses and do not include signing keys or proprietary material.
- Report sensitive security issues privately as described in SECURITY.md.
