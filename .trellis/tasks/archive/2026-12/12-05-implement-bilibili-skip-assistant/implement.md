# Implementation plan

1. Record the confirmed 3.20.4 host protocol and check the inherited fetch, playback, and state paths for incorrect or stale assumptions.
2. Implement the smallest version-specific binding from the seek widget to the existing video identity, player controller, progress state, and skip decision; preserve current preference and disabled behavior.
3. Tighten the API and segment-state behavior required for correct matching and failure handling, and add meaningful focused regression checks for the affected boundaries.
4. Build via hako, run relevant unit/instrumented tests and lint, and use a separately controlled fixture to exercise a real target-host player seek on the Android 11 board. Restore any device settings and test-only instrumentation.
5. Compare the final diff and actual results against the PRD, record failures and unverified paths, and run the project review gate. Preserve the pre-existing mainline edit and deferred task.
