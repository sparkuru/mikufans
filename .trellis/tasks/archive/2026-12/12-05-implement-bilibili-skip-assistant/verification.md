# Verification and review

## Scope and result

The user approved the normal player in Bilibili International 3.20.4, existing category settings, `skip` segments, and controlled data while the original service is unavailable. The client retains the upstream hash-bucket request and filters by both video and CID. It now binds the verified host player, reads progress, seeks, and renders the existing manual prompt and timeline markers. Enabling the feature no longer changes the independent auto-like setting.

## Automated checks

- `./hako env JAVA_TOOL_OPTIONS=-Duser.home=/app/.devhome gradle --offline --no-daemon testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest` passed on the final production sources. JVM tests: 58 passed, including four player-adapter cases for identity, part changes, failures, seek bounds, and replay. Lint: 0 errors and 14 warnings; one new `DiscouragedApi` warning is the host resource-name lookup needed to anchor the manual prompt.
- On the Android 11 board, `adb shell am instrument -w im.majo.mikufans.test/im.majo.mikufans.feats.hook.ShareLinkPurifierTestRunner` passed 34/34 cases, including five new controlled API cases for hash lookup and cache, category/CID filtering, malformed segments, fallback and request failure. This was run against the same final production APK hash listed below.
- `git diff --check` passed. The final APK and source were checked for temporary fixture identifiers and diagnostic tags; none remained.

## Device checks

- Device: rooted Android 11 `rk3568_firefly_aioj`; installed host `com.bilibili.app.in` 3.20.4 / version code 8230800. The module was active in the available framework.
- A temporary test build supplied two segments for a public video: automatic `sponsor` [0, 120] seconds and manual `selfpromo` [120, 180]. The device log showed the resolved 3.20.4 player and progress callback, replay rearming, automatic seek to 120500 ms, and a tap on the manual prompt causing seek to 180500 ms. A screenshot showed both colored timeline marks. The test build extended prompt lifetime to 30 seconds for ADB interaction and added diagnostic logs; production retains its seven-second prompt and no fixture.
- With the switch disabled and the host restarted, the same controlled build logged disabled startup and played from the beginning without marks or automatic seek. The separately controlled auto-like switch stayed off; no like was posted.
- A second temporary build supplied separate automatic segments for the first two parts of public video `BV1MW411H79p`. The device identified P1 CID `30988039` and sought to 20500 ms; after selecting P2 it identified CID `30988040` and sought to 40500 ms. This checks the actual in-player part transition, not merely parser filtering.
- After testing, the temporary test APK was replaced with the final debug APK, both feature and auto-like switches were restored to off, the test package was removed, and the host was stopped. Device and local final APK SHA-256: `8b3ba6761a60659b5c08568eae8335171605048476c20143a05c56b4204aed48`.

## Limits and submit-ready review

The original community service announced its shutdown and a known bucket returned HTTP 404 during research; the user's ZaeXT fork points to that same service. Real community responses and live automatic skips are therefore not verified. If the original endpoint remains down, this build cannot fetch real segments from it; a different compatible service would require an integration change. Other host versions, story/inline players, non-`skip` actions, accessibility-reader behavior, landscape/large-font layouts, and an actual automatic like were outside this device check. The inherited auto-like candidate selection and very rapid navigation were not proven on device.

Review classification: `human-optional`. The user explicitly accepted fixture-based validation for the stopped service, the approved normal-player path and part transition were exercised, and the remaining scenarios are outside the approved test scope or optional follow-up. A real-service smoke test is useful if a compatible endpoint becomes available. On 2026-12-05 the user separately authorized the work commit, task archive, and session record in `commit-plan.md`; the work commit is `59e7598e8dfaee017d9284fd96210aeda6366821`.

## Follow-up: surviving historical records

After the user pointed out the project website, a further check on 2026-12-05 found that [BSB Browser](https://browser.bsbsb.top/video/BV14741127BN/) still presents historical community records by BV: the upstream example video has nine entries, and the site shows its snapshot was updated at 2026-12-04 22:46:40 Beijing time. The website and its aggregate statistics are therefore available; the earlier blanket statement that real community data was unavailable was too broad. The original `https://www.bsbsb.top/api/skipSegments/5759` request still returned nginx HTTP 404 during this follow-up.

The browser page does not expose a segment CID, and the [browser model](https://github.com/hanydd/BSBbrowser/blob/master/browser/models.py) has its CID field commented out. The existing module requests the original skip API and does not parse BSB Browser pages. The historical page is evidence that real data exists, not a verified per-CID source for this implementation; single-part status alone does not establish which CID an old record originally belonged to. No live data was fed into the app and no follow-up code was changed during this check.
