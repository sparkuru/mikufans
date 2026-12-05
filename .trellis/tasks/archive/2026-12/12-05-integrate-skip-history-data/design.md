# Design

## Data boundary

Keep the existing hash-bucket API as the primary source and retain its exact CID filtering. When its configured sources fail or return not-found, a separately identified fallback may query BSB Browser's historical video page. An authoritative successful empty response is not replaced. Do not fabricate a historical segment CID: carry explicit source/provenance with the segment and keep the active BV/CID only as the context in which it was requested.

Before requesting the browser page, query Bilibili's public video-detail metadata. Require a successful response for the exact BV, exactly one page, and a page CID matching the active host player. Multiple parts, missing/invalid metadata, CID mismatch, network failure, or an identity change make historical results ineligible. This verifies the current upload's shape, not the original CID of a historical record; preserve that uncertainty in the UI and documentation. The user chose manual historical suggestions for this constrained case and accepted that the site receives the exact BV.

Parse the browser's existing HTML using a bounded Android-compatible parser. The Android framework's `Html.fromHtml` / `TagHandler` extracted the real table in an Android 11 probe, so use it if focused malformed-input and device checks support it, without assuming arbitrary HTML is trustworthy. Validate the requested video identity, expected table headers, result count and pagination. Read only bounded response sizes and pages; fail closed on malformed, incomplete, or unexpected pages. Skip unknown categories, non-`skip` actions, invalid intervals, hidden or shadow-hidden entries, and negative votes. Do not cache or log watched BVs beyond the existing in-memory playback state.

## Playback and UX

Carry the data provenance through the fetch result into timeline state. Historical entries in categories set to automatic or manual skipping show a manual action only; an automatic seek must never be triggered by this source. Categories set to ignore remain ignored, and existing marker-only behavior remains marker-only. Existing exact-CID API entries retain their configured modes. The historical prompt identifies the source as historical and the original part identity as unverified. A click must still check feature enablement, active BV/CID, controller identity and current position, as for the existing manual action. Keep automatic likes independently controlled.

Update the existing feature description to explain that historical lookups send the current BV to BSB Browser and that historical suggestions are manual. No new consent dialog, bundled community dataset, posting, or persistent video history is required.

## Failure and lifecycle

Perform network and parsing work off the main thread. Keep limits, retries and in-memory caching bounded; distinguish failure from an empty result so temporary site or page changes do not create misleading success. Bind asynchronous results and prompts to the initiating BV/CID and reject stale callbacks. Respect feature disablement, current category changes and existing host version checks. Existing settings and data formats need no migration.

## Validation and limits

Add targeted tests for metadata eligibility, page parsing, category/action/vote/visibility filtering, pagination, malformed input, fallback ordering, provenance and prevention of automatic seeks. Use controlled synthetic HTML for repeatable automated tests; do not vendor the community snapshot. Run the existing JVM suite, Android regression runner, Lint and debug builds. On the authorized Android 11 board, test live historical data with the original test video, an ineligible multipart case, feature-disabled behavior and stale prompt handling where feasible; restore device state and remove diagnostic instrumentation.

The browser page format is not a stable JSON API, the snapshot may cease to be served or become stale, and single-part status does not prove a historical entry's original CID. The selected behavior requires a deliberate user click for historical data. Android 8/API 26 compatibility and other devices remain subject to actual test availability.
