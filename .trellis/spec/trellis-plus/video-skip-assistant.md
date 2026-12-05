# International 3.20.4 Video Skip Assistant

### Scenario: International 3.20.4 video skip assistant

#### 1. Scope / trigger

Apply this contract when changing the skip assistant, its category settings, segment client, timeline markers, or the 3.20.4 player adapter. The observed runtime is `com.bilibili.app.in` 3.20.4 / 8230800 in its main process. The historical browser is a separately maintained snapshot and can change or stop responding; device evidence does not establish support for other versions or player surfaces.

#### 2. Signatures

- `PlayerSeekWidget3.q3(int positionMs, int durationMs, float)` supplies the observed progress update. Its `h` container implements `e`; `e.q(): f0` supplies the player, and `e.f(): c0`, inherited `P(): Video$f`, `D(): Video$b`, `c(): long` and `d(): long` supply aid and cid. `f0.getCurrentPosition(): int` and `f0.seekTo(int)` use milliseconds.
- `SkipVideoAdInternational3204.resolve(loader)` verifies the exact observed classes and signatures; `snapshot(widget)` returns a controller with a BV/cid identity or `null`, and `seek(controller, positionMs)` reports whether the reflected call completed.
- `BilibiliSponsorBlock.getSegments()` requests `/api/skipSegments/<four SHA-256 hex characters>` for the BV and parses bucket entries containing `videoID` and `segments`. Segment times are seconds; `cid`, `category`, `actionType`, and `UUID` participate in filtering and playback behavior.
- If the primary sources fail, return 404, or contain no matching video, the verified 3.20.4 player may use `HistoricalSponsorSegments` to query Bilibili video metadata and the [BSB Browser snapshot](https://browser.bsbsb.top/). A successful primary video response remains authoritative even if it contains no segment for the active CID.

#### 3. Contracts

Keep the assistant disabled by default and retain existing preference keys and category modes. Turning on the assistant must not turn on the independent auto-like preference. Enabling requires restarting the host; requests and failures must not block or alter ordinary playback. Parse only finite, nonnegative, positive-width `skip` segments. Primary API data must match both BV and the current nonblank CID, and retain its configured category mode. `poi`, `mute`, `full`, and unverified player paths are outside the observed contract.

The browser snapshot does not expose a segment CID. Before requesting its page, verify the exact BV and require Bilibili metadata to report exactly one page whose CID matches the active player. This verifies the current upload only; a historical segment's original identity remains unverified. Store an explicit `HISTORICAL_UNVERIFIED` source and never fill its missing CID with the current value. Map automatic and manual categories to a manual prompt that names the historical source and unverified original part; preserve ignore and marker-only modes. Do not query or draw historical data for other player paths. Disclose that the history page receives the current BV; do not bundle its dataset or persist viewing history. Stop further requests and discard results after feature disablement or an identity switch.

HTML and network input are untrusted and bounded: validate the case-sensitive page BV, expected table headers, total count, all pages and unique identifiers before accepting a complete response. Limit history to eight 25-row pages, with at most 512 KiB per page and 256 KiB for metadata; limit API cache and timeline state to 64 video identities. Reject unknown categories, non-skip actions, hidden or shadow-hidden records, negative votes, malformed times, oversized pages, and unexpected structure. The observed snapshot uses 65-character hexadecimal UUIDs, while a 64-character identifier is also accepted. The site identifies its data as CC BY-NC-SA 4.0; it is fetched at runtime and is not retained in the repository.

Associate asynchronous segment results, duration, player, and marker views with the same BV/cid; refresh cached data after five minutes and preserve both duration and segments when updates race. A failed seek is not a successful skip. Replaying from the end to the beginning must rearm an already skipped zero-start segment. The delayed manual action rechecks the current identity, controller, enabled setting, and playback position before seeking. Auto-like remains a separately enabled legacy behavior; exact targeting and rapid-switch behavior were not verified by publishing likes.

#### 4. Validation and error matrix

| Condition | Required behavior |
| --- | --- |
| Disabled setting or unavailable host signature, identity, or controller | Do not seek; keep the host's playback path in control. |
| Other BV/cid, missing cid, malformed JSON, non-`skip` action, or invalid interval | Do not use the segment for a skip. |
| Multipart video, mismatched current CID, unavailable metadata, malformed or incomplete history page | Do not use historical records; do not request the history page if eligibility cannot be established. |
| Historical record in an automatic category | Show a manual action only, with its source and original-part uncertainty. |
| Segment lies beyond the current duration | Do not seek beyond the duration; reject an endpoint more than one second beyond it. |
| Manual prompt remains after a video/part switch or playback leaves its segment | Do not apply its stale seek to the current player. |
| User replays from near the end to the beginning | Allow the initial segment to trigger again. |
| Community API cannot be reached or has shut down | Continue playback; do not claim live data is available. |

#### 5. Good / base / bad cases

Good: on the observed host, a configured sponsor interval for the current part jumps to its end and an independently configured manual interval presents a labeled player-local action. Base: no matching segment or a disabled switch leaves playback and progress unmodified. Bad: treating a blank cid as a wildcard, seeking a stale controller after a part switch, or enabling auto-like as a side effect of the assistant switch.

#### 6. Tests required

Run `testDebugUnitTest`, `assembleDebug`, `assembleDebugAndroidTest`, `lintDebug`, and the Android regression runner. Cover reflected inheritance and failures, exact-CID primary behavior, history eligibility, source ordering, provenance, pagination, malformed/hidden records, cancellation and replay rearming. On the target device verify historical reading and manual seek against the live snapshot when available, compare disabled behavior, and remove diagnostic fixtures before the final build. Record any unavailable device, host version or source as a verification limit.

#### 7. Wrong vs correct

```kotlin
// A missing part id must not match every part of the video.
val unsafe = segments.filter { it.cid.isBlank() || it.cid == currentCid }

// Keep only segments explicitly associated with this part.
val matching = segments.filter { it.cid == currentCid && currentCid.isNotBlank() }
```
