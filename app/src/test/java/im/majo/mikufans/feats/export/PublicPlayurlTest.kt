package im.majo.mikufans.feats.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicPlayurlTest {
    @Test
    fun `restricted public answer cannot fall through to a manual track selection`() {
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.DIRECT_RESTRICTED),
            PublicPlayurl.select("""{"code":0,"data":{"is_preview":true,"dash":{}}}""", 80),
        )
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.DIRECT_RESTRICTED),
            PublicPlayurl.select("""{"code":0,"data":{"drm_tech_type":1}}""", 80),
        )
    }

    @Test
    fun `the highest bandwidth H264 video and highest bandwidth audio are selected`() {
        val selected = select(
            """
            {
              "code": 0,
              "data": {
                "dash": {
                  "video": [
                    {"id": 16, "baseUrl": "https://a.bilivideo.com/v16.m4s", "bandwidth": 300000, "codecid": 7},
                    {"id": 32, "baseUrl": "https://a.bilivideo.com/v32.m4s", "bandwidth": 900000, "codecid": 7},
                    {"id": 64, "baseUrl": "https://a.bilivideo.com/v64.m4s", "bandwidth": 2000000, "codecid": 12}
                  ],
                  "audio": [
                    {"id": 30216, "baseUrl": "https://a.bilivideo.com/a64.m4s", "bandwidth": 64000, "codecid": 0},
                    {"id": 30280, "baseUrl": "https://a.bilivideo.com/a192.m4s", "bandwidth": 192000, "codecid": 0}
                  ]
                }
              }
            }
            """,
        )

        // 720P60/HEVC (id 64) is not H.264; 480P wins over 360P.
        assertEquals(32, selected.video.id)
        assertEquals(32, selected.qualityId)
        assertEquals(30280, selected.audio.id)
        assertEquals(listOf("https://a.bilivideo.com/v32.m4s"), selected.video.addresses)
    }

    @Test
    fun `a nonzero result code is reported as rejected`() {
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.PUBLIC_SOURCE_REJECTED),
            PublicPlayurl.select("""{"code": -400, "message": "bad request"}"""),
        )
    }

    @Test
    fun `a response without dash data is unavailable`() {
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE),
            PublicPlayurl.select("""{"code": 0, "data": {}}"""),
        )
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE),
            PublicPlayurl.select("""{"code": 0}"""),
        )
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE),
            PublicPlayurl.select("""not json"""),
        )
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE),
            PublicPlayurl.select("""{"data": {"dash": {}}}"""),
        )
    }

    @Test
    fun `a response without audio or with only non H264 video is unsupported`() {
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.TRACK_UNSUPPORTED),
            PublicPlayurl.select(
                """{"code":0,"data":{"dash":{"video":[
                    {"id":32,"baseUrl":"https://a.bilivideo.com/v.m4s","bandwidth":900,"codecid":7}
                ]}}}""",
            ),
        )
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.TRACK_UNSUPPORTED),
            PublicPlayurl.select(
                """{"code":0,"data":{"dash":{"video":[
                    {"id":120,"baseUrl":"https://a.bilivideo.com/v.m4s","bandwidth":900,"codecid":12}
                ],"audio":[
                    {"id":30280,"baseUrl":"https://a.bilivideo.com/a.m4s","bandwidth":192,"codecid":0}
                ]}}}""",
            ),
        )
    }

    @Test
    fun `representations without an allowed address are never selected`() {
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.DIRECT_ADDRESS_UNAVAILABLE),
            PublicPlayurl.select(
                """{"code":0,"data":{"dash":{"video":[
                    {"id":32,"baseUrl":"https://example.org/v.m4s","bandwidth":900,"codecid":7}
                ],"audio":[
                    {"id":30280,"baseUrl":"https://example.org/a.m4s","bandwidth":192,"codecid":0}
                ]}}}""",
            ),
        )

        val selected = select(
            """
            {"code":0,"data":{"dash":{
              "video":[{"id":32,"baseUrl":"http://example.org/v.m4s","backupUrl":[
                  "https://b.bilivideo.com/backup-v.m4s"
              ],"bandwidth":900,"codecid":7}],
              "audio":[{"id":30280,"baseUrl":"https://a.bilivideo.com/a.m4s","bandwidth":192,"codecid":0}]
            }}}
            """,
        )
        assertEquals(listOf("https://b.bilivideo.com/backup-v.m4s"), selected.video.addresses)
    }

    @Test
    fun `the reported quality comes from the chosen representation not support_formats`() {
        val selected = select(
            """
            {
              "code": 0,
              "data": {
                "accept_quality": [64, 32],
                "support_formats": [{"quality": 64, "new_description": "720P"}],
                "dash": {
                  "video": [
                    {"id": 32, "baseUrl": "https://a.bilivideo.com/v32.m4s", "bandwidth": 900000, "codecid": 7}
                  ],
                  "audio": [
                    {"id": 30280, "baseUrl": "https://a.bilivideo.com/a.m4s", "bandwidth": 192000, "codecid": 0}
                  ]
                }
              }
            }
            """,
        )

        assertEquals(32, selected.qualityId)
        assertEquals("480P", DashSelection.qualityLabel(selected.qualityId))
        assertTrue(DashSelection.qualityLabel(selected.qualityId) != DashSelection.qualityLabel(64))
    }

    @Test
    fun `a failed fetch becomes the fixed rejection code`() {
        val source = PublicPlayurlMediaSource { _, _, _ ->
            PublicPlayurlResponse.Failed(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)
        }
        val task = ExportTask(
            source = ExportSource.DIRECT,
            bvid = "BV1MW411H79p",
            aid = 18_994_029L,
            cid = 30_988_039L,
            page = 0,
            partTitle = "标题",
            createdAt = 1_000L,
        )

        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE),
            source.obtain(task) { false },
        )
    }

    @Test
    fun `an oversized response is rejected before parsing`() {
        val oversized = "x".repeat(PublicPlayurl.MAX_RESPONSE_CHARS + 1)

        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE),
            PublicPlayurl.select(oversized),
        )
    }

    @Test
    fun `an excessively nested response is rejected instead of overflowing`() {
        val nested = "{\"a\":".repeat(40) + "0" + "}".repeat(40)

        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE),
            PublicPlayurl.select(nested),
        )
    }

    @Test
    fun `wrongly typed or duplicated fields are unavailable, not guessed`() {
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE),
            PublicPlayurl.select("""{"code":0,"data":{"dash":{"video":"nope","audio":[]}}}"""),
        )
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE),
            PublicPlayurl.select("""{"code":"0","data":{"dash":{}}}"""),
        )
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE),
            PublicPlayurl.select("""{"code":0,"data":{"dash":{"video":[],"audio":[]}},"code":0}"""),
        )
    }

    private fun select(json: String): MediaSelection.Selected {
        val selection = PublicPlayurl.select(json)
        assertTrue("expected a selection, got $selection", selection is MediaSelection.Selected)
        return selection as MediaSelection.Selected
    }
}
