package im.majo.mikufans.feats.hook

import com.bilibili.playerbizcommonv2.widget.seek.v3.PlayerSeekWidget3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.danmaku.biliplayerv2.h
import tv.danmaku.biliplayerv2.service.Video
import tv.danmaku.biliplayerv2.service.c0
import tv.danmaku.biliplayerv2.service.f0

class SkipVideoAdInternational3204Test {
    private val player = requireNotNull(SkipVideoAdInternational3204.resolve(javaClass.classLoader!!))
    private val core = TestCore()
    private val director = TestDirector(Video.b(170001, 279786))
    private val context = TestContext(core, director)
    private val widget = PlayerSeekWidget3(context)

    @Test
    fun resolvesCurrentVideoAndSeeksTheBoundController() {
        val snapshot = requireNotNull(player.snapshot(widget))
        assertEquals("BV17x411w7KC", snapshot.identity.bvid)
        assertEquals("279786", snapshot.identity.cid)
        assertSame(core, snapshot.controller)
        core.position = 1200
        assertEquals(1200L, player.currentPosition(core))
        assertTrue(player.seek(core, 12345))
        assertEquals(12345, core.position)
    }

    @Test
    fun readsTheCurrentPartAfterVideoChanges() {
        val first = requireNotNull(player.snapshot(widget)).identity
        director.params = Video.b(170001, 123456)
        val second = requireNotNull(player.snapshot(widget)).identity
        assertEquals(first.bvid, second.bvid)
        assertEquals("123456", second.cid)
        assertFalse(first.key == second.key)
    }

    @Test
    fun failsClosedForMissingOrInvalidPlayerData() {
        assertNull(SkipVideoAdInternational3204.resolve(object : ClassLoader(null) {}))
        widget.bind(null)
        assertNull(player.snapshot(widget))
        widget.bind(context)
        context.core = null
        assertNull(player.snapshot(widget))
        context.core = core
        context.director = null
        assertNull(player.snapshot(widget))
        context.director = director
        director.videoAvailable = false
        assertNull(player.snapshot(widget))
        director.videoAvailable = true
        director.params = null
        assertNull(player.snapshot(widget))
        director.params = Video.b(170001, 0)
        assertNull(player.snapshot(widget))
        director.params = Video.b(0, 279786)
        assertNull(player.snapshot(widget))
        assertNull(player.currentPosition(Any()))
        assertFalse(player.seek(core, -1))
        assertFalse(player.seek(core, Int.MAX_VALUE.toLong() + 1))
        assertFalse(player.seek(Any(), 100))
        val throwingCore = object : f0 {
            override fun getCurrentPosition(): Int = error("controlled failure")
            override fun seekTo(position: Int): Unit = error("controlled failure")
        }
        assertNull(player.currentPosition(throwingCore))
        assertFalse(player.seek(throwingCore, 100))
        assertNotNull(player.progressMethod)
    }

    @Test
    fun replayFromEndRearmsAZeroStartSegmentWithoutRearmingNormalProgress() {
        assertTrue(replayedFromStart(213_000, 0))
        assertTrue(replayedFromStart(20_000, 600))
        assertFalse(replayedFromStart(null, 0))
        assertFalse(replayedFromStart(500, 700))
        assertFalse(replayedFromStart(120_500, 119_000))
    }

    private class TestCore : f0 {
        var position = 0
        override fun getCurrentPosition(): Int = position
        override fun seekTo(position: Int) {
            this.position = position
        }
    }

    private class TestDirector(var params: Video.b?) : c0 {
        var videoAvailable = true
        override fun P(): Video.f? = if (!videoAvailable) null else object : Video.f() {
            override fun D(): Video.b? = params
        }
    }

    private class TestContext(var core: f0?, var director: c0?) : h() {
        override fun q(): f0? = core
        override fun f(): c0? = director
    }
}
