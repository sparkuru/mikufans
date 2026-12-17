package im.majo.mikufans.feats.hook

import android.app.Activity
import android.app.Instrumentation
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import im.majo.mikufans.SettingsBackupRegressionCases
import im.majo.mikufans.SettingsBackupLifecycleRegressionCases
import im.majo.mikufans.feats.SponsorBlockRegressionCases
import im.majo.mikufans.feats.HistoricalSponsorRegressionCases
import java.io.IOException

class ShareLinkPurifierTestRunner : Instrumentation() {
    private var group: String? = null
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        group = arguments?.getString("group")
        start()
    }

    override fun onStart() {
        val failures = mutableListOf<String>()
        val cases = when (group) {
            "goods" -> goodsCases()
            "video-api" -> videoApiCases()
            "video-api-access" -> videoApiAccessCases()
            else -> regressionCases() + goodsCases() + videoApiCases()
        }
        cases.forEach { (name, test) ->
            val failure = runCatching(test).exceptionOrNull()
            val result = if (failure == null) {
                "PASS $name"
            } else {
                "FAIL $name: ${failure.javaClass.simpleName}: ${failure.message}".also(failures::add)
            }
            sendStatus(0, Bundle().apply { putString(REPORT_KEY_STREAMRESULT, "\n$result\n") })
        }
        finish(
            if (failures.isEmpty()) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply {
                putString("result", if (failures.isEmpty()) "PASS" else "FAIL")
                putInt("tests", cases.size)
                putInt("failures", failures.size)
                putString(
                    REPORT_KEY_STREAMRESULT,
                    "\n${if (failures.isEmpty()) "PASS" else "FAIL"}: " +
                        "${cases.size - failures.size}/${cases.size} Android regression cases\n" +
                        failures.joinToString("\n"),
                )
            },
        )
    }

    private fun regressionCases(): List<Pair<String, () -> Unit>> = listOf(
        "b23 page and time override redirect parameters" to {
            val actual = ShareLinkPurifier.purifyLink(
                "https://b23.tv/example?p=2&t=37&share_source=test#marker",
                false,
            ) { request ->
                assertEquals("https://b23.tv/example", request)
                "$VIDEO?p=1&t=10&start_progress=10000&share_source=test#target"
            }
            assertVideo(actual, mapOf("p" to "2", "t" to "37", "start_progress" to "37000"))
        },
        "bili2233 progress overrides redirect time as one source" to {
            val actual = ShareLinkPurifier.purifyLink(
                "https://bili2233.cn/example?start_progress=123456#marker",
                false,
            ) { request ->
                assertEquals("https://bili2233.cn/example", request)
                "$VIDEO?p=3&t=10&start_progress=10000"
            }
            assertVideo(actual, mapOf("p" to "3", "start_progress" to "123456", "t" to "123"))
        },
        "page override preserves redirect time parameters" to {
            val actual = ShareLinkPurifier.purifyLink("https://b23.tv/example?p=4", false) {
                "$VIDEO?p=1&t=12&start_progress=12500"
            }
            assertVideo(actual, mapOf("p" to "4", "t" to "12", "start_progress" to "12500"))
        },
        "short-link time retains redirect page without stale progress" to {
            val actual = ShareLinkPurifier.purifyLink("https://b23.tv/example?t=37", false) {
                "$VIDEO?p=3&t=10&start_progress=10000"
            }
            assertVideo(actual, mapOf("p" to "3", "t" to "37", "start_progress" to "37000"))
        },
        "redirect progress supplies time when short link has no locator" to {
            val actual = ShareLinkPurifier.purifyLink("https://b23.tv/example?share_source=test", false) {
                "$VIDEO?p=3&start_progress=45678&share_source=test#marker"
            }
            assertVideo(actual, mapOf("p" to "3", "start_progress" to "45678", "t" to "45"))
        },
        "blank short-link locators retain redirect locators" to {
            val actual = ShareLinkPurifier.purifyLink("https://b23.tv/example?p=&t=%20", false) {
                "$VIDEO?p=2&t=15"
            }
            assertVideo(actual, mapOf("p" to "2", "t" to "15", "start_progress" to "15000"))
        },
        "null redirect preserves the entire original link" to {
            assertFallback { null }
        },
        "empty redirect preserves the entire original link" to {
            assertFallback { "" }
        },
        "blank redirect preserves the entire original link" to {
            assertFallback { "   " }
        },
        "resolver exception preserves the entire original link" to {
            assertFallback { throw IOException("controlled resolver failure") }
        },
        "non-HTTP redirect preserves the entire original link" to {
            assertFallback { "ftp://example.com/video" }
        },
        "another b23 redirect preserves the entire original link" to {
            assertFallback { "https://b23.tv/another" }
        },
        "another bili2233 redirect preserves the entire original link" to {
            assertFallback { "https://bili2233.cn/another" }
        },
        "ordinary Bilibili links are purified without resolution" to {
            val actual = ShareLinkPurifier.purifyLink(
                "$VIDEO?p=2&t=37&share_source=test#marker",
                false,
                ::unexpectedResolution,
            )
            assertVideo(actual, mapOf("p" to "2", "t" to "37", "start_progress" to "37000"))
        },
        "ordinary-link mode still converts resolved BV links to AV" to {
            val actual = ShareLinkPurifier.purifyLink("https://b23.tv/example?p=2", true) {
                "$VIDEO?p=1&share_source=test"
            }
            assertEquals("https://www.bilibili.com/video/av80433022?p=2&unique_k=2333", actual)
        },
        "bili2233 time reaches the international AV player without stale progress" to {
            val actual = ShareLinkPurifier.purifyLink("https://bili2233.cn/example?p=3&t=37", true) {
                "https://www.bilibili.com/video/BV1MW411H79p?p=1&start_progress=9000&share_source=test"
            }
            assertEquals("https://www.bilibili.com/video/av18994029?p=3&t=37&start_progress=37000&unique_k=2333", actual)
        },
        "derive progress only for bounded video timestamps" to {
            for (time in listOf("-1", "2147484", "9223372036854775807", "invalid")) {
                assertVideo(ShareLinkPurifier.purifyLink("$VIDEO?t=$time", false), mapOf("t" to time))
            }
            val other = "https://www.bilibili.com/read/cv123?t=37"
            assertEquals("$other&unique_k=2333", ShareLinkPurifier.purifyLink(other, false))
            val av = "https://www.bilibili.com/video/av18994029/?t=83"
            assertEquals("$av&start_progress=83000&unique_k=2333", ShareLinkPurifier.purifyLink(av, false))
        },
        "ordinary third-party links retain their query and fragment" to {
            val original = "https://example.com/item?p=2&t=37&token=public-fixture#marker"
            assertEquals(original, ShareLinkPurifier.purifyLink(original, false, ::unexpectedResolution))
        },
        "lookalike domains are not treated as Bilibili" to {
            val original = "https://bilibili.com.example.com/video?p=2&t=37#marker"
            assertEquals(original, ShareLinkPurifier.purifyLink(original, false, ::unexpectedResolution))
        },
        "third-party redirect does not acquire Bilibili locators" to {
            val destination = "https://example.com/item?id=3#marker"
            assertEquals(
                destination,
                ShareLinkPurifier.purifyLink("https://b23.tv/example?p=2&t=37", false) { destination },
            )
        },
        "share text preserves punctuation and third-party links" to {
            val original = "观看：https://b23.tv/example?p=2&t=37）。\n外链 https://example.com/item?id=3。"
            val expected = "观看：$VIDEO?p=2&t=37&start_progress=37000&unique_k=2333）。\n外链 https://example.com/item?id=3。"
            val actual = ShareLinkPurifier.purifyText(original, false) { "$VIDEO?p=1&t=10" }
            assertEquals(expected, actual)
        },
        "dynamic external copy preserves an embedded short link without resolving it" to {
            val original = "otherapp://open?next=https://b23.tv/example?p=2&share_source=test#marker"
            var redirects = 0
            val copy = OriginalCopyGuard.preserveDynamicLink {
                ShareLinkPurifier.purifyClipboardText(original, false) {
                    redirects++
                    "$VIDEO?p=1&share_source=test"
                }
            }
            assertEquals(original, copy)
            assertEquals(0, redirects)

            val ordinaryCopy = OriginalCopyGuard.allow {
                ShareLinkPurifier.purifyClipboardText(original, false) {
                    redirects++
                    "$VIDEO?p=1&share_source=test"
                }
            }
            assertEquals("otherapp://open?next=$VIDEO?p=2&unique_k=2333", ordinaryCopy)
            assertEquals(1, redirects)
        },
        "external intent wrapper agrees with Android and preserves its original" to {
            assertAndroidUriAgreement(
                "intent://example.org/item?a=x%2By%26z%3D1#Intent;scheme=https;" +
                    "package=com.bilibili.app.in;S.browser_fallback_url=https%3A%2F%2Fb23.tv%2Fa;end",
                DynamicLinkTarget.EXTERNAL,
            )
        },
        "Bilibili intent wrapper agrees with Android" to {
            assertAndroidUriAgreement(
                "intent://www.bilibili.com/video/1#Intent;scheme=https;package=org.example;end",
                DynamicLinkTarget.BILIBILI,
            )
        },
        "external android-app wrapper agrees with Android and preserves its original" to {
            assertAndroidUriAgreement(
                "android-app://com.bilibili.app.in/https/example.org/item?a=x%2By%26z%3D1#marker",
                DynamicLinkTarget.EXTERNAL,
            )
        },
        "Bilibili android-app wrapper agrees with Android" to {
            assertAndroidUriAgreement(
                "android-app://org.example/https/www.bilibili.com/video/1?p=2",
                DynamicLinkTarget.BILIBILI,
            )
        },
        "failed share text preserves the original link and punctuation" to {
            val original = "观看：https://bili2233.cn/example?p=2&t=37#marker）。"
            assertEquals(original, ShareLinkPurifier.purifyText(original, false) { null })
        },
        "paid emoticon panel request boundaries" to {
            check(isPaidEmoticonPanelRequest("https://api.bilibili.com/x/emote/user/panel?business=reply", "GET"))
            check(!isPaidEmoticonPanelRequest("https://api.bilibili.com.example/x/emote/user/panel", "GET"))
            check(!isPaidEmoticonPanelRequest("https://api.bilibili.com/x/emote/user/panel", "POST"))
        },
        "paid emoticon identity preserves unrelated parameters" to {
            val values = hashMapOf(
                "mobi_app" to "original",
                "appkey" to "original-key",
                "access_key" to "test-token",
                "build" to "original-build",
            )
            check(applyPaidEmoticonIdentity(values, "compatible-key"))
            check(values["mobi_app"] == "android" && values["appkey"] == "compatible-key")
            check(values["access_key"] == "test-token" && values["build"] == "original-build")
        },
        "guest or unsupported parameter map remains unchanged" to {
            val guest = hashMapOf("mobi_app" to "original", "appkey" to "original-key")
            check(!applyPaidEmoticonIdentity(guest, "compatible-key"))
            check(guest["mobi_app"] == "original" && guest["appkey"] == "original-key")
            val other = linkedMapOf("mobi_app" to "original", "appkey" to "original-key", "access_key" to "test")
            check(!applyPaidEmoticonIdentity(other, "compatible-key"))
        },
        "nested request scope restores after failure" to {
            val scope = PaidEmoticonRequestScope()
            scope.withValue(true) {
                check(scope.isActive())
                var masked = false
                val failure = runCatching {
                    scope.withValue(false) {
                        masked = !scope.isActive()
                        throw IllegalArgumentException("fixture")
                    }
                }.exceptionOrNull()
                check(masked && failure is IllegalArgumentException)
                check(scope.isActive())
            }
            check(!scope.isActive())
        },
        "relation route copies the original intent and preserves its contents" to {
            val uri = Uri.parse("https://space.bilibili.com/h5/follow?mid=fixture&type=fans#section")
            val original = Intent().apply {
                setDataAndType(uri, "text/html")
                component = ComponentName(RELATION_HOST_PACKAGE, RELATION_WEB_ACTIVITY)
                addCategory("fixture.category")
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("fixture", "kept")
                clipData = ClipData.newPlainText("fixture", "kept")
            }
            var checks = 0
            val redirected = routeRelationIntent(original) { checks++; true }
            check(redirected !== original)
            assertEquals(1, checks)
            assertEquals(ComponentName(RELATION_HOST_PACKAGE, RELATION_MAIN_WEB_ACTIVITY), redirected.component)
            assertEquals(ComponentName(RELATION_HOST_PACKAGE, RELATION_WEB_ACTIVITY), original.component)
            assertEquals(original.action, redirected.action)
            assertEquals(original.data, redirected.data)
            assertEquals(original.type, redirected.type)
            assertEquals(original.flags, redirected.flags)
            assertEquals(original.categories, redirected.categories)
            assertEquals("kept", redirected.getStringExtra("fixture"))
            assertEquals(original.clipData?.getItemAt(0)?.text, redirected.clipData?.getItemAt(0)?.text)
        },
        "relation route preserves the original intent when the target is unavailable or unrelated" to {
            val original = Intent().apply {
                data = Uri.parse("https://space.bilibili.com/h5/follow?type=follow")
                component = ComponentName(RELATION_HOST_PACKAGE, RELATION_WEB_ACTIVITY)
                putExtra("fixture", "kept")
            }
            check(routeRelationIntent(original) { false } === original)
            assertEquals(ComponentName(RELATION_HOST_PACKAGE, RELATION_WEB_ACTIVITY), original.component)
            assertEquals("kept", original.getStringExtra("fixture"))

            val other = Intent(original).apply { data = Uri.parse("https://space.bilibili.com/other") }
            var checked = false
            check(routeRelationIntent(other) { checked = true; true } === other)
            check(!checked)
            val otherPackage = Intent(original).apply { setPackage("com.example") }
            check(routeRelationIntent(otherPackage) { error("unrelated package") } === otherPackage)
            val selector = Intent(original).apply { selector = Intent("fixture.selector") }
            check(routeRelationIntent(selector) { error("selector") } === selector)
            check(runCatching { routeRelationIntent(original) { error("fixture") } }.isFailure)
            assertEquals(ComponentName(RELATION_HOST_PACKAGE, RELATION_WEB_ACTIVITY), original.component)
        },
    ) + RelationWebLayoutRegressionCases.cases(this) +
        SponsorBlockRegressionCases.cases() + HistoricalSponsorRegressionCases.cases() +
        SettingsBackupRegressionCases.cases(targetContext) + SettingsBackupLifecycleRegressionCases.cases(this)

    private fun assertAndroidUriAgreement(original: String, expected: DynamicLinkTarget) {
        val data = Intent.parseUri(original, 0).data?.toString()
            ?: throw AssertionError("Android did not reconstruct a data URI")
        assertEquals(expected, classifyDynamicLink(data))
        assertEquals(expected, classifyDynamicLink(original))
        var copied: String? = null
        val consumed = copyDynamicExternalLinkIfEligible(original, true) { link ->
            copied = OriginalCopyGuard.preserveDynamicLink {
                ShareLinkPurifier.purifyClipboardText(link, false, ::unexpectedResolution)
            }
        }
        assertEquals(expected == DynamicLinkTarget.EXTERNAL, consumed)
        assertEquals(if (consumed) original else null, copied)
    }

    private fun assertFallback(redirect: (String) -> String?) {
        val original = "https://b23.tv/example?p=2&t=37&share_source=test#marker"
        assertEquals(original, ShareLinkPurifier.purifyLink(original, false, redirect))
    }

    private fun assertVideo(actual: String, locators: Map<String, String>) {
        val uri = Uri.parse(actual)
        assertEquals("https", uri.scheme)
        assertEquals("www.bilibili.com", uri.host)
        assertEquals("/video/BV1GJ411x7h7", uri.path)
        assertEquals(null, uri.fragment)
        val expected = locators + ("unique_k" to "2333")
        assertEquals(expected.keys, uri.queryParameterNames)
        expected.forEach { (key, value) ->
            assertEquals(listOf(value), uri.getQueryParameters(key))
        }
    }

    private fun unexpectedResolution(request: String): String? =
        throw AssertionError("Non-short URL unexpectedly requested resolution: $request")

    private fun assertEquals(expected: Any?, actual: Any?) {
        if (expected != actual) throw AssertionError("Expected <$expected>, actual <$actual>")
    }

    private companion object {
        private const val VIDEO = "https://www.bilibili.com/video/BV1GJ411x7h7"
    }
}
