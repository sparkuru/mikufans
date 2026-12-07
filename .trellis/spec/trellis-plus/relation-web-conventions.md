# Relationship WebView Compatibility

### Scenario: relationship-page process and layout compatibility

#### 1. Scope / trigger

Apply this contract when changing [`RelationWebHook.kt`](../../../app/src/main/java/im/majo/mikufans/feats/hook/RelationWebHook.kt), [`RelationWebCompatibility.kt`](../../../app/src/main/java/im/majo/mikufans/feats/hook/RelationWebCompatibility.kt), or [`RelationWebLayout.kt`](../../../app/src/main/java/im/majo/mikufans/feats/hook/RelationWebLayout.kt). On the observed International 3.20.4 / 8230800 host, one Android 16 device displayed its own followers in the existing main-process WebView activity while the ordinary `:web` activity showed an empty list; another device displayed the ordinary page correctly. The precise underlying server, account, or WebView difference is not established.

#### 2. Signatures

- `isSupportedRelationHost(packageName, processName, versionName, versionCode)` restricts the hook to the International 3.20.4 main process.
- `isRelationWebIntent(componentPackage, componentClass, url)` identifies the observed relation-page Intent; `routeRelationIntent(original, isMainActivityAvailable)` returns the original or a copy targeting `MWebActivityInMainProcess`.
- `installRelationLayoutCorrection(activity, log)` installs the scoped layout check; `RelationWebLayoutCorrection.apply(toolbar, content, inset)` adjusts only the proven geometry and `restoreOwned()` restores only a margin it still owns.

#### 3. Contracts

Intercept the public three-argument `Activity.startActivityForResult` entry only for the exact host package/version, explicit original `MWebActivity` component, and HTTPS `space.bilibili.com/h5/follow` URL, with no userinfo and no nonstandard port. Preserve the Intent data, extras, flags, categories, clip data and action by copying it and replacing only the component. The existing relationship page contains both following and followers, so the route covers both tabs. If matching, copying, target lookup or enabled-state checks fail, keep the original Intent. An exception raised later by Android while starting the redirected Activity is propagated; do not blindly retry an operation that might already have taken effect.

The observed main-process container added a top gap equal to the status-bar inset. Correct it only while the original Activity and its single actual WebView still identify the relation page, the known toolbar and content have the observed shared parent and safe layout parameters, and the visible gap exactly equals the positive inset. Restore only the margin value owned by this correction when its conditions stop applying; prevent repeated ineffective adjustments and release stale view references. Do not modify cookies, account settings, relationship data, arbitrary WebViews or unrelated pages, and do not log URLs, account identifiers, tokens or list entries.

#### 4. Validation and error matrix

| Condition | Required behavior |
| --- | --- |
| Exact supported host and relation Intent, main activity available | Preserve the Intent and redirect its component to the host main-process container. |
| Different version, process, component, host, scheme, path or unavailable activity | Retain the original launch. |
| Visible relation-page gap equals the status-bar inset and view/layout guards match | Remove the extra inset once; preserve the actual system status bar. |
| Different current page, unsafe layout, missing inset, multiple WebViews or view replacement | Restore only an owned adjustment or leave the host layout unchanged. |
| Framework start fails after a successful preflight | Preserve the thrown failure; do not start a second Activity speculatively. |

#### 5. Good / base / bad cases

Good: the affected device displays its own followers without the additional top gap. Base: following and an unrelated help page continue to work. Bad: rewriting unrelated WebViews, removing a margin that the hook does not own, or inferring a valid server session merely from a stored Cookie.

#### 6. Tests required

Run the focused JVM and Android regression cases, `lintDebug`, `assembleDebug`, and `assembleDebugAndroidTest`. Exercise the actual follower and following entry points and verify the foreground process, visible list and toolbar/content positions; also exercise an unrelated WebView and return from a native profile. Keep builds bounded on this host: the 2026-12-07 investigation coincided with a global out-of-memory event, and the machine had no swap. Record untested host versions, Android versions, account/privacy cases, same-WebView navigation and actual launch-failure behavior.

#### 7. Wrong vs correct

```kotlin
// Wrong: redirect every WebView or alter the user's cookie store.
// Correct: change only a matching Intent component, preserving its other fields.
val redirected = Intent(original).setComponent(targetComponent)
```
