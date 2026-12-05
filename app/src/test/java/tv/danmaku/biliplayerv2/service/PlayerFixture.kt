package tv.danmaku.biliplayerv2.service

interface f0 {
    fun getCurrentPosition(): Int
    fun seekTo(position: Int)
}

interface z {
    fun P(): Video.f?
}

interface c0 : z

class Video {
    abstract class f {
        abstract fun D(): b?
    }

    class b(private val aid: Long, private val cid: Long) {
        fun c(): Long = aid
        fun d(): Long = cid
    }
}
