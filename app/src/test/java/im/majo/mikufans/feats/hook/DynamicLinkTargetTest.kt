package im.majo.mikufans.feats.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicLinkTargetTest {
    @Test
    fun `ordinary long press accepts non-shopping URLs and leaves internal targets alone`() {
        val url = "https://mp.weixin.qq.com/s?token=%2F+a#article"
        assertEquals(url, longPressTarget("bilibili://browser", url))
        assertEquals("custom://open/a", longPressTarget("custom://open/a", url))
        assertNull(longPressTarget("https://www.bilibili.com/video/BV1", "bilibili://video/123", "javascript:void(0)"))
    }

    @Test
    fun `long press preserves mall and short URLs without enabling short tap copying`() {
        val mall = "bilibili://mall/shop/12"
        val short = "https://B23.tv/abc?x=%26+%2F#detail"
        assertEquals(short, longPressTarget(mall, short))
        assertEquals(mall, commentGoodsUrl(mall, null, null))
        assertFalse(copyDynamicExternalLinkIfEligible(short, true) { error("unexpected copy") })
        assertNull(longPressTarget("bilibili://mallother/1", "https://space.bilibili.com/1"))
    }

    @Test
    fun `comment goods prefer a portable external target and preserve encoding`() {
        val url = "https://item.jd.com/1?x=%26+%2F#detail"
        assertEquals(url, commentGoodsUrl("jd://item", url, "https://b23.tv/abc"))
        assertEquals(url, commentGoodsUrl(url, null, null))
        assertEquals("https://b23.tv/abc", commentGoodsUrl(null, "", "https://b23.tv/abc"))
        assertNull(commentGoodsUrl("javascript:void(0)", "https://", "【淘】"))
    }

    @Test
    fun `Bilibili addresses and routes retain their original navigation`() {
        val targets = listOf(
            "bilibili://following/detail/123",
            "BILIBILI://space/123",
            "https://www.bilibili.com/video/BV1xx411c7mD?p=2",
            "//manga.bilibili.com/detail?foo=bar",
            "https://WWW.BILIBILI.COM.:443/video/1",
            "https://WWW.BILIBILI.COM。/video/1",
            "https://bilibili.tv/en/video/1",
            "https://b23.tv/abc",
            "https://B23.TV．/abc",
            "https://bili2233.cn/abc",
            "https://bili22.cn/abc",
            "https://bili23.cn/abc",
            "https://bili33.cn/abc",
            "abiliav:123",
            "bilibili.oauth://main",
            "https://bilibili.cn/video/1",
            "https://www.bilibili.cn/video/1",
            "https://m.acg.tv/video/1",
            "https://bilibili.kankanews.com/video/1",
            "https://bilibili.smgbb.cn/video/1",
            "https://bilibili.cn/%76ideo/1",
        )
        targets.forEach { assertEquals(it, DynamicLinkTarget.BILIBILI, classifyDynamicLink(it)) }
    }

    @Test
    fun `third party addresses include spoofed hostnames and non web links`() {
        val targets = listOf(
            "https://s.click.taobao.com/t?e=a%2Bb%26c%3Dd#details",
            "https://union-click.jd.com/jdc?p=abc%2Fdef",
            "//example.org/path?x=1#part",
            "https://bilibili.com.example.org/path",
            "https://notbilibili.com/path",
            "https://b23.tv.example.org/path",
            "https://bili22.cn.example.org/abc",
            "https://bili23.cn.example.org/abc",
            "https://bili33.cn.example.org/abc",
            "https://sub.bili22.cn/abc",
            "https://bilibili.cn.example.org/video/1",
            "https://m.acg.tv.example.org/video/1",
            "https://bilibili.kankanews.com.example.org/video/1",
            "https://bilibili.smgbb.cn.example.org/video/1",
            "https://bilibili.cn/article/1",
            "https://www.bilibili.cn/videos/1",
            "https://m.acg.tv/video",
            "https://bilibili.kankanews.com/article/1",
            "https://bilibili.smgbb.cn/article/1",
            "https://bilibili.com@other.example/path",
            "https://other.example/path?next=https%3A%2F%2Fbilibili.com",
            "https://例子.中国/商品?关键词=%E5%A5%BD",
            "https://[2001:db8::1]:8443/path",
            "https://bilibili.com。example.org/path",
            "https://bilibili.com。example.org。/path",
            "https://b23.tv．example.org｡/path",
            "https://i0.hdslb.com/image.png",
            "https://biligame.com/game",
            "https://biliapi.net/api",
            "ftp://downloads.example.org/archive",
            "mailto:user@example.org",
            "tel:+123456789",
            "otherapp://product.example.org/item?id=5",
            "otherapp://www.bilibili.com/path",
            "billingapp://example.org/pay",
            "bilibili.oauth.example://main",
            "bilibili.oauthx://main",
        )
        targets.forEach { assertEquals(it, DynamicLinkTarget.EXTERNAL, classifyDynamicLink(it)) }
    }

    @Test
    fun `invalid or ambiguous targets are left to the host`() {
        val targets = listOf(
            null,
            "",
            "relative/path",
            "https://",
            "https://example.org/%ZZ",
            "https://example.org/a b",
            "https://bilibili.com:invalid/path",
            "https://example.org:99999/path",
            "https://example.org:/path",
            "https://bilibili.com。。/path",
            "https://bilibili。。com/path",
            "https://.bilibili.com/path",
            "javascript:alert(1)",
            "content://some.provider/item",
            "bilibiliapp://space/123",
        )
        targets.forEach { assertEquals(it, DynamicLinkTarget.UNKNOWN, classifyDynamicLink(it)) }
    }

    @Test
    fun `Android wrappers classify the actual destination instead of the package`() {
        val external = listOf(
            "intent://example.org/item?a=x%2By%26z%3D1#Intent;scheme=https;end",
            "intent://www.bilibili.com/path#Intent;scheme=otherapp;end",
            "intent://example.org/path#Intent;scheme=https;package=com.bilibili.app.in;S.browser_fallback_url=https%3A%2F%2Fb23.tv%2Fa;end",
            "intent://bilibili.cn/article/1#Intent;scheme=https;end",
            "android-app://org.example/https/example.org/path?x=%2F#part",
            "android-app://com.bilibili.app.in/https/example.org/path?ref=1",
            "android-app://org.example/otherapp/www.bilibili.com/path",
        )
        val internal = listOf(
            "intent://www.bilibili.com/video/1#Intent;scheme=https;end",
            "intent://b23.tv/abc#Intent;scheme=https;package=org.example;end",
            "intent://following/detail/123#Intent;scheme=bilibili;end",
            "intent://bilibili.cn/video/1#Intent;scheme=https;end",
            "intent:123#Intent;scheme=abiliav;end",
            "intent://main#Intent;scheme=bilibili.oauth;end",
            "android-app://org.example/https/www.bilibili.com/video/1?x=1",
            "android-app://org.example/bilibili/following/detail/123",
            "android-app://org.example/https/m.acg.tv/video/1",
        )
        external.forEach { assertEquals(it, DynamicLinkTarget.EXTERNAL, classifyDynamicLink(it)) }
        internal.forEach { assertEquals(it, DynamicLinkTarget.BILIBILI, classifyDynamicLink(it)) }

        external.forEach { raw ->
            var copied: String? = null
            assertTrue(raw, copyDynamicExternalLinkIfEligible(raw, true) { copied = it })
            assertEquals(raw, copied)
        }
        internal.forEach { raw ->
            assertFalse(raw, copyDynamicExternalLinkIfEligible(raw, true) { error("internal") })
        }
    }

    @Test
    fun `Android wrappers with uncertain destinations fall back to host handling`() {
        val targets = listOf(
            "intent://example.org/#Intent;end",
            "intent://example.org/#Intent;scheme=https",
            "intent://example.org/#Intent;scheme=https;scheme=bilibili;end",
            "intent://example.org/#Intent;scheme=https;SEL;scheme=bilibili;end",
            "intent://example.org/#Intent;scheme=https;bad=1;end",
            "intent://example.org/#Intent;scheme=%68ttps;end",
            "intent://example.org/#Intent;scheme=https;package=;end",
            "intent://example.org/#Intent;scheme=intent;end",
            "android-app://org.example",
            "android-app://org.example/https",
            "android-app://org.example/https/example.org",
            "android-app://org.example/https/example.org/path#Intent;scheme=bilibili;end",
            "android-app://org.example/https/example.org/path#Intent;SEL;end",
            "android-app://org.example/https/example.org/path#Intent;scheme=https;scheme=bilibili;end",
            "android-app://org.example/https/bilibili.com:invalid/path",
        )
        targets.forEach { raw ->
            assertEquals(raw, DynamicLinkTarget.UNKNOWN, classifyDynamicLink(raw))
            assertFalse(raw, copyDynamicExternalLinkIfEligible(raw, true) { error("ambiguous") })
        }
    }

    @Test
    fun `eligible copies preserve original bytes and consume only on success`() {
        val raw = "https://example.org/p?a=x%2By%26z%3D1&b=%2F#part%20one"
        var copied: String? = null
        assertTrue(copyDynamicExternalLinkIfEligible(raw, true) { copied = it })
        assertEquals(raw, copied)

        assertFalse(copyDynamicExternalLinkIfEligible(raw, false) { error("disabled") })
        assertFalse(copyDynamicExternalLinkIfEligible("https://b23.tv/a", true) { error("internal") })
        assertFalse(copyDynamicExternalLinkIfEligible("not a link", true) { error("invalid") })
        assertFalse(copyDynamicExternalLinkIfEligible(raw, true) { throw SecurityException("copy failed") })
    }

    @Test
    fun `goods links use the goods target for classification and exact copy`() {
        val goodsUrl = "https://shop.example/item?promo=a%2Bb%26c%3D1#details"
        var descriptionRead = false
        val selected = readDynamicLinkTarget(
            nodeType = 6,
            readDescriptionUri = {
                descriptionRead = true
                "https://www.bilibili.com/video/1"
            },
            readGoods = { FakeGoods(goodsUrl) },
            readGoodsUri = { it.jumpUrl },
        )
        var copied: String? = null
        assertTrue(copyDynamicExternalLinkIfEligible(selected, true) { copied = it })
        assertEquals(goodsUrl, copied)
        assertFalse(descriptionRead)

        val internalGoods = readDynamicLinkTarget(
            nodeType = 6,
            readDescriptionUri = { "https://shop.example/other" },
            readGoods = { FakeGoods("https://www.bilibili.com/video/1") },
            readGoodsUri = { it.jumpUrl },
        )
        assertFalse(copyDynamicExternalLinkIfEligible(internalGoods, true) { error("internal goods") })
    }

    @Test
    fun `goods links do not guess a description target when the goods target is unavailable`() {
        val unavailable = listOf(null, "", "https://shop.example/%ZZ")
        unavailable.forEach { goodsUrl ->
            var descriptionRead = false
            val selected = readDynamicLinkTarget(
                nodeType = 6,
                readDescriptionUri = {
                    descriptionRead = true
                    "https://shop.example/wrong"
                },
                readGoods = { FakeGoods(goodsUrl) },
                readGoodsUri = { it.jumpUrl },
            )
            assertFalse(copyDynamicExternalLinkIfEligible(selected, true) { error("unavailable") })
            assertFalse(descriptionRead)
        }

        val goodsReadFailure = readDynamicLinkTarget<FakeGoods>(
            nodeType = 6,
            readDescriptionUri = { "https://shop.example/wrong" },
            readGoods = { throw IllegalAccessException("goods") },
            readGoodsUri = { it.jumpUrl },
        )
        assertNull(goodsReadFailure)

        val goodsUriFailure = readDynamicLinkTarget(
            nodeType = 6,
            readDescriptionUri = { "https://shop.example/wrong" },
            readGoods = { FakeGoods("https://shop.example/item") },
            readGoodsUri = { throw IllegalAccessException("jump URL") },
        )
        assertNull(goodsUriFailure)
    }

    @Test
    fun `missing goods or a non goods node uses the description target`() {
        val raw = "https://example.org/path?x=a%2Bb#part"
        val noGoods = readDynamicLinkTarget<FakeGoods>(
            nodeType = 6,
            readDescriptionUri = { raw },
            readGoods = { null },
            readGoodsUri = { error("goods is null") },
        )
        var copied: String? = null
        assertTrue(copyDynamicExternalLinkIfEligible(noGoods, true) { copied = it })
        assertEquals(raw, copied)

        val ordinary = readDynamicLinkTarget<FakeGoods>(
            nodeType = 13,
            readDescriptionUri = { raw },
            readGoods = { error("non goods nodes must not read goods") },
            readGoodsUri = { error("non goods nodes must not read goods") },
        )
        assertEquals(raw, ordinary)

        val unavailable = readDynamicLinkTarget<FakeGoods>(
            nodeType = 13,
            readDescriptionUri = { throw IllegalAccessException("description URI") },
            readGoods = { error("non goods nodes must not read goods") },
            readGoodsUri = { error("non goods nodes must not read goods") },
        )
        assertNull(unavailable)
    }

    private data class FakeGoods(val jumpUrl: String?)
}
