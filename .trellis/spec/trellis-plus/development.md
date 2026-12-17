# Android Development and Validation

## Toolchain and first setup

The Android module is `app/`. `app/build.gradle.kts` currently sets compile/target SDK 37, build-tools 37.0.0, minSdk 27 (Android 8.1), arm64-v8a, and Java/Kotlin target 21. The module requires libxposed API 102 or later. The Gradle wrapper is 9.4.1. The root `hako` runs a pinned Gradle/JDK 21 container as the host UID/GID; Docker and a reachable daemon are host prerequisites. The project root is mounted at `/app` and SDK/Gradle caches live in ignored `.devhome/`.

From the repository root, `./hako bash scripts/setup-android-sdk.sh` installs the specified Android SDK components and accepts their required licenses. It may download the verified command-line-tools archive and other SDK components. Then run `./hako gradle --no-daemon assembleDebug`; the APK is in `app/build/outputs/apk/debug/`. If all dependencies and SDK components are cached, `./hako gradle --offline --no-daemon assembleDebug` also works. Missing cache, Docker permission, network, or SDK license is a concrete blocker, not a passed build. Do not run the setup script merely to inspect the project.

There is no previewable web service, listener, or `preview.sh`: this project produces a native APK. Do not invent a server or `.env` file for this module. `HAKO_IMAGE`, `HAKO_PLATFORM`, and `HAKO_SCOPE` are optional wrapper inputs; a nonempty `HAKO_SERVICE` is rejected. Container access still depends on the active sandbox and Docker permissions.

## Configuration and signing

`app/build.gradle.kts` resolves each release signing value in this order inside the Gradle process: corresponding `RELEASE_*` environment variable, Gradle property, then `keystore.properties`. The property names are `releaseStoreFile`, `releaseStorePassword`, `releaseKeyAlias`, and `releaseKeyPassword`; the corresponding environment names are `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, and `RELEASE_KEY_PASSWORD`. The local properties file and `/signing` are ignored. The `hako` script does not automatically forward those host environment variables into the container. Never print or commit signing values, and do not claim a signed release is validated without its actual signing configuration. No release keys are needed for the debug build.

For repeatable local debug installs, use `./hako env JAVA_TOOL_OPTIONS=-Duser.home=/app/.devhome gradle --offline --no-daemon assembleDebug` when dependencies are cached. The JVM then keeps its debug keystore under ignored `.devhome/.android/`; without a persistent JVM home, separate container builds can create different debug signatures and Android will reject an in-place update. Preserve any existing keystore and do not commit it.

For a configuration change, inspect the real consumer and ignore rules, preserve existing local values, and document any new secret-free example and restart or rebuild action. If an existing local configuration needs new keys, append only missing keys, preserve comments, quoting, formatting and empty values, and make a repeat run idempotent. Report renamed or removed keys rather than deleting user values silently. Never treat an empty existing value as permission to overwrite it. Do not add dotenv solely for symmetry with web projects.

## Validation profile

- For task policy or documentation changes, validate relevant Trellis task context with `python3 .trellis/scripts/task.py validate <task>` and run `git diff --check`; verify referenced paths and loader inputs.
- For Android source or build changes, run the debug build above and relevant existing focused checks. JVM tests live under `app/src/test`; run `./hako gradle --offline --no-daemon testDebugUnitTest` when dependencies are cached. Instrumented tests live under `app/src/androidTest`; use the applicable task's recorded runner and device command. Add meaningful focused regression coverage when a task warrants it and record its real command.
- For behavior inside the host, identify the device with `adb devices -l`, use the appropriate serial with `adb -s <serial>`, confirm host package/version and enabled module scope, exercise the changed setting or feature, restart the affected host process when needed, and check the resulting behavior and scoped `mikufans` logs. Preserve user data and avoid logging tokens or preferences. `AGENTS.md` lists authorized device categories; availability must be checked at execution time.
- Native UI changes follow [ui-validation.md](ui-validation.md). A build alone proves neither the host hook nor UI interaction. For unavailable devices, host versions, private services, or credentials, report the exact missing coverage and use the review gate.
- The repository currently tracks no GitHub Actions workflow, so CI is not an established validation path. Release builds also need actual signing evidence.

For any new previewable service, first document its own start/stop, readiness, configuration, listener and published addresses, and test it using a project-owned lifecycle. Do not expose ports, rewrite existing configuration, or assume host accessibility without evidence.

## Releasing

Publish only from an agent session using the `release-this-dist` skill. The former `release.sh` helper was deleted on purpose (commit `fe5daed`); do not restore it, copy it back from history, or add a replacement script. Treat a release as an agent-run sequence: read-only checks, a local build with signing evidence, review of the notes, then separately authorized remote operations.

The version is not stored by hand. `releaseName` in `gradle.properties` is `MAJOR.MINOR.PATCH`; the four-digit code is `MAJOR * 1000 + MINOR * 10 + PATCH`, with MAJOR 0..9, MINOR 0..99 and PATCH 0..9, zero-padded to four digits. `versionCode` is that positive code and `versionName` is `mikufans-v<releaseName>-<code>`; the tag and APK name use the same string (`mikufans-v1.0.0-1000.apk`), and `RELEASE_NAME` stays the pure version. Malformed or out-of-range values fail configuration. Create an annotated tag at that exact commit and push only `refs/tags/<tag>`; never force-push or push branches as part of a release.

Build with `./hako gradle --no-daemon :app:assembleRelease`. `keystore.properties` may name signing files as container paths under `/app/...`, so a host-relative `signing/` path in the file is not a defect; verify the file exists through the `/app` mapping. Run the JVM tests first and record their real count. `dist/<tag>/` is ignored: keep the APK, `SHA256SUMS`, `LICENSE.txt`, notes, and metadata there for review and recovery.

Verify the built APK before offering it: `aapt dump badging` for package, `versionCode`, `versionName`, and the current minimum SDK; `apksigner verify --verbose --print-certs` for a v2 signature, exactly one signer, and a certificate matching `signing/release-cert.sha256`; the presence of `META-INF/xposed/{java_init.list,module.prop,scope.list}`; and `sha256sum -c SHA256SUMS`. Re-check that the asserted minimum SDK still matches `app/build.gradle.kts`; a stale assertion (for example a leftover API 26 check after the API 27 raise) aborts the build and must be corrected, not bypassed.

Release notes follow the published format: Chinese change sections plus a compatibility/installation block and an asset list with the APK digest, signer digest, and source commit. State the current minimum Android version and the known feature limitations; do not carry over claims that a previous release no longer supports. Changing the minimum SDK is user-visible and belongs in the upgrade section.

There is no CI workflow, so no job creates or publishes a release. Push the tag, read it back, and confirm the peeled commit equals the build commit. Create the release as a draft, upload only the reviewed assets, and compare every remote digest with the local hash, including a fresh download when a digest is unavailable. Publishing (`draft=false`, `latest` designation) needs its own explicit approval after that verification; GitHub tags are public as soon as they are pushed, so never push a tag whose release is not yet approved. When `gh` is absent, the REST API with the stored GitHub credential is an acceptable path; never print the token.

## Device validation notes

These are observations from real host testing; re-check them on each device and host version.

- After installing or reinstalling the module APK, the package is in the stopped state. Content providers of a stopped package are not started implicitly, so the host cannot read module settings (`Failed to find provider info for im.majo.mikufans.settings`, `process is bad`) until the module app has been launched once. Launch it once after every reinstall before judging host behavior.
- Instrumented regression can report `INSTRUMENTATION_RESULT: shortMsg=Process crashed.` after every case has printed `PASS` on devices with third-party task cleaners (for example Thanox). A lifecycle case that calls `finishAndRemoveTask()` lets the cleaner force-stop the module process, which the framework reports as an instrumentation crash. Confirm in logcat (`Force stopping <pkg> ... finished inst`) before treating it as a test failure; never delete a user's cleaner configuration to make the exit code clean.
- `ACTION_CREATE_DOCUMENT` duplicate names: on Android 15 DocumentsUI silently renames the new document (`name (1).mp4`) and leaves the existing file untouched. Verify with a pre-seeded file and its hash. A result-code/scheme/flag classifier alone cannot prove the target was newly created; a provider that returns an existing document URI would be written to directly.
- Interactive videos can hide the host's entire top toolbar in the interactive player, so the module entry is unreachable even though other pages work; check whether native toolbar buttons are also absent to distinguish host behavior from an entry injection regression. Restarting the process may not restore it.
- Observe device state with `adb -s <serial> exec-out screencap -p`, `uiautomator dump`, and `dumpsys`. To capture a Toast reliably, read `dumpsys notification --noredact` immediately after the action instead of relying on a screenshot.
- Unlock an authorized test phone with `input keyevent KEYCODE_WAKEUP`, a swipe up, `input text <pin>`, `input keyevent KEYCODE_ENTER`, then confirm the focused window before interacting.
