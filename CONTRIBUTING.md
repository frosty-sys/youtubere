# Contributing to YouTube!

Thank you for your interest in contributing to **YouTube!** (`com.frostysys.youtube.re`).

## Ways to Contribute

- **Report Bugs**: Open an issue using the **Bug Report** template with your app version, Android version, device model, and steps to reproduce.
- **Suggest Features**: Open an issue using the **Feature Request** template describing the use case clearly.
- **Submit Pull Requests**: Fix bugs, improve playback/overlay stability, refine Material 3 UI, or add unit tests.

## Development Setup

1. Install **JDK 17** and **Android SDK (API 36)**.
2. Fork and clone the repository:
   ```bash
   git clone https://github.com/<your-username>/<repo-name>.git
   cd <repo-name>
   ```
3. Build a debug APK:
   ```bash
   ./gradlew :app:assembleDebug
   ```
4. Run local JVM unit tests:
   ```bash
   ./gradlew :app:testDebugUnitTest --tests "com.frostysys.youtube.re.ExampleUnitTest"
   ```

## Code Guidelines

- Written in **Kotlin** with **Jetpack Compose** and **Material Design 3**.
- Keep UI concise and free of unnecessary subtext.
- Keep `app/build.gradle.kts` `signingConfigs` intact.
- Add or update unit tests in `app/src/test/java/com/frostysys/youtube/re/` when changing core playback, settings, or downloader behavior.

## Pull Request Checklist

1. Branch from `main` using a descriptive branch name (e.g., `fix/overlay-sync` or `feat/download-source`).
2. Keep commits focused and well-described.
3. Verify `./gradlew :app:assembleDebug` and unit tests pass locally.
4. Fill out the Pull Request template clearly and attach screenshots or screen recordings for UI changes.

## License

By contributing to this repository, you agree that your contributions will be licensed under the **GNU General Public License v3.0 (GPLv3)** (`LICENSE`).

