package im.majo.mikufans.feats.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthorizedPlayurlTest {
    @Test
    fun `nav accepts only the exact official origin with HTTP 200, code 0 and a strict boolean`() {
        assertEquals(
            AuthorizedPlayurl.Nav(login = true),
            AuthorizedPlayurl.parseNav("""{"origin_ok":true,"http":200,"code":0,"login":true,"extra":"ignored"}"""),
        )
        assertEquals(
            AuthorizedPlayurl.Nav(login = false),
            AuthorizedPlayurl.parseNav("""{"origin_ok":true,"http":200,"code":0,"login":false}"""),
        )
        assertNull(AuthorizedPlayurl.parseNav("""{"origin_ok":false,"http":200,"code":0,"login":true}"""))
        assertNull(AuthorizedPlayurl.parseNav("""{"origin_ok":true,"http":200,"code":0,"login":"true"}"""))
        assertNull(AuthorizedPlayurl.parseNav("""{"origin_ok":true,"http":200,"code":0,"login":1}"""))
        assertNull(AuthorizedPlayurl.parseNav("""{"origin_ok":true,"http":200,"code":-101,"login":true}"""))
        assertNull(AuthorizedPlayurl.parseNav("""{"origin_ok":true,"http":200,"code":null,"login":true}"""))
        assertNull(AuthorizedPlayurl.parseNav("""{"origin_ok":true,"http":401,"code":0,"login":true}"""))
        assertNull(AuthorizedPlayurl.parseNav("""{"http":200,"code":0,"login":true}"""))
        assertNull(AuthorizedPlayurl.parseNav("""{"origin_ok":true,"code":0,"login":true}"""))
        assertNull(AuthorizedPlayurl.parseNav("""{"origin_ok":true,"http":200,"login":true}"""))
    }

    @Test
    fun `playurl selects the highest usable H264 video and AAC audio`() {
        val json = """
            {"origin_ok":true,"http":200,"code":0,"is_preview":false,"drm_tech_type":0,
             "dash":{
               "video":[
                 {"id":32,"codecid":7,"bandwidth":900000,"baseUrl":"https://a.bilivideo.com/v32.m4s","backupUrl":[]},
                 {"id":80,"codecid":7,"bandwidth":3000000,"baseUrl":"https://a.bilivideo.com/v80.m4s","backupUrl":[]},
                 {"id":120,"codecid":12,"bandwidth":8000000,"baseUrl":"https://a.bilivideo.com/v120.m4s","backupUrl":[]},
                 {"id":112,"codecid":7,"bandwidth":5000000,"baseUrl":"https://evil.example.org/v112.m4s","backupUrl":[]}
               ],
               "audio":[
                 {"id":30216,"codecid":0,"bandwidth":64000,"baseUrl":"https://a.bilivideo.com/a64.m4s","backupUrl":[]},
                 {"id":30280,"codecid":0,"bandwidth":192000,"baseUrl":"https://a.bilivideo.com/a192.m4s","backupUrl":[]}
               ]},
             "unexpected":"ignored"}
        """.trimIndent()
        val parsed = AuthorizedPlayurl.parsePlayurl(json)!!

        assertFalse(parsed.isPreview)
        assertEquals(0, parsed.drmTechType)
        assertEquals(4, parsed.videos.size)
        assertEquals(2, parsed.audios.size)

        val selection = DashSelection.select(parsed.videos, parsed.audios, preferredQuality = null)
        assertTrue(selection is MediaSelection.Selected)
        val selected = selection as MediaSelection.Selected
        assertEquals(80, selected.qualityId)
        assertEquals(80, selected.video.id)
        assertEquals(listOf("https://a.bilivideo.com/v80.m4s"), selected.video.addresses)
        assertEquals(30280, selected.audio.id)
    }

    @Test
    fun `normal responses with missing or numeric-zero markers are not rejected`() {
        val parsed = AuthorizedPlayurl.parsePlayurl(
            """{"origin_ok":true,"http":200,"code":0,"dash":{"video":[],"audio":[]}}""",
        )!!
        assertFalse(parsed.isPreview)
        assertEquals(0, parsed.drmTechType)

        val numericZero = AuthorizedPlayurl.parsePlayurl(
            """{"origin_ok":true,"http":200,"code":0,"is_preview":0,"drm_tech_type":0,
               "dash":{"video":[],"audio":[]}}""",
        )!!
        assertFalse(numericZero.isPreview)
        assertEquals(0, numericZero.drmTechType)
    }

    @Test
    fun `preview and DRM flags win over empty or malformed DASH`() {
        val preview = AuthorizedPlayurl.parsePlayurl(
            """{"origin_ok":true,"http":200,"code":0,"is_preview":true,"dash":"missing"}""",
        )!!
        assertTrue(preview.isPreview)
        assertTrue(preview.videos.isEmpty() && preview.audios.isEmpty())

        val numericPreview = AuthorizedPlayurl.parsePlayurl(
            """{"origin_ok":true,"http":200,"code":0,"is_preview":1}""",
        )!!
        assertTrue(numericPreview.isPreview)

        val drm = AuthorizedPlayurl.parsePlayurl(
            """{"origin_ok":true,"http":200,"code":0,"is_preview":false,"drm_tech_type":3}""",
        )!!
        assertEquals(3, drm.drmTechType)

        val unknownMarker = AuthorizedPlayurl.parsePlayurl(
            """{"origin_ok":true,"http":200,"code":0,"is_preview":"maybe"}""",
        )!!
        assertTrue(unknownMarker.isPreview)

        val nullMarker = AuthorizedPlayurl.parsePlayurl(
            """{"origin_ok":true,"http":200,"code":0,"is_preview":null,"dash":"missing"}""",
        )!!
        assertTrue(nullMarker.isPreview)

        val unknownDrm = AuthorizedPlayurl.parsePlayurl(
            """{"origin_ok":true,"http":200,"code":0,"drm_tech_type":"3"}""",
        )!!
        assertEquals(-1, unknownDrm.drmTechType)

        val nullDrm = AuthorizedPlayurl.parsePlayurl(
            """{"origin_ok":true,"http":200,"code":0,"drm_tech_type":null}""",
        )!!
        assertEquals(-1, nullDrm.drmTechType)
    }

    @Test
    fun `playurl rejects non-official, non-200 or nonzero responses and oversized bodies`() {
        assertNull(AuthorizedPlayurl.parsePlayurl("""{"origin_ok":false,"http":200,"code":0}"""))
        assertNull(AuthorizedPlayurl.parsePlayurl("""{"origin_ok":true,"http":-1,"code":null}"""))
        assertNull(AuthorizedPlayurl.parsePlayurl("""{"origin_ok":true,"http":200,"code":-404}"""))
        assertNull(AuthorizedPlayurl.parsePlayurl("""{"origin_ok":true,"http":200,"code":0}"""))
        assertNull(AuthorizedPlayurl.parsePlayurl("{"))
        assertNull(AuthorizedPlayurl.parsePlayurl("x".repeat(DashJson.MAX_RESPONSE_CHARS + 1)))
    }

    @Test
    fun `decodeJavascriptValue unwraps one JSON string layer only`() {
        val payload = """{"origin_ok":true,"http":200,"code":0,"login":true}"""
        val quoted = "\"" + payload.replace("\"", "\\\"") + "\""
        assertEquals(payload, AuthorizedPlayurl.decodeJavascriptValue(quoted))
        assertNull(AuthorizedPlayurl.decodeJavascriptValue("null"))
        assertNull(AuthorizedPlayurl.decodeJavascriptValue("not-json"))
        assertNull(AuthorizedPlayurl.decodeJavascriptValue(null))
    }

    @Test
    fun `scripts refuse redirects, verify current official origin and handle no credentials`() {
        val nav = AuthorizedPlayurl.navScript()
        val playurl = AuthorizedPlayurl.playurlScript(117_823_468_733_905L, 44_639_127_918L)
        val expectedUrl = AuthorizedPlayurl.PLAYURL_PATH +
            "?avid=117823468733905&cid=44639127918&qn=64&fnval=16&fourk=1"

        assertTrue(nav.contains("fetch('" + AuthorizedPlayurl.NAV_PATH + "'"))
        assertTrue(playurl.contains("fetch('" + expectedUrl + "'"))
        assertTrue(nav.contains("redirect:'error'"))
        assertTrue(playurl.contains("redirect:'error'"))
        assertTrue(nav.contains("r.url==='" + AuthorizedPlayurl.NAV_PATH + "'"))
        assertTrue(playurl.contains("r.url==='" + expectedUrl + "'"))
        assertTrue(nav.contains("credentials:'include'"))
        assertTrue(playurl.contains("credentials:'include'"))
        assertTrue(nav.contains("location.origin!=='https://www.bilibili.com'"))
        assertTrue(playurl.contains("location.origin!=='https://www.bilibili.com'"))
        assertTrue(nav.contains("code===0"))
        assertTrue(nav.contains("isLogin===true"))
        assertTrue(playurl.contains("code!==0"))
        assertTrue(playurl.indexOf("is_preview") < playurl.indexOf("function pack"))
        assertTrue(playurl.contains("flag(d.is_preview)"))
        assertTrue(playurl.contains("drm(d.drm_tech_type)"))
        assertTrue(nav.contains(AuthorizedPlayurl.readScript()))
        assertTrue(playurl.contains(AuthorizedPlayurl.readScript()))
        assertFalse(nav.contains("cookie"))
        assertFalse(playurl.contains("cookie"))
        assertFalse(nav.contains("addJavascriptInterface"))
        assertFalse(playurl.contains("addJavascriptInterface"))
        assertFalse(nav.contains("http://"))
        assertFalse(playurl.contains("http://"))
    }
}
