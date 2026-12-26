# NOA Pocket

Android 14+ GBA frontend with Kotlin, Compose and mGBA 0.10.5. Development build. Keep original ROMs and backups outside the app. No ROM or BIOS is bundled. Use only lawfully obtained files. See [日本語](README.ja.md) and [implementation status](docs/STATUS.md).

Install JDK 21, Android platform 36, Build Tools 35.0.0, NDK 27.3.13750724 and CMake 3.22.1. Set JAVA_HOME and ANDROID_HOME. On Linux, install Ninja and a C compiler for host tests.

```sh
scripts/core.sh
scripts/host.sh
./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug
scripts/dist.sh
```

The host test generates an original GBA program on demand. Android instrumentation uses a fresh API 34 x86_64 emulator and scripts/screens.sh. Never run the fixture on a personal device. The debug builds are not release-signed. See LICENSE and THIRD_PARTY_NOTICES for licensing and rebuilding.
