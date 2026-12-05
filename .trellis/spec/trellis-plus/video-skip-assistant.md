# International 3.20.4 Video Skip Assistant

### Scenario: International 3.20.4 video skip assistant

#### 1. Scope / trigger

Apply this contract when changing the skip assistant, its category settings, segment client, timeline markers, or the 3.20.4 player adapter. The observed runtime is `com.bilibili.app.in` 3.20.4 / 8230800 in its main process. The controlled device evidence in the task verification record does not establish live community service availability or support for other versions and player surfaces.

#### 2. Signatures

- `PlayerSeekWidget3.q3(int positionMs, int durationMs, float)` supplies the observed progress update. Its `h` container implements `e`; `e.q(): f0` supplies the player, and `e.f(): c0`, inherited `P(): Video$f`, `D(): Video$b`, `c(): long` and `d(): long` supply aid and cid. `f0.getCurrentPosition(): int` and `f0.seekTo(int)` use milliseconds.
- `SkipVideoAdInternational3204.resolve(loader)` verifies the exact observed classes and signatures; `snapshot(widget)` returns a controller with a BV/cid identity or `null`, and `seek(controller, positionMs)` reports whether the reflected call completed.
- `BilibiliSponsorBlock.getSegments()` requests `/api/skipSegments/<four SHA-256 hex characters>` for the BV and parses bucket entries containing `videoID` and `segments`. Segment times are seconds; `cid`, `category`, `actionType`, and `UUID` participate in filtering and playback behavior.

#### 3. Contracts

Keep the assistant disabled by default and retain existing preference keys and category modes. Turning on the assistant must not turn on the independent auto-like preference. Enabling requires restarting the host; requests and failures must not block or alter ordinary playback. Parse only finite, nonnegative, positive-width `skip` segments, match both BV and the current nonblank cid, and apply the selected category mode. Do not substitute data for a different video or part when an identity or current player is unavailable. `poi`, `mute`, `full`, and unverified player paths are outside the observed contract.

Associate asynchronous segment results, duration, player, and marker views with the same BV/cid; refresh cached data after five minutes and preserve both duration and segments when updates race. A failed seek is not a successful skip. Replaying from the end to the beginning must rearm an already skipped zero-start segment. The delayed manual action rechecks the current identity, controller, enabled setting, and playback position before seeking. Auto-like remains a separately enabled legacy behavior; exact targeting and rapid-switch behavior were not verified by publishing likes.

#### 4. Validation and error matrix

| Condition | Required behavior |
| --- | --- |
| Disabled setting or unavailable host signature, identity, or controller | Do not seek; keep the host's playback path in control. |
| Other BV/cid, missing cid, malformed JSON, non-`skip` action, or invalid interval | Do not use the segment for a skip. |
| Segment lies beyond the current duration | Do not seek beyond the duration; reject an endpoint more than one second beyond it. |
| Manual prompt remains after a video/part switch or playback leaves its segment | Do not apply its stale seek to the current player. |
| User replays from near the end to the beginning | Allow the initial segment to trigger again. |
| Community API cannot be reached or has shut down | Continue playback; do not claim live data is available. |

#### 5. Good / base / bad cases

Good: on the observed host, a configured sponsor interval for the current part jumps to its end and an independently configured manual interval presents a labeled player-local action. Base: no matching segment or a disabled switch leaves playback and progress unmodified. Bad: treating a blank cid as a wildcard, seeking a stale controller after a part switch, or enabling auto-like as a side effect of the assistant switch.

#### 6. Tests required

Run `testDebugUnitTest`, `assembleDebug`, `assembleDebugAndroidTest`, `lintDebug`, and the Android regression runner. Cover the reflected inheritance and failure paths, BV/cid separation, hash-bucket parsing, malformed intervals, source fallback, and replay rearming. On a target device compare enabled and disabled behavior with explicitly isolated fixture segments, verify actual automatic/manual seek and marker placement, then remove fixtures and rerun the final build. A fixture-enabled APK is not a production APK and is not proof that the public service works.

#### 7. Wrong vs correct

```kotlin
// A missing part id must not match every part of the video.
val unsafe = segments.filter { it.cid.isBlank() || it.cid == currentCid }

// Keep only segments explicitly associated with this part.
val matching = segments.filter { it.cid == currentCid && currentCid.isNotBlank() }
```
