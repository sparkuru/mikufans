# Trellis Mainline

## Initiative

- Title: Maintain the Mikufans Android module for Bilibili International 3.20.4.
- Parent task: none.
- Objective: Continue maintaining the fork's support for the `com.bilibili.app.in` 3.20.4 host and adapt features as needed. The repository's `readme.md` describes this existing direction; the user requested Trellis framework completion on 2026-11-27.
- Bootstrap task: `.trellis/tasks/archive/2026-11/00-bootstrap-guidelines/` prepared shared development rules without implementing product features. The task was archived in commit `b3931f1f05280d20a3b5ca78ff759b0a46a45aba`, whose staged index and committed snapshot passed independent checks.

## Requirements and sources

- `readme.md` identifies BBZQ v1.0.3 as the upstream base, the host package/version, and the Android Docker build route. Existing source and Xposed metadata are evidence of implementation, not proof that every inherited feature works on a device.
- `AGENTS.md` identifies available Android device categories and the archived multi-APK location. Confirm actual availability and host version at task time.
- On 2026-11-27 the user requested that the unchecked sharing, update-detection, emoji, external-link, and telemetry items in `readme.md` be converted into `impl-bbzq-new-features`; all five children and their integration parent are archived. The user accepted the recorded verification limits.
- On 2026-11-27 the user initially set Android 8.1 / API 27 and then corrected the minimum to Android 8.0 / API 26, with libxposed API 102 or later; the lint task owns the corresponding build and policy changes. Preserve persisted preferences, host/module interoperability, and applicable third-party notices. No product-wide PRD beyond the planning task records or approved implementation order has been established.

## Continuation

- mode: guided
- serial authorization: none
- current task: none
- next pulse: on a project-relevant request

## Work and evidence

| Work | State | Readiness and evidence |
| --- | --- | --- |
| Configuration import and export | complete | `.trellis/tasks/archive/2026-12/12-09-import-export-settings/verification.md` records implementation commit `8c68e7b`, 96 JVM tests, 65 Android regression cases, Lint, Android 11 host on/off and interrupted-restore checks, and the user's acceptance of the documented recovery limits. |
| Bootstrap shared development policy | complete | The task record and evidence are in `.trellis/tasks/archive/2026-11/00-bootstrap-guidelines/`; archive commit `b3931f1f05280d20a3b5ca78ff759b0a46a45aba` contains exactly one Codex trailer. |
| Original five BBZQ feature items | complete | `.trellis/tasks/archive/2026-12/11-27-impl-bbzq-new-features/verification.md` records integration review commit `d2dff32`, 54 JVM tests, 29 Android regression cases, Lint, debug builds, and Android 11 combination checks. The user accepted the documented limits, including no current-run exact comparison of the dynamic goods URL and reliance on the child records for update and telemetry hook hits. |
| Follower-list information repair | complete | `.trellis/tasks/archive/2026-12/12-05-fix-follower-list-info/verification.md` records work commit `91afc48`, Android 16 / Android 15 process and layout checks, 67 JVM tests, 54 Android cases and bounded builds. The user confirmed the Android 16 result and accepted the stated launch-race limit; other untested conditions are recorded. |
| Video skip assistant | complete | `.trellis/tasks/archive/2026-12/12-05-implement-bilibili-skip-assistant/verification.md` records work commit `59e7598`, 58 JVM tests, 34 Android regression cases, and Android 11 fixture checks for automatic/manual skips, markers, disabled behavior, and a part transition. The original skip API returned 404; a follow-up found historical video-level records in BSB Browser, which this implementation does not consume. |
| Historical skip data integration | complete | `.trellis/tasks/archive/2026-12/12-05-integrate-skip-history-data/verification.md` records work commit `6ead5a1`, 62 JVM tests, 42 Android regression cases, Lint, and Android 11 checks with real historical records. The user approved single-part, manual-only use despite the unverified original CID and potentially stale snapshot. |
| Reduce telemetry | complete | `.trellis/tasks/archive/2026-12/11-27-remove-telemetry/verification.md` records work commit `4687ab4`, narrowly scoped default-off Firebase event, APM, and Bugly hooks for International 3.20.4, 54 JVM tests, 29 Android cases, Lint, builds, and Android 11 on/off checks. The user accepted the recorded limits, including other telemetry paths, discarded APM samples, stale APM configuration, and unverified server-side account/progress behavior. |
| Account emoticon panel | complete | `.trellis/tasks/archive/2026-12/11-27-support-purchased-emoji/` records work commit `0999eae`, 48 JVM tests, 29 Android regression cases, Android 11 on/off checks and Android 16 supplementary checks. The user reports successfully sending an already-owned emoticon and accepts the documented remaining limits, including the untested unowned-entitlement case. |
| Dynamic external-link copy | complete | `.trellis/tasks/archive/2026-12/11-27-copy-dynamic-external-links/` records work commit `a8075c1`, 41 JVM tests, 25 Android regression cases, and Android 11 checks of actual third-party copies and Bilibili navigation. The user accepted the recorded coverage limits, including dynamic-list and forwarding entry points, unverified URI formats, and other Android versions. |
| Short-link share purification | complete | `.trellis/tasks/archive/2026-11/11-27-fix-share-short-links/` records work commit `7a7a4dd`, the short-link and free-copy compatibility fixes, 28 JVM tests, 20 Android regression cases, and Android 11 checks of both short-link domains. The user accepted the recorded coverage limits, including other hosts and Android versions, host-generated time links, and slow networks. |
| Android Lint backlog | complete | `.trellis/tasks/archive/2026-11/11-27-fix-android-lint/` records the baseline of 79 errors and 48 warnings, the Android 8.0 / API 26 and libxposed API 102+ minimums, work commit `91247d8`, a passing debug build and 18 tests, Lint with 0 errors and 12 documented warnings, and Android 11 regression evidence for the final APK. The user accepted the documented coverage limits; API 26–29, an Android 8.0 framework providing libxposed API 102, and authorized host Provider access remain unverified. |
| BBZQ to mikufans rebrand | complete | `.trellis/tasks/archive/2026-11/11-27-rebrand-bbzq-to-mikufans/` records the approved logo, work commit `385cb54`, and verification. Debug and release-name builds pass; the release check uses debug signing. Android 11, 15, and 16 checks cover same-signature updates and visible branding; Android 11 also verifies the host settings entry. The user authorized proceeding after review of the small icon and recorded limitations, including untested share targets and API 26–29. |
| Play recovery update redirect | complete | `.trellis/tasks/archive/2026-12/12-07-fix-play-recovery-update/verification.md` records work commit `b5ec558`, 64 JVM tests, 42 Android regression cases, Lint, and a successful Android 15 startup interception. Android 11 provided the enabled/disabled recovery-path comparison; the user accepted the documented phone setting-service and device-coverage limits. |

The bootstrap debug build, current-session policy loading, archive commit, and isolated delivery snapshot passed; CI behavior was not verified. The update task has a debug build, focused tests, and a controlled forced-update device comparison; its archived research record retains the Lint baseline, preference synchronization edge cases, and unverified host paths.

On task start or approved scope change, map the task to this record. After verification and archive, add only actual results, limitations, task location, and commit evidence. A project-relevant no-task pulse reads mainline, task records, Git state, and validation evidence; report the current objective, blockers, supported candidates, and next permitted action without creating work in guided mode. In paused mode make no changes. Advance serial work only through the normal Trellis lifecycle when the user has explicitly authorized its bounded ordered list and stop conditions; stop on ambiguity, risk, dirty state, or unmet dependencies.
