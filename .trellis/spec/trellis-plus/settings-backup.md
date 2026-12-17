# Settings Backup and Restore

### Scenario: settings backup and restore

#### 1. Scope / trigger

Apply this contract when changing the settings backup format, supported keys, file-picker interaction, preference synchronization, or dynamic settings selection. The supported host remains International 3.20.4 and the module minimum is API 27.

#### 2. Signatures

[`SettingsBackup`](../../../app/src/main/java/im/majo/mikufans/SettingsBackup.kt) exposes `encode(prefs)`, `decode(json)`, `restore(context, backup)`, `MAX_BYTES = 262144`, `allowedKeys`, and `restartScopedDefaults`. A UTF-8 JSON document has `format: "mikufans-settings"`, integer `version: 1`, and a `settings` object. Supported values are booleans, checked-range integers, and arrays of strings representing string sets. `SettingsRestoreResult` distinguishes `SUCCESS`, `PENDING_REMOTE`, `ROLLED_BACK`, and `UNCERTAIN`; `SettingsRecoveryNotice` distinguishes `NONE`, `PENDING`, `UNSYNCED`, and `REVIEW`.

`restoreCoordinatedSettings(target, previousLocal, previousRemote, restartScopedDefaults, writeLocal, writeRemote)` performs the two-store restore; `restoreWithPendingRecovery(begin, finishImport, restore)` requires the pending marker first; `syncWithPendingRecovery(isPending, syncRemote, finishRecovery)` finishes an interrupted import after a successful resync.

#### 3. Contracts

Export and import use an explicit whitelist derived from existing `ModuleSettings` keys. Never export or restore the account access key, runtime environment, discovered-item caches, counters, or unknown keys; never log backup contents or raw preferences. A snapshot replaces only whitelisted keys, including removal of missing whitelisted keys, so legacy skip-category sets are not shadowed by newer per-category keys. Validate the whole bounded document, duplicate fields, supported version, known keys, exact types, integer ranges, and preference-safe strings before making any changes.

The copy whitelist contains the unified `content_copy_enabled`, both legacy body switches (`disable_long_press_copy_enabled`, `enhance_long_press_copy_enabled`), and the no-longer-read `copy_dynamic_external_link_enabled`. `ModuleSettings.isContentCopyEnabled` prefers an explicit unified value; only when that key is absent does either legacy body switch being true enable copy. `migrateContentCopySetting` folds legacy values once and leaves the legacy keys in place so old backups stay importable. Because restore is a full whitelist replacement, an older backup without the unified key removes it and lets legacy values decide, while a backup containing it keeps that explicit value even when legacy keys disagree. Do not drop legacy keys during import, and do not add settings-page linkage clearing between the switches.

Ordinary `ReadableModulePreferences` local writes and their remote synchronization, `syncSnapshot`, sensitive switch writes, and batch restore share the `ModuleRemotePreferences` monitor. Preserve the existing local-first enable and remote-first disable sequence for the update, paid-emoticon, and telemetry switches. The two stores cannot be updated atomically: if a write fails, attempt compensation and distinguish confirmed local recovery from an uncertain outcome. The libxposed remote object may cache an unsuccessful earlier write, so restoring its cached snapshot is not proof of the framework's exact pre-import state.

For restart-scoped keys (`block_update_enabled`, `paid_emoticon_fix_enabled`, `reduce_telemetry_enabled`, `video_export_enabled`), a restore first writes `false` to the remote store for every key whose effective target value is false, so a running host can observe the disable before the rest of the snapshot. Rollback restores the previous local and remote values and reports `ROLLED_BACK` only when those writes are confirmed; otherwise report `UNCERTAIN`.

A missing service allows local persistence with `PENDING_REMOTE`, never a claim that the host already synchronized. Before the first restore write, persist a private pending-synchronization marker without backup contents or preference values; if that marker cannot be confirmed, do not start writing. After process restart or framework connection, retry synchronization from the local snapshot that actually survived under the same coordination lock. A failed local SharedPreferences commit can change the process cache without persisting it, so confirm the exact local snapshot with a successful synchronous commit before sending it remotely or clearing a pending marker. Keep the marker while local persistence, service availability, or the remote commit is unconfirmed, and tell the user to verify settings and restart the host. A confirmed remote call does not prove framework disk persistence, prevent intermediate host reads, or establish that an interrupted import reached its target. When editing visible hidden-item or tag checkboxes, retain existing selections that are not displayed on that device.

An ordinary write that cannot reach the remote store marks `unsynced_settings`. The settings banner priority is `PENDING > UNSYNCED > REVIEW > NONE`; UNSYNCED clears only after a complete local snapshot actually reaches the remote store, or after a confirmed import succeeds. Re-entering the settings page does not rebind the service: allow background start, fully exit and reopen mikufans, then restart the host.

File import and export use the Android system document picker and do not require broad storage permission. The application-scoped controller retains progress and results while its process lives; file reads and exports can be cancelled, stale callbacks must be ignored, and a provider may continue writing after cancellation. A settings write cannot be safely presented as cancelled once started.

With an already-synced configuration, the host can be launched directly after a reboot without opening the module first; the module does not have to stay resident. A host read may still query the content provider and briefly wake the module, so do not claim it never does. The first-ever bind or first sync is not established by that evidence, and no keep-alive or extra permission is added for cold start. Host-side caches and restart-scoped hooks require a host restart after restore.

#### 4. Validation and error matrix

| Condition | Required behavior |
| --- | --- |
| Unknown version/key, duplicate field, invalid value, malformed UTF-8 or oversized file | Reject before changing preferences. |
| Backup omits the unified copy key but contains a true legacy switch | Remove the unified key and let legacy any-true decide. |
| Backup contains the unified copy key and a conflicting legacy switch | Keep the explicit unified value. |
| User cancels a file operation | Do not apply settings; ignore old callbacks and warn if an export may be incomplete. |
| Framework service unavailable | Save locally only and show the pending synchronization state. |
| Local commit during recovery fails or throws | Keep pending; do not send the in-memory snapshot to the remote store. |
| Clearing the pending marker after import is unconfirmed | Keep or restore pending where possible and report an uncertain result, not complete success. |
| One store fails | Attempt safe-order compensation; report an uncertain result if recovery cannot be confirmed. |
| Restore targets a restart-scoped switch at false | Disable it remotely first; on failure roll back and do not report success. |
| A previously hidden item or selected tag is not currently displayed | Preserve it when the user changes other visible selections. |
| App process dies during restore | Reconcile the surviving local snapshot after service connection, retain pending status on failure, and prompt verification; do not claim the original import completed or an atomic outcome. |
| An ordinary write cannot reach the remote store | Keep the local value and show the UNSYNCED banner until a complete snapshot syncs. |
| Settings page is reopened without the service rebinding | Keep the notice; require a full module restart, then a host restart. |
| Host cold starts with an already-synced profile | Use the existing settings without requiring module residency; do not infer first-sync coverage. |

#### 5. Good / base / bad cases

Good: export user settings without the access key, then restore them on another device and retain undiscovered hidden items. Base: an absent whitelisted key restores its existing default. Bad: call `clear()` on the complete preference store, treat a queued remote write as proof that both stores are synchronized, or let a legacy true value override an explicit unified false.

#### 6. Tests required

Run JVM tests for coordinated write ordering, rollback, cancellation result ownership, interrupted-import recovery, failed or unavailable remote synchronization, notice priority, and preservation of unshown selections. Run `ContentCopySettingTest` for the default, legacy any-true, explicit unified precedence, migration idempotence, and backup allowlist membership. Run the Android regression runner for real platform JSON parsing, unsupported input, sensitive-key exclusion, legacy skip categories, explicit unified copy precedence, and recovery notice/marker failure. Build and run Lint, then exercise system-picker export, import, cancellation, and rejected files on an authorized device. Record actual host restart, process-lifecycle, cold-start, and framework synchronization coverage rather than treating a build as device evidence; the 12-17 evidence covers an already-synced profile, not first sync.

#### 7. Wrong vs correct

```kotlin
// Wrong: removes credentials and runtime state as well as settings.
prefs.edit().clear().commit()

// Correct: validate a bounded snapshot and handle the coordinated result.
val backup = SettingsBackup.decode(json)
val result = SettingsBackup.restore(context, backup)
```
