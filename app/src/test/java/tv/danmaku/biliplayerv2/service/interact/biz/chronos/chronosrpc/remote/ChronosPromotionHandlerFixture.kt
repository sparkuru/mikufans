package tv.danmaku.biliplayerv2.service.interact.biz.chronos.chronosrpc.remote

class RemoteServiceHandler {
    var calls = 0
    var received: List<*>? = null
    var workId = 0L
    var videoId = 0L

    fun g(items: List<*>, workId: Long, videoId: Long) {
        calls++
        received = items
        this.workId = workId
        this.videoId = videoId
    }
}
