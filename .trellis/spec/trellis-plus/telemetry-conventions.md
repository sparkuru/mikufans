# Telemetry Hook Conventions

## Scenario: reduce selected telemetry on International 3.20.4

### 1. Scope / trigger

Apply this contract when changing [`TelemetryHook.kt`](../../../app/src/main/java/im/majo/mikufans/feats/hook/TelemetryHook.kt), [`TelemetryCompatibility.kt`](../../../app/src/main/java/im/majo/mikufans/feats/hook/TelemetryCompatibility.kt), or their cross-process setting. The observed targets are specific to the main process of `com.bilibili.app.in` 3.20.4 / 8230800; other versions, processes, SDK entry points, native code, and WebViews need independent evidence.

### 2. Signatures

- `ModuleSettings.KEY_REDUCE_TELEMETRY_ENABLED` is a Boolean with default `false`; `ModuleRemotePreferences.setReduceTelemetryEnabled(context, enabled)` coordinates local and remote writes and reports whether both were confirmed.
- `isSupportedTelemetryHost(packageName, processName, versionName, versionCode)` requires the exact host and process plus both version values. `findTelemetryMethod(owner, name, *parameters)` accepts only an instance `void` method with the exact parameters.
- The observed hooks target `zz0.r.a(String)` for a Firebase explicit event, `APMRecorder.g(byte[])` for `apm_na` delivery, and `b91.d.f(Context, b91.a)` for Bugly initialization. Their callers are respectively `zz0.k.a(String)`, `APMRecorder.e(String)`, and `b91.d.e(Context, b91.a)`; the implementation attempts caller deoptimization.

### 3. Contracts

With the setting enabled and the exact host and signature matched, skip only those selected methods. With the setting disabled or unavailable, call the original method; preserve exceptions from that original call. `RestartScopedBooleanSetting` keeps a hook instance disabled after it observes `false`; the UI requires a host restart. An unavailable or mismatched method is skipped, and an unconfirmed coordinated setting write must use the existing compensation and UI notice rather than claim atomicity.

Keep `b91.d.e` in control: it saves application context after invoking `f`, while `f` contains both `CrashReport.initCrashReport` and a `CrashModule.init` fallback. The APM caller clears its in-memory queue after the send method returns, so skipping the send can discard unsent samples; a send response can also update persisted APM configuration, so the configuration may become stale. Never broaden the hook to an entire domain, change Firebase's persistent collection preference, actively delete the host's persistent queues or history, or claim that all telemetry is disabled based on these three methods.

### 4. Validation and error matrix

| Condition | Required behavior |
| --- | --- |
| Unsupported package, process, version, parameter list, return type, or static method | Do not replace the target behavior. |
| Both setting sources are unavailable or throw | Call the original method; do not infer an enabled setting. |
| Exact target and enabled setting | Skip only that target; allow its caller to continue. |
| Original method throws while suppression is disabled | Preserve the original exception. |
| Caller deoptimization is unavailable | Log the condition without claiming that every invocation is intercepted. |
| Remote or local setting write is unconfirmed | Attempt the existing compensation and report synchronization failure. |

### 5. Good / base / bad cases

Good: a verified search event reaches the explicit Firebase adapter and is skipped when enabled. Base: the default-off setting leaves the event and host initialization under original control. Bad: blocking `data.bilibili.com` wholesale, suppressing outer Bugly initialization and its context assignment, or promising coverage for automatic Firebase events.

### 6. Tests required

Run the JVM tests, `lintDebug`, debug and Android test builds, and the existing Android regression runner. Cover host and signature boundaries, setting read failures, enabled/disabled calls, original exception propagation, and coordinated write failures. On an authorized matching host, compare off/on/off with category-only diagnostics, verify the Bugly fallback and outer context, observe APM queue behavior, and exercise account UI, home, search, playback, and progress without recording private data. Record unverified service-side behavior and SDK paths.

### 7. Wrong vs correct

```kotlin
// Wrong: the outer method also saves the host's application context.
env.replace(outerBuglyInit) { null }

// Correct: leave the outer method running and guard the verified inner method.
env.replace(innerBuglyInit) { param ->
    invokeUnlessTelemetryBlocked(enabled.isEnabled()) { param.invokeOriginalMethod() }
}
```
