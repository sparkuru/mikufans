# Android and LSPosed Conventions

These conventions describe the current implementation and identify the checks needed when changing it. Target-host behavior still requires evidence from the relevant APK and device; a successful module build alone does not demonstrate a working hook.

## Layout and user interface

The Android application is under `app/`. Kotlin application, settings, and bridge code lives in `app/src/main/java/im/majo/mikufans/`; shared hook and reflection helpers are in its `feats/` directory, and individual feature hooks are in `feats/hook/`. Android resources are under `app/src/main/res/`, and libxposed metadata is under `app/src/main/resources/META-INF/xposed/`.

The current settings UI uses native Android Views. [`SettingsActivity.kt`](../../../app/src/main/java/im/majo/mikufans/SettingsActivity.kt) owns the activity and navigation, while [`SettingsContentFactory.kt`](../../../app/src/main/java/im/majo/mikufans/SettingsContentFactory.kt) builds page content. Extend those paths for a task that changes this UI; do not assume a web frontend or Compose implementation exists. User-facing strings also have Android resource definitions in `app/src/main/res/values/strings.xml`.

## Module, process, and hook registration

[`java_init.list`](../../../app/src/main/resources/META-INF/xposed/java_init.list) names `im.majo.mikufans.MikufansModule`; [`module.prop`](../../../app/src/main/resources/META-INF/xposed/module.prop) specifies a minimum libxposed API of 102, a target API of 102, and static scope. The target is not a maximum; API versions above 102 have not been independently verified. [`scope.list`](../../../app/src/main/resources/META-INF/xposed/scope.list) lists four target packages, including `com.bilibili.app.in`. Treat this as configured scope, not proof that every feature is compatible with every listed host.

[`MikufansModule.kt`](../../../app/src/main/java/im/majo/mikufans/MikufansModule.kt) checks target package and process, starts the runtime after application attachment or through the current application, and uses atomic guards against repeated startup. When changing supported targets, review the scope file, `MikufansModule` target set, [`ModuleSettingsProvider.kt`](../../../app/src/main/java/im/majo/mikufans/ModuleSettingsProvider.kt) caller allowlist, and [`AndroidManifest.xml`](../../../app/src/main/AndroidManifest.xml) package queries together.

[`RoamingRuntime.kt`](../../../app/src/main/java/im/majo/mikufans/feats/RoamingRuntime.kt) places factories in main, `:web`, or `:download` process lists and ignores unsupported processes. Feature hooks extend `BaseRoamingHook` and implement `startHook()`; [`ShareHook.kt`](../../../app/src/main/java/im/majo/mikufans/feats/hook/ShareHook.kt) shows registration in both main and web scopes and counts resolved methods. Put a new hook in the process where its target actually runs, and reuse [`Reflect.kt`](../../../app/src/main/java/im/majo/mikufans/feats/Reflect.kt) and [`Api102Hook.kt`](../../../app/src/main/java/im/majo/mikufans/feats/Api102Hook.kt) where they fit.

Reflection helpers may return `null`, and individual method helpers may return zero when a target is absent. Those values are observations, not evidence that the intended behavior is installed. Obfuscated class names and method signatures are host-version-sensitive: inspect the actual 3.20.4 APK when relevant, record the matched target and process, and exercise the affected feature on an appropriate device.

### Scenario: share purification and free-copy clipboard hooks

#### 1. Scope / trigger

Use this contract when changing [`ShareHook.kt`](../../../app/src/main/java/im/majo/mikufans/feats/hook/ShareHook.kt), [`ShareLinkPurifier.kt`](../../../app/src/main/java/im/majo/mikufans/feats/hook/ShareLinkPurifier.kt), or [`FreeCopyHook.kt`](../../../app/src/main/java/im/majo/mikufans/feats/hook/FreeCopyHook.kt). The two hooks can intercept the same host clipboard operation. Also apply the dynamic-link scenario below when coordinating their behavior with a dynamic link copy. On the Android 11 development board, `com.bilibili.app.in` 3.20.4 could not resolve the module package by name, although libxposed supplied its application information.

#### 2. Signatures

- `ShareLinkPurifier.purifyLink(url: String, transformAv: Boolean): String` purifies one link; `purifyText(text: String, transformAv: Boolean): String` applies the same behavior to links in text.
- `isTitledBilibiliShare(text: String): Boolean` recognizes the observed `【title】 https://…` share shape and validates the link host.
- `XposedInterface.moduleApplicationInfo` supplies the module `ApplicationInfo` used by `PackageManager.getResourcesForApplication(ApplicationInfo)` for free-copy dialog labels.

#### 3. Contracts

Resolve only the supported short-link hosts `b23.tv` and `bili2233.cn`, sending their path without the input query or fragment. For a Bilibili redirect, an explicit nonblank input `p` overrides the redirect page; input `t` and `start_progress` select the input as the whole time source. Without an explicit input time, use the redirect time and preserve the existing milliseconds-to-seconds conversion. An unavailable or invalid redirect retains the complete input, which may still contain tracking data. Do not promise successful purification in that case.

With the relevant switches enabled, the observed titled share must bypass free-copy interception, while ordinary text still opens the free-copy dialog. For the observed titled form, allow only whitespace after the supported URL. A copy matching the active dialog's selected text must not open another dialog. If a dialog is already shown, preserve a separate subsequent copy without stacking another dialog. If the activity or labels are unavailable, leave the original clipboard call in control; if a scheduled dialog cannot be shown, attempt the original copy and log failure without recording its text. Keep the dialog reference weak and clear it on dismissal.

#### 4. Validation and error matrix

| Condition | Required behavior |
| --- | --- |
| Input short link has `p=1&t=37` and resolves to a Bilibili video | Return the target with those locator values and the existing `unique_k` convention. |
| Redirect fails or is invalid | Return the original short link, query, and fragment. |
| Free-copy resources or foreground activity are unavailable | Do not silently suppress the original copy. |
| A displayed free-copy dialog copies its selected text | Allow the selected copy without showing a second dialog. |
| Another copy occurs while a free-copy dialog is shown | Preserve the later copy without stacking dialogs. |
| A user cancels the dialog | Leave the previous clipboard contents intact. |
| A third-party or lookalike domain appears in titled text | Do not classify it as the observed Bilibili share form. |

#### 5. Good / base / bad cases

Good: a titled video share copies a purified long link while free-copy is enabled. Base: ordinary text shows the dialog and its original-copy button works. Bad: deleting short-link locators before saving them, swallowing a copy when the host cannot resolve the module package, or recursively intercepting the dialog's own selection copy.

#### 6. Tests required

Run `testDebugUnitTest`, `assembleDebug`, `assembleDebugAndroidTest`, and `lintDebug`; run the device instrumentation runner recorded in the task verification. On the target host exercise settings enabled and disabled, a real short link with known locator values, titled video sharing while free-copy is enabled, ordinary text, dialog selection, and cancel. Use a controlled failure to check resource-unavailable fallback. Record domains, host/device versions, untested share formats, and slow-network limits; do not save tracking parameters or account data.

#### 7. Wrong vs correct

```kotlin
// The host may be unable to resolve the module package by name.
val moduleContext = hostContext.createPackageContext(modulePackage, Context.CONTEXT_IGNORE_SECURITY)

// Use application information supplied by libxposed for the module's resources.
val resources = hostContext.packageManager.getResourcesForApplication(xposed.moduleApplicationInfo)
```

Resource lookup and dialog creation can still fail; handle those failures at the clipboard boundary rather than claiming that a copy occurred.

### Scenario: dynamic external links and clipboard hooks

#### 1. Scope / trigger

Apply this contract when changing dynamic-link copying, [`DynamicLinkTarget.kt`](../../../app/src/main/java/im/majo/mikufans/feats/hook/DynamicLinkTarget.kt), [`OriginalCopyGuard.kt`](../../../app/src/main/java/im/majo/mikufans/feats/hook/OriginalCopyGuard.kt), or the clipboard paths of `ShareHook` and `FreeCopyHook`. Controlled Android 11 observations for International 3.20.4 are recorded in the dynamic-link task's `research/host-click-path.md`.

#### 2. Signatures

- `ModuleSettings.KEY_COPY_DYNAMIC_EXTERNAL_LINK_ENABLED` is the Boolean preference for the independent setting; its default is `false`.
- `classifyDynamicLink(raw: String?): DynamicLinkTarget` returns `BILIBILI`, `EXTERNAL`, or `UNKNOWN`; `copyDynamicExternalLinkIfEligible` passes the original string to its copy callback only for an enabled, identifiable external target.
- `OriginalCopyGuard.allow` permits an existing free-copy operation; `OriginalCopyGuard.preserveDynamicLink` additionally protects one dynamic-link copy from share purification. Both restore their previous thread-local state after nesting or exceptions.
- On the observed target, `com.bilibili.bplus.followinglist.widget.span.e.onClick(View)` receives a `DescTextView`; the span's `b` field refers to `Description`. Its `b` is the node type, `c` is the general URI, and `i` is the optional goods object. The goods object's `t.b` is its promotional jump URL. These names are version-specific observations, not a compatibility promise for other versions.

#### 3. Contracts

The short-click Hook runs only in the main process of `com.bilibili.app.in` 3.20.4 / 8230800, and only for the observed dynamic-text view and matching reflected signatures. For a type 6 node with a goods object, classify and copy the original goods jump URL, not the general URI: the host supplies the goods field to its jump helper and these two strings are not guaranteed equal. If the required goods value cannot be read or identified, preserve the original click. Other nodes, including type 6 without a goods object, use the general URI as in the host's regular path. Copy identifiable third-party links as the complete original string without resolving redirects or removing query parameters, and leave Bilibili targets to the host. The classifier compares normalized hosts on label boundaries, not by substring; `bilibili.com`, `bilibili.tv`, `b23.tv`, `bili2233.cn` and their subdomains are treated as Bilibili, as are exact short-link hosts `bili22.cn`, `bili23.cn`, `bili33.cn` and the `bilibili:`, `bili:`, `abiliav:`, `bilibili.oauth:` routes. The target manifest also declares `/video/` paths on exact hosts `bilibili.cn`, `www.bilibili.cn`, `m.acg.tv`, `bilibili.kankanews.com` and `bilibili.smgbb.cn`; only those paths get the same treatment. Supported Android wrapper URIs are classified from their reconstructed inner data while the complete wrapper is copied unchanged. Unrecognized, malformed or ambiguous targets remain under host control.

On the same version and process, long-pressing a goods span or an identifiable external link copies independently of the short-click preference. Dynamic type 6 uses the same field selection as short clicks. The movement method calls onClick on release, so deliver cancellation after successful copying. In comment3, RichTextView.performLongClick(float, float) reaches a CharacterStyle (ui.span.b), whose callback holds AdProcessor$process$1$1.$content. Prefer Ad.e (webUrl) over an app-only scheme. A ClickableSpan-only lookup misses this path. For ordinary comment3 links use ui.span.j and LinkProcessor, checking Link.d() and then the raw field with the long-press selector. Long presses also accept Bilibili short links, supported commerce web hosts and bilibili://mall routes without expanding redirects. Preserve other internal navigation. Show the localized success Toast after a successful long-press write on all supported Android versions. The separate comment2 path uses df.d.onTouchEvent and j0$a.j (valid UrlInfo, positive itemId identifies goods). Preserve ordinary comment menus, reject ambiguous hits, and do not resolve redirects. Test adjacent spans and wrapped lines with the instrumentation group goods. Check actual clipboard equality separately from system feedback.

The target manifest declares `bilibili://browser` and `bilibili://external` routes, which currently retain the host's behavior like other `bilibili:` routes. Their occurrence in dynamic spans and the semantics of any embedded target have not been verified; do not claim that wrapped third-party targets are copied or infer decoding rules without evidence from an actual dynamic sample.

Set the dynamic-link guard only around the synchronous clipboard write. The guard must prevent both FreeCopy interception and `ShareHook`'s clipboard purifier for that write: a non-web external URI can contain an unencoded Bilibili URL that the share regex would otherwise rewrite or resolve. Ordinary `allow` calls from FreeCopy still pass through normal share purification. If clipboard copying fails, leave the original click in control; feedback failure after a successful copy must not trigger the original click. Do not log copied addresses or private data.

#### 4. Validation and error matrix

| Condition | Required behavior |
| --- | --- |
| Setting disabled, target host unsupported, class or signature absent | Leave the original click in control; log relevant initialization failures without link content. |
| Short click on a recognized Bilibili route or host | Preserve the host's existing navigation. |
| Type 6 node has goods with a jump URL different from the general URI | Classify and copy the goods jump URL; do not substitute the general URI. |
| Type 6 node has goods but its jump URL is missing or invalid | Preserve the original click; do not guess from the general URI. |
| Recognized external target, including a supported Android wrapper | Copy the entire original string and consume the click only after the clipboard write succeeds. |
| Missing, malformed or ambiguous target; clipboard write fails | Preserve the original click and do not report copy success. |
| External dynamic URI embeds an unencoded Bilibili short link while share purification is enabled | Preserve the entire external URI and do not invoke the short-link resolver. |
| An ordinary FreeCopy fallback uses `allow` | Keep the existing share-purification behavior. |

#### 5. Good / base / bad cases

Good: clicking a recognized external link copies its original query and fragment while share purification and free copy are enabled. Base: a Bilibili topic keeps navigating in-app. Bad: classifying `bilibili.com.example.org` as Bilibili, rewriting an embedded `b23.tv` link, or swallowing the click when clipboard access fails.

#### 6. Tests required

Run `testDebugUnitTest`, `lintDebug`, `assembleDebug`, and `assembleDebugAndroidTest`; run the task's Android instrumentation runner, including its `Intent.parseUri` comparisons and embedded-short-link guard case. Cover goods URL selection when it differs from the general URI and when it is unavailable. On the target host test the setting on and off, actual external and Bilibili links, share purification and free-copy combinations, and original free-copy selection and cancel behavior. Record device/host version, unverified dynamic entry points or URI formats, and any limits of comparing the copied value with the host's later routing target.

#### 7. Wrong vs correct

```kotlin
// The FreeCopy-only guard still allows ShareHook to rewrite embedded links.
OriginalCopyGuard.allow { clipboard.setPrimaryClip(clip) }

// The dynamic-link scope protects this single write from both hooks.
OriginalCopyGuard.preserveDynamicLink { clipboard.setPrimaryClip(clip) }
```

### Scenario: Android API boundaries for hooks and settings navigation

#### 1. Scope / trigger

Apply this contract when changing the libxposed API 102 hook boundary, host class-loader selection, settings Back navigation, or window insets. The application declares `minSdk=27` (Android 8.1) and requires libxposed API 102 or newer. The cached API, service, and service-interface 102 AAR manifests each declare a minimum of API 26, below the application's own minimum. The supported range is API 27 through the latest release, matching Vector's upstream minimum of Android 8.1; API 26 is no longer supported.

#### 2. Signatures

- `RoamingEnv.hookBefore`, `hookAfter`, and `replace` accept `Executable`; `Method` and `Constructor<*>` are compatible with that type on the app's supported API levels.
- `MikufansModule.onPackageLoaded(PackageLoadedParam)` starts the host runtime once, choosing the application class loader and then the framework default on API 29+ or `Context.classLoader` below 29 when needed.
- `SettingsActivity` routes both its API 33+ `OnBackInvokedCallback` and its older `onBackPressed()` path through the same navigation handler.

#### 3. Contracts

Keep the app minimum at API 27 and the module's libxposed minimum at API 102 unless the user approves a support-policy change. Do not assume the host class loader is always the module class loader or invoke `PackageLoadedParam.getDefaultClassLoader()` below API 29. On API 33+ the activity registers the system Back callback and unregisters it on destruction; on older systems the legacy callback remains necessary. The hidden-features page returns to settings root, while other pages finish. The intro and settings pages apply system-bar and display-cutout insets on all four sides using the API 30 interface on API 30+, the available legacy interfaces on API 27–29, and cutout safety values only on API 28+. Calculate each application from the original padding so repeated inset dispatch does not accumulate. The shared system-bar appearance helper requests dark status icons for these light surfaces after the decor attaches; API 27–29 uses the legacy flags. On API 27–34 in system night mode it uses a dark navigation bar with light navigation icons, since Android 11 gesture navigation can otherwise render a white handle on the light surface.

#### 4. Validation and error matrix

| Condition | Required behavior |
| --- | --- |
| Device API below 27 | The package declares API 27 as its install minimum; these systems are outside the supported app range. |
| API 27–28 application class loader is unavailable | Use `Context.classLoader` without calling the API 29 framework method. |
| API 29+ application class loader is unavailable | Use the framework default class loader. |
| API 33+ system Back is invoked | Run the same page-specific action as the legacy Back path. |
| API 27 window insets | Use available system-window insets without accessing display-cutout APIs. |
| A display cutout or system bar occupies a side in landscape | Keep intro and settings content and toolbar actions inside that side's safe inset. |
| Insets are dispatched again | Recalculate from the original padding instead of adding the same inset repeatedly. |
| API 30+ decor is not yet attached | Apply the system-bar icon appearance once the decor attaches. |
| API 27–34 system night mode | Keep navigation controls visible against a dark navigation bar; preserve the light page and dark status icons. |

#### 5. Good / base / bad cases

Good: an API 35 or API 36 gesture returns from hidden features to settings root. Base: an API 30 Back event follows the same transition. Bad: treating the dependency's lower declared API 26 minimum as proof of a working framework or device at our API 27 minimum, or globally suppressing `NewApi` instead of guarding the runtime boundary.

#### 6. Tests required

Run `lintDebug`, `testDebugUnitTest`, and `assembleDebug`; inspect the generated APK's minSdk and packaged module metadata. Exercise the intro and settings pages in portrait and landscape where a cutout or side navigation bar is available, including system-bar contrast, repeated inset dispatch, large fonts, and settings Back. Verify module startup plus the changed host path on the target host. Record untested API versions, cutout devices, hot reload, and individual hook paths explicitly; an Android 16 edge-gesture result does not prove all predictive animations or API 27–29 compatibility.

#### 7. Wrong vs correct

```kotlin
// Wrong: this framework method is API 29+.
val loader = param.getDefaultClassLoader()

// Correct when the application's own class loader is unavailable.
val loader = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
    param.getDefaultClassLoader()
} else {
    application.classLoader
}
```

## Settings and cross-process data

[`ModuleSettings.kt`](../../../app/src/main/java/im/majo/mikufans/ModuleSettings.kt) defines the `bbzq_settings` preference name, keys, defaults, and typed accessors. For example, `isSkipSplashAdEnabled` reads its boolean key with default `true`. Reuse these definitions in UI and hook code instead of introducing competing key strings or defaults. Persisted keys, types, set encodings, page identifiers, provider method names, and Bundle fields are compatibility-sensitive; trace existing readers and writers before changing them.

`SettingsActivity` wraps its private `SharedPreferences` in [`ReadableModulePreferences.kt`](../../../app/src/main/java/im/majo/mikufans/ReadableModulePreferences.kt), which records editor operations and delegates remote synchronization to [`ModuleRemotePreferences.kt`](../../../app/src/main/java/im/majo/mikufans/ModuleRemotePreferences.kt). Hooks access `env.prefs`, supplied by [`ModuleSettingsBridge.kt`](../../../app/src/main/java/im/majo/mikufans/ModuleSettingsBridge.kt). The bridge reads remote preferences and the content provider; when both return values, provider values win duplicate keys. Its nonempty cache and provider retry logic use a five-second interval, with fallback defaults when neither source supplies values.

The bridge editor's `commit()` invokes `apply()` and returns `true`; provider writes use preference `apply()`, so that return value does not establish end-to-end durable persistence. Verify a setting change across the actual process boundary and restart when that behavior is in scope. The provider authorizes a caller when a package associated with its UID matches the module or allowlist; preserve and test that boundary when changing access. [`AccessKeyRepository.kt`](../../../app/src/main/java/im/majo/mikufans/AccessKeyRepository.kt) can retain a validated access key: never include preference dumps, access keys, tokens, or private account values in logs or task evidence.

### Scenario: update-blocking setting across module and host

#### 1. Scope / trigger

Use this contract when changing the `block_update_enabled` switch or its hook for `com.bilibili.app.in` 3.20.4. Android 11 device testing showed that the host may not resolve the module provider even while libxposed remote preferences work. An optional Play recovery split can separately ask Google Play to open its update page during startup, even when the ordinary startup update check is blocked.

#### 2. Signatures

- `ModuleSettings.KEY_BLOCK_UPDATE_ENABLED: String` identifies the Boolean preference; `DEFAULT_BLOCK_UPDATE_ENABLED` is `true`.
- `ModuleSettingsBridge.getBooleanFromAvailableSources(key: String, defValue: Boolean): Boolean?` reads the provider first and then remote preferences; `null` means neither value was obtainable.
- `ModuleRemotePreferences.setBlockUpdateEnabled(context: Context, enabled: Boolean): Boolean` coordinates this switch's local and remote writes. Its result says whether both writes were confirmed, not that two stores are atomic.
- The observed optional split declares `com.android.vending.recovery.RecoveryUpdateContentProvider`; its private instance method `startUpdate(): void` initiates Play recovery. Resolve the exact zero-argument instance signature, and treat a missing class or different signature as unavailable.

#### 3. Contracts

The hook runs only in the target package's main process, version code `8230800` / version name `3.20.4`, on the app's supported Android 8.1 or newer. If the setting is unavailable, it leaves the host method in control. Once a hook instance reads `false`, that instance stays disabled for its lifetime. The settings page says to restart the host and reports when synchronization is unconfirmed; hot reload may create another instance and was not separately verified. Register the optional recovery-method hook independently of the ordinary update hooks: when the setting is enabled, skip only that method; otherwise leave it in control. Do not disable the Provider or block Play globally as part of the module implementation.

#### 4. Validation and error matrix

| Condition | Required behavior |
| --- | --- |
| Provider available | Use its Boolean, including the configured default for a missing key. |
| Provider unavailable, remote readable | Use the remote Boolean; the Android 11 board exercised this path. |
| Both reads unavailable or throw | Do not block the host update call; log without private data. |
| Setting write cannot be confirmed | Attempt compensation and show the synchronization notice; do not claim an atomic commit. |
| A confirmed `false` was read earlier by this hook instance | Keep update blocking disabled for that instance, even if a later source is stale. |
| Recovery split absent or its method signature differs | Leave that optional path alone and still attempt the ordinary update hooks. |
| Recovery method runs with a readable enabled setting | Skip the recovery call and record a non-sensitive hit; keep the Provider itself enabled. |

#### 5. Good / base / bad cases

- Good: disabling the switch writes remote then local, restarting the host restores the original update behavior, and the UI agrees with the saved state.
- Base: an unset, readable preference defaults to enabled and a blocked manual check gives an explicit notice.
- Bad: treating an unavailable source or the bridge's generic fallback as proof of a saved value, or presenting an uncertain two-store write as successful.

#### 6. Tests required

Run `testDebugUnitTest` for source priority, unavailable reads, hook-instance disabled state, recovery method signature, and local/remote write and compensation failures. For changed host behavior, verify the setting across a real process restart and use a controlled forced-update object plus logs; a build or missing dialog alone is insufficient. Where the real recovery split and Play Store are available, restore the Provider's default component state and compare enabled and disabled settings using both a hook hit and the observed foreground activity. Existing stale snapshots, process death between writes, repeated compensation failures, hot reload, the direct `FORCE` action, and real server responses require explicit evidence before claiming coverage.

#### 7. Wrong vs correct

```kotlin
// Wrong for this hook: a generic fallback can hide unavailable settings.
val enabled = prefs.getBoolean(ModuleSettings.KEY_BLOCK_UPDATE_ENABLED, true)

// Correct: preserve the unavailable state and let the hook fail open.
val enabled = ModuleSettingsBridge.instance.getBooleanFromAvailableSources(
    ModuleSettings.KEY_BLOCK_UPDATE_ENABLED,
    ModuleSettings.DEFAULT_BLOCK_UPDATE_ENABLED,
)
```

No application SQL, ORM, or migration convention has been established by the current source. Follow the actual preferences and bridge contracts above rather than inventing a database layer.

### Scenario: account emoticon panel compatibility

#### 1. Scope / trigger

Use this contract when changing [`PaidEmoticonHook.kt`](../../../app/src/main/java/im/majo/mikufans/feats/hook/PaidEmoticonHook.kt), [`PaidEmoticonCompatibility.kt`](../../../app/src/main/java/im/majo/mikufans/feats/hook/PaidEmoticonCompatibility.kt), or their setting. It covers the main process of `com.bilibili.app.in` 3.20.4 / 8230800 and the observed video-comment panel. Do not infer purchased entitlement, successful sending, or support for other entry points from the presence of a panel icon.

#### 2. Signatures

- `ModuleSettings.KEY_PAID_EMOTICON_FIX_ENABLED` identifies a Boolean preference with default `false`; `ModuleRemotePreferences.setPaidEmoticonFixEnabled(context, enabled)` reports whether the coordinated local and remote writes were confirmed.
- `isSupportedPaidEmoticonVersion(versionName, versionCode)` requires both exact version values; `isPaidEmoticonPanelRequest(url, method)` identifies the single supported panel request.
- `applyPaidEmoticonIdentity(parameters, compatibleAppKey)` updates an eligible host parameter map; `PaidEmoticonRequestScope.withValue(active, block)` restores the previous thread-local value on exit.

#### 3. Contracts

Only an enabled, readable setting and an HTTPS `GET` to `api.bilibili.com` port 443 or the default port, path `/x/emote/user/panel`, may enter the adapted scope. Reject userinfo, fragments, other paths and hosts. Use the host's `LibBili.f("android")` app key, and change only existing nonblank `mobi_app` and `appkey` entries on the observed `HashMap` when its `access_key` is also nonblank. Leave the access key and other parameters unchanged, and allow the host's existing signing and request flow to run. Never log credentials, full query strings, or account data. The scope must mask nested non-target requests and restore its prior state after normal or exceptional exit; the original interceptor runs once.

The coordinated preference write is not atomic; on an unconfirmed write attempt compensation and show the existing synchronization notice. An unavailable preference must not enable the hook. After a hook instance has observed `false`, it remains disabled until the host is restarted, as the settings text indicates. When comparing enabled and disabled device behavior, wait for the host's panel request to refresh: an initial cached list may reflect the preceding state.

#### 4. Validation and error matrix

| Condition | Required behavior |
| --- | --- |
| Unsupported package, process, version, request or missing hook signature | Retain the host's original behavior. |
| Switch off or preference unavailable | Do not adapt the request. |
| Missing or blank host identity, access key or compatible app key; unexpected map type | Do not change the parameter map. |
| Eligible request and identity | Change only `mobi_app` and `appkey`, before the host signs. |
| Nested non-target request or exception | Do not leak the target scope; restore the previous scope. |
| Unconfirmed setting write | Attempt compensation and report the unconfirmed synchronization in the UI. |

#### 5. Good / base / bad cases

Good: an eligible panel request uses the compatible identity while retaining the account and host signing. Base: a disabled switch or unrelated request passes through. Bad: changing global client identity, credentials, server response entitlement flags, purchase behavior, or signing logic to obtain an emoticon.

#### 6. Tests required

Run `testDebugUnitTest`, `lintDebug`, `assembleDebug`, `assembleDebugAndroidTest`, and the Android regression runner. Cover version and request boundaries, missing values, untouched parameters, nested scopes, exceptions, thread isolation, unavailable settings, and preference write/compensation failures. On an authorized target device compare the same comment panel after restarting with the switch off and on, wait for refresh, and verify ordinary and target selection without publishing unless separately authorized. Record the actual account/entitlement conditions, real sending, unowned entitlement, other host versions and devices only when independently verified.

#### 7. Wrong vs correct

```kotlin
// Wrong: applying identity to every host request expands the effect beyond the observed panel.
applyPaidEmoticonIdentity(parameters, compatibleAppKey)

// Correct: apply it only inside the verified, enabled request scope.
if (requestScope.isActive()) applyPaidEmoticonIdentity(parameters, compatibleAppKey)
```

## Errors and verification

`RoamingRuntime` wraps each constructed hook's `startHook()` call in `runCatching`, logs failures, and continues with later hooks. Factory construction happens outside that catch. The runtime's final installed count is the number of factories selected, not a confirmation that every target method was found or every hook succeeded. `MikufansModule` logs ordinary runtime messages at INFO and messages with throwables at WARN using the `mikufans` tag; remote synchronization failures also use a warning.

`Api102Hook` sets callback interception to `ExceptionMode.PASSTHROUGH`, so initialization isolation does not imply that exceptions during later hook callbacks are isolated. Handle expected failures at the actual boundary, retain actionable context without secrets, and avoid reporting a skipped or missing target as success. For behavior changes, combine the applicable build checks with host version, module enablement and scope, the changed user action, resulting state, and relevant sanitized logs; document anything that could not be verified.

## Host UI injection, file authorisation, and diagnostic logs

These rules come from the 12-09 video export investigation (evidence: `.trellis/tasks/12-09-video-export-download/research/host-entry-points.md`, `output-runtime.md`, `entry-runtime.md`). They apply to any host-side UI addition or user-file output.

**Host UI.** The 3.20.4 overflow menu is built from server data inside private `MenuService` methods, so never rewrite that list. Add a module-owned view next to a stable host id and keep every failure silent: when the id, icon resource, parent container or identity accessor is missing, do not inject anything. Locate views by resource name (`getIdentifier`) inside `decorView`, tag them for idempotence, and never inject outside the verified activity and host version.

A toolbar action must mirror its native neighbour instead of inventing metrics: insert before `toolbar_action_overflow` so overflow stays the rightmost item, and copy the neighbour's `LayoutParams` (size, weight, gravity, margins), background (`constantState.newDrawable().mutate()`, preserving the pressed state), `imageTintList`, `scaleType` and padding into an `ImageView`. Derive values from the theme only when the neighbour is unavailable; a module-vector icon at 24 dp then centres inside the native 40 dp container. Hide a module action while a host surface that covers the page is visible (for example the comment tab or panel). `isShown` alone is not enough on Android 15, where the pager keeps both pages attached: require `getGlobalVisibleRect`, and also listen for scroll changes because a pager switch can scroll without a layout pass. Remove every listener on Activity destroy and re-register it when the toolbar is rebuilt.

**Reflection against a pinned host.** Static findings can be wrong in detail even when the class name is right: the analysed `MenuService` constructor descriptor and the runtime `declaredConstructors` count disagreed (26/47 vs 27). Prefer the single constructor when the runtime reports one, fall back to the widest candidate, and validate the captured instance (activity class, repository class, accessor return types) before using it. Do not encode a parameter count as a hard gate. Kotlin metadata names are not bytecode names either: `view.a` exposes `viewReply` as field `b`, so derive field names from the DEX, validate every step by exact class name, and return an empty optional value when a step does not match rather than reading a lookalike object.

**User files.** Obtain the document through the host activity (`ACTION_CREATE_DOCUMENT`, `video/mp4`). Prefer `activityResultRegistry` when AndroidX class names survive; the international 3.20.4 host is obfuscated, so the practical path is an `onActivityResult` hook that consumes only the module's request code and passes everything else through. `MediaMuxer(FileDescriptor, MUXER_OUTPUT_MPEG_4)` can write straight to a DocumentsUI descriptor on API 26; keep a private temp file plus stream copy as the fallback and report leftovers. Treat cancel, invalid URI, unwritable descriptor and an existing-document result as distinct failures; never write a target whose creation semantics are unconfirmed.

**Long-running progress UI.** Bind progress dialogs to a process-level monitor rather than to one Activity: keep the latest snapshot with no page attached, re-attach on resume, and detach on `onActivityStopped` (not `onActivityDestroyed`, where the host window is already torn down and dismissing logs `WindowLeaked`). Closing a dialog must remove its own page reference; never rely on an external callback to avoid retaining a destroyed Activity. Scope late progress by a job id so a previous job's worker cannot overwrite the next job's dialog.

A modal progress dialog also needs an explicit background path: detach and close it without setting the cancel flag, make Back and outside-tap take that path, and keep cancellation on a separate explicit button. If a notification is allowed, post it under the host identity and check `areNotificationsEnabled()`, the channel's importance (not just the app switch) and `POST_NOTIFICATIONS` on Android 13+; use a module-rendered bitmap `Icon` rather than borrowing a host resource id, and an immutable `PendingIntent` that returns to the task's video. Cancel the ongoing notification when a dialog re-attaches, when the job finishes, and when a leftover record is recovered after process death.

**Signed media addresses.** A player-reply media address (for example a DASH `base_url` with `mid`/`buvid`/`platform` parameters) is bound to the host client and is rejected by the CDN for an independent HTTP client, even on the same device and network: the observed reply address returned a 302 to a CDN mirror and then 403, while the anonymous public `playurl` response for the same part downloaded normally. Treat a host-reply address as the first attempt only, keep a validated public fallback, and never report the quality named in the reply when the bytes came from another source: carry the chosen representation's quality id through the result and state it in the completion message.

**Diagnostic logs.** The Vector framework persists only whitelisted tags such as `VectorContext`; the module's usual `mikufans` tag and `android.util.Log` calls do not appear in its log view. During device investigation log through the whitelisted tag with a fixed prefix, and remove that instrumentation before committing. Absence of a log is not evidence that a hook did not run.

**JVM stub checks.** The hako image is the only place with a usable `javac` in this project; run standalone stub harnesses through `./hako bash -c '...'` against the cached libxposed API jar instead of assuming a host JDK.
