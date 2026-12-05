# Verification and submit-ready review

## Result

The 3.20.4 normal player keeps the original hash-bucket API first, including exact CID filtering. A successful response for the target video is authoritative even when the current part has no segment. On source failure, 404, or a bucket without the target, the verified normal player can fetch historical BSB Browser pages only after Bilibili metadata confirms the exact BV, exactly one page, and the active CID. Historical records have no original CID in the source; their explicit provenance limits automatic and manual categories to a labeled manual action. Ignore and marker-only settings remain in force.

The page request sends the current BV to BSB Browser, and settings disclose that behavior. Page identity, schema, totals, pagination, UUIDs, visibility, votes, actions, ranges, and categories are checked; invalid or incomplete data fail closed. Requests run off the player thread and stop progressing after disablement or a player identity change. Response sizes, page count, API cache and timeline state are bounded. No community snapshot is bundled. The site identifies its source data as CC BY-NC-SA 4.0.

## Automated checks

- Final command: `./hako env JAVA_TOOL_OPTIONS=-Duser.home=/app/.devhome gradle --offline --no-daemon testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest` — passed. JVM: **62 tests**, zero failures/errors. Lint: **0 errors, 14 warnings**, matching the prior documented warning count.
- On the Android 11 board, the final APK and final Android test APK passed **42/42** cases using `adb shell am instrument -w im.majo.mikufans.test/im.majo.mikufans.feats.hook.ShareLinkPurifierTestRunner`. The eight new history cases cover metadata/part eligibility, source order and authoritative API empties, category/action/hidden/vote/time validation, 64- and 65-character UUIDs with site button text, complete and malformed pagination, oversized pages, case-sensitive page identity, and cancellation before page retrieval. JVM cases cover manual-only source policy, concurrent API-not-found preservation and the inactive-state limit.
- A temporary on-device live probe initially exposed that actual snapshot UUIDs have 65 hex characters, rather than the synthetic 64 used in the first iteration. The parser and synthetic regression cases were corrected, and the probe then passed against the actual page. The temporary probe was removed before the final build and final 42-case run.
- `python3 .trellis/scripts/task.py validate .trellis/tasks/archive/2026-12/12-05-integrate-skip-history-data` passed for both context manifests after archive; validation also passed before the move. `git diff --check` passed. No diagnostic probe, test fixture dataset, or temporary player logging remains in production sources.

## Android 11 device checks

Device: rooted `rk3568_firefly_aioj`, Bilibili International 3.20.4 / 8230800, active module framework. On the final production APK, public single-P video `BV14741127BN` loaded real snapshot data and colored timeline markers. Replaying its start displayed “历史片段 · 片头 / 原分 P 身份未核验”; tapping the action moved playback from approximately 1 second to approximately 31 seconds, after the 0–30.015 second historical interval.

On preceding validation builds, the real sponsor interval, whose category defaults to automatic, showed the same manual-only historical warning and remained in that interval without automatic seeking. A six-part video `BV1wok4zME9h` has a historical skip entry at 01:56.760–02:23.590; its first part played at 02:01 without a historical marker or prompt. With the feature off, the single-P video replayed from the beginning without markers or a prompt. A stale historical prompt was left visible while playback moved from the 0–30 second interval to 44 seconds; clicking it left playback advancing to 47 seconds instead of seeking back. The final changes after these checks tightened case/field validation and bounded in-memory state; the targeted automated regressions and real single-P smoke test were rerun afterward.

After testing, the host was stopped, the Android test package and temporary on-device screenshots were removed, and the assistant switch was restored to off; the independently controlled auto-like switch remained off. The installed final APK and `app/build/outputs/apk/debug/app-debug.apk` both have SHA-256 `6840ae6efeca11be064a0ffc9a24f8f61184aad7ff2ab1b2a8486747fa82f439`.

## Review and limits

Review classification: **human-optional**. The requested player, real historical records, manual action, disabled behavior, multipart exclusion and stale-position protection have device evidence; identity, request and pagination failure paths have controlled regression coverage. The public page is HTML, not a stable API, and can change or become unavailable. Its historical snapshot may be stale, and current single-P metadata cannot prove the original segment CID; the user explicitly accepted those limits and manual-only behavior. Other Android versions, player surfaces, large-font/landscape accessibility, real automatic likes and rapid switch timing on other devices were not verified. Original API recovery and live exact-CID automatic skips remain dependent on that API becoming available.

On 2026-12-05 the user approved the work commit, task archive and session record in `commit-plan.md`; work commit is `6ead5a187c53e8cf16dd0dfdfbca9460cd72ee5d`.
