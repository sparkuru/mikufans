# Implementation plan

1. Review the existing network client, player state, category modes and manual prompt; keep current exact-CID API behavior and settings intact.
2. Add a bounded historical-page client and Android HTML parser with strict metadata eligibility, provenance, response size, page completeness and field validation. Use the existing HTTP client and avoid copying site data into the repository.
3. Carry provenance through shared playback state; make historical automatic/manual categories present only a clearly identified manual action. Keep ignore, marker-only and exact-CID API modes intact, and reject stale actions.
4. Add meaningful controlled regression cases for BV/CID checks, malformed or partial pages, hidden entries, category/action mapping, pagination, source fallback and manual-only decisions.
5. Run `./hako env JAVA_TOOL_OPTIONS=-Duser.home=/app/.devhome gradle --offline --no-daemon testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest`; run the Android regression runner and validate the final production build on the Android 11 board with real historical data. Record failures and restore device settings and temporary diagnostics.
6. Review the complete diff against `prd.md`, register durable project conventions and source notices where applicable, validate task contexts, and use the project's review and commit gates. Preserve the pre-existing follower-list task and the earlier source-correction edits.
