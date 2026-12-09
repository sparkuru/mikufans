# Settings Backup and Restore

### Scenario: settings backup and restore

#### 1. Scope / trigger

Apply this contract when changing the settings backup format, supported keys, file-picker interaction, preference synchronization, or dynamic settings selection. The supported host remains International 3.20.4 and the module minimum remains API 26.

#### 2. Signatures

[`SettingsBackup`](../../../app/src/main/java/im/majo/mikufans/SettingsBackup.kt) exposes `encode(prefs)`, `decode(json)`, `restore(context, backup)`, and `MAX_BYTES = 262144`. A UTF-8 JSON document has `format: "mikufans-settings"`, integer `version: 1`, and a `settings` object. Supported values are booleans, checked-range integers and arrays of strings representing string sets. `SettingsRestoreResult` distinguishes `SUCCESS`, `PENDING_REMOTE`, `ROLLED_BACK`, and `UNCERTAIN`.

#### 3. Contracts

Export and import use an explicit whitelist derived from existing `ModuleSettings` keys. Never export or restore the account access key, runtime environment, discovered-item caches, counters or unknown keys; never log backup contents or raw preferences. A snapshot replaces only whitelisted keys, including removal of missing whitelisted keys, so legacy skip-category sets are not shadowed by newer per-category keys. Validate the whole bounded document, duplicate fields, supported version, known keys, exact types, integer ranges and preference-safe strings before making any changes.

Ordinary `ReadableModulePreferences` local writes and their remote synchronization, `syncSnapshot`, sensitive switch writes and batch restore share the `ModuleRemotePreferences` monitor. Preserve the existing local-first enable and remote-first disable sequence for the update, paid-emoticon and telemetry switches. The two stores cannot be updated atomically: if a write fails, attempt compensation and distinguish confirmed local recovery from an uncertain outcome. The libxposed remote object may cache an unsuccessful earlier write, so restoring its cached snapshot is not proof of the framework's exact pre-import state. A missing service allows local persistence with `PENDING_REMOTE`, never a claim that the host already synchronized. Host-side caches and restart-scoped hooks require a host restart after restore.

File import and export use the Android system document picker and do not require broad storage permission. The application-scoped controller retains progress and results while its process lives; file reads and exports can be cancelled, stale callbacks must be ignored, and a provider may continue writing after cancellation. A settings write cannot be safely presented as cancelled once started. Before the first restore write, persist a private pending-synchronization marker without backup contents or preference values; if that marker cannot be confirmed, do not start writing. After process restart or framework connection, retry synchronization from the local snapshot that actually survived under the same coordination lock. A failed local SharedPreferences commit can change the process cache without persisting it, so confirm the exact local snapshot with a successful synchronous commit before sending it remotely or clearing a pending marker. Keep the marker while local persistence, service availability or remote commit is unconfirmed, and tell the user to verify settings and restart the host. A confirmed remote call does not prove framework disk persistence, prevent intermediate host reads, or establish that an interrupted import reached its target. When editing visible hidden-item or tag checkboxes, retain existing selections that are not displayed on that device.

#### 4. Validation and error matrix

| Condition | Required behavior |
| --- | --- |
| Unknown version/key, duplicate field, invalid value, malformed UTF-8 or oversized file | Reject before changing preferences. |
| User cancels a file operation | Do not apply settings; ignore old callbacks and warn if an export may be incomplete. |
| Framework service unavailable | Save locally only and show the pending synchronization state. |
| Local commit during recovery fails or throws | Keep pending; do not send the in-memory snapshot to the remote store. |
| Clearing the pending marker after import is unconfirmed | Keep or restore pending where possible and report an uncertain result, not complete success. |
| One store fails | Attempt safe-order compensation; report an uncertain result if recovery cannot be confirmed. |
| A previously hidden item or selected tag is not currently displayed | Preserve it when the user changes other visible selections. |
| App process dies during restore | Reconcile the surviving local snapshot after service connection, retain pending status on failure and prompt verification; do not claim the original import completed or an atomic outcome. |

#### 5. Good / base / bad cases

Good: export user settings without the access key, then restore them on another device and retain undiscovered hidden items. Base: an absent whitelisted key restores its existing default. Bad: call `clear()` on the complete preference store or treat a queued remote write as proof that both stores are synchronized.

#### 6. Tests required

Run JVM tests for coordinated write ordering, rollback, cancellation result ownership, interrupted-import recovery, failed or unavailable remote synchronization, and preservation of unshown selections; run the Android regression runner for real platform JSON parsing, unsupported input, sensitive-key exclusion and legacy skip categories. Build and run Lint, then exercise system-picker export, import, cancellation and rejected files on an authorized device. Record actual host restart, process-lifecycle and framework synchronization coverage rather than treating a build as device evidence.

#### 7. Wrong vs correct

```kotlin
// Wrong: removes credentials and runtime state as well as settings.
prefs.edit().clear().commit()

// Correct: validate a bounded snapshot and handle the coordinated result.
val backup = SettingsBackup.decode(json)
val result = SettingsBackup.restore(context, backup)
```
