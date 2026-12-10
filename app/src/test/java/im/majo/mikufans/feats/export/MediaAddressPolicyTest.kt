package im.majo.mikufans.feats.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaAddressPolicyTest {
    @Test
    fun `https addresses on an allowed host are kept`() {
        assertEquals(
            "https://upos-sz-mirrorcos.bilivideo.com/video.m4s?e=1&deadline=2",
            MediaAddressPolicy.normalize("https://upos-sz-mirrorcos.bilivideo.com/video.m4s?e=1&deadline=2"),
        )
    }

    @Test
    fun `protocol relative and plain http addresses are upgraded to https`() {
        assertEquals(
            "https://cn-hbxy-cu-v-01.bilivideo.com/video.m4s",
            MediaAddressPolicy.normalize("//cn-hbxy-cu-v-01.bilivideo.com/video.m4s"),
        )
        assertEquals(
            "https://cn-hbxy-cu-v-01.bilivideo.com/video.m4s",
            MediaAddressPolicy.normalize("http://cn-hbxy-cu-v-01.bilivideo.com/video.m4s"),
        )
        assertEquals(
            "https://cn-hbxy-cu-v-01.bilivideo.com/video.m4s",
            MediaAddressPolicy.normalize(" HTTP://cn-hbxy-cu-v-01.bilivideo.com/video.m4s "),
        )
    }

    @Test
    fun `the default port is accepted and dropped while other ports are rejected`() {
        assertEquals(
            "https://a.bilivideo.com/v.m4s",
            MediaAddressPolicy.normalize("https://a.bilivideo.com:443/v.m4s"),
        )
        assertNull(MediaAddressPolicy.normalize("https://a.bilivideo.com:8443/v.m4s"))
    }

    @Test
    fun `hosts outside the media whitelist are rejected`() {
        assertNull(MediaAddressPolicy.normalize("https://example.org/v.m4s"))
        assertNull(MediaAddressPolicy.normalize("https://bilivideo.com.example.org/v.m4s"))
        assertNull(MediaAddressPolicy.normalize("https://evilbilivideo.com/v.m4s"))
        assertNull(MediaAddressPolicy.normalize("https://bilivideo.com./v.m4s"))
        assertNull(MediaAddressPolicy.normalize("https://127.0.0.1/v.m4s"))
        assertTrue(MediaAddressPolicy.normalize("https://biliapi.net/v.m4s") != null)
        assertTrue(MediaAddressPolicy.normalize("https://m.bilivideo.cn/v.m4s") != null)
    }

    @Test
    fun `user info, fragments and other schemes are rejected or stripped`() {
        assertNull(MediaAddressPolicy.normalize("https://user:pass@a.bilivideo.com/v.m4s"))
        assertNull(MediaAddressPolicy.normalize("ftp://a.bilivideo.com/v.m4s"))
        assertNull(MediaAddressPolicy.normalize("file:///data/local/tmp/v.m4s"))
        assertNull(MediaAddressPolicy.normalize("javascript:alert(1)"))
        assertEquals(
            "https://a.bilivideo.com/v.m4s?e=1",
            MediaAddressPolicy.normalize("https://a.bilivideo.com/v.m4s?e=1#frag"),
        )
    }

    @Test
    fun `deceptive authorities cannot borrow an allowed suffix`() {
        // The allowed name appears before the real authority or as a label prefix.
        assertNull(MediaAddressPolicy.normalize("https://evil.com@bilivideo.com/v.m4s"))
        assertNull(MediaAddressPolicy.normalize("https://bilivideo.com:443@evil.com/v.m4s"))
        assertNull(MediaAddressPolicy.normalize("https://bilivideo.com.evil/v.m4s"))
        assertNull(MediaAddressPolicy.normalize("//EVIL.com/v.m4s"))
        assertNull(MediaAddressPolicy.normalize("https://[::1]/v.m4s"))
        assertNull(MediaAddressPolicy.normalize("https://evil.com\\@bilivideo.com/v.m4s"))
        assertNull(MediaAddressPolicy.normalize("https://a.bilivideo.com:8080/v.m4s"))
        assertNull(MediaAddressPolicy.normalize("https://a.bilivideo.com../v.m4s"))
        assertNull(MediaAddressPolicy.normalize("https://a.bilivideo.com./v.m4s/../x"))
        assertEquals(
            "https://a.bilivideo.com/V.m4s",
            MediaAddressPolicy.normalize("HTTPS://A.BILIVIDEO.COM/V.m4s"),
        )
    }

    @Test
    fun `empty, control and oversized values are rejected`() {
        assertNull(MediaAddressPolicy.normalize(null))
        assertNull(MediaAddressPolicy.normalize(""))
        assertNull(MediaAddressPolicy.normalize("   "))
        assertNull(MediaAddressPolicy.normalize("https://a.bilivideo.com/v.m4s\nX"))
        assertNull(MediaAddressPolicy.normalize("https://a.bilivideo.com/" + "a".repeat(5_000)))
        assertNull(MediaAddressPolicy.normalize("https://a.bilivideo.com"))
    }

    @Test
    fun `backup addresses keep their order, drop duplicates and are bounded`() {
        val base = "https://a.bilivideo.com/v.m4s"
        val addresses = MediaAddressPolicy.normalizeAll(
            base,
            listOf(
                "//b.bilivideo.com/v.m4s",
                base,
                "https://example.org/v.m4s",
                "http://c.bilivideo.com/v.m4s",
            ),
        )

        assertEquals(
            listOf(
                "https://a.bilivideo.com/v.m4s",
                "https://b.bilivideo.com/v.m4s",
                "https://c.bilivideo.com/v.m4s",
            ),
            addresses,
        )
        assertEquals(
            MediaAddressPolicy.MAX_ADDRESSES,
            MediaAddressPolicy.normalizeAll(
                // A value that fails the policy never counts towards the limit.
                "https://a.bilivideo.com/v.m4s",
                (0 until 20).map { "https://n$it.bilivideo.com/v.m4s" },
            ).size,
        )
    }

    @Test
    fun `a redirect is accepted only when the new target is https and whitelisted`() {
        val current = "https://a.bilivideo.com/v.m4s"

        assertEquals(
            "https://b.bilivideo.com/v.m4s?e=2",
            MediaAddressPolicy.normalizeRedirect(current, "https://b.bilivideo.com/v.m4s?e=2"),
        )
        assertEquals(
            "https://a.bilivideo.com/moved/v.m4s",
            MediaAddressPolicy.normalizeRedirect(current, "/moved/v.m4s"),
        )
        assertNull(MediaAddressPolicy.normalizeRedirect(current, "https://example.org/v.m4s"))
        assertNull(MediaAddressPolicy.normalizeRedirect(current, "//example.org/v.m4s"))
        assertNull(MediaAddressPolicy.normalizeRedirect(current, null))
        assertNull(MediaAddressPolicy.normalizeRedirect(current, ""))
    }

    @Test
    fun `a redirect cannot escape the policy by casing, trailing dot or backslash`() {
        val current = "https://a.bilivideo.com/v.m4s"

        assertEquals(
            "https://b.bilivideo.com/v.m4s",
            MediaAddressPolicy.normalizeRedirect(current, "HTTPS://B.BILIVIDEO.COM/v.m4s"),
        )
        assertNull(MediaAddressPolicy.normalizeRedirect(current, "https://b.bilivideo.com./v.m4s"))
        assertNull(MediaAddressPolicy.normalizeRedirect(current, "https://evil.com@b.bilivideo.com/v.m4s"))
        // A backslash-led value is not a valid URI reference at all.
        assertNull(MediaAddressPolicy.normalizeRedirect(current, "\\evil.com/v.m4s"))
        // Java resolves "///host/path" as a path on the current host; the re-validated
        // result therefore stays on the media host and never reaches the named authority.
        assertEquals(
            "https://a.bilivideo.com/evil.com/v.m4s",
            MediaAddressPolicy.normalizeRedirect(current, "///evil.com/v.m4s"),
        )
        assertEquals(
            "https://a.bilivideo.com/moved/v.m4s",
            MediaAddressPolicy.normalizeRedirect(current, "/moved/v.m4s"),
        )
    }
}
