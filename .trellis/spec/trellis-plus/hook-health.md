# Hook health diagnostics

## Scope and trigger

When adding a factory to RoamingRuntime, assign a stable HookId, update Scope.permits and keep the owning RoamingEnv for delayed registrations. Only the international host main, :web and :download processes publish. Keep IPC and file operations off callbacks.

## Signatures

HealthPublisher.start(env, start, stats) schedules the first snapshot and checks changes every 30 seconds. HealthBridge.request(context) returns a request ID. HealthBridge.finish(id) returns the runs saved for that request. HealthBridge.clear(context) advances the generation.

## Contracts

CONNECT_HEALTH requests a connection without a snapshot. Android 14+ checks sender UID. REFRESH_HEALTH targets registered host receivers requiring the module signature permission. The Binder endpoint checks host UID and PID on each transaction. Scope ordinal and elapsed start nanos identify a handshake. Submission adds generation, request ID and a Wire v1 byte array. Replies carry generation, boot count and whether the run predates clearing. Append enum entries or version the format.

## Validation and errors

Reject payloads above 8192 bytes, disallowed or duplicate Hook IDs, mismatched runs, old generations and stale sequence numbers. If process names are hidden, the first scope declaration binds the PID. Never accept history or clear requests from host broadcasts. Keep the last successful capture time on timeout.

## Good, base and bad cases

A matching saved reply counts as refreshed. A periodic save updates history only. A delayed old-generation write must leave no records after clearing. Store at most five runs per scope in no_backup/hooks.bin and five classified incidents per Hook per run. Preserve cumulative counts within the run until cleared.

## Required checks

HealthTest covers callback propagation, concurrent counters, stale writes, limits and sensitive sentinels. On device verify cold publication before opening settings, partial and offline refresh, and a new event after clear. Check that JSON format mikufans-hook-health v1 and selected summaries exclude raw messages, stacks and account data.

## Wrong and correct

Counting factory starts as registrations reports false successes. Count successful intercept registrations and preserve passthrough exceptions. Exclude failures from the host original method when counting callback errors.
