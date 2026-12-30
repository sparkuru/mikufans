package im.majo.mikufans.feats.export

/**
 * Whitelisted contract for the host's first-party WebView session.
 *
 * The page JavaScript runs only inside the task-private WebView on the official origin.
 * It reads no credential, sets no cookie and exposes no native bridge. Both official
 * fetches verify the current official origin and endpoint, refuse redirects and check
 * the response code before copying any whitelisted field; the raw API response never
 * leaves the WebView. Restriction markers are evaluated in JavaScript before any DASH
 * packing so a preview/DRM answer cannot be downgraded by malformed tracks. The parsers
 * are pure Kotlin so the whitelist, restriction flags and track choice stay JVM-testable.
 *
 * The media addresses in the whitelist stay in memory for [HttpMediaDownloader] and are
 * still filtered by [MediaAddressPolicy]. No parser message includes a response or address.
 */
internal object AuthorizedPlayurl {
    const val OFFICIAL_ORIGIN = "https://www.bilibili.com/"
    const val NAV_PATH = "https://api.bilibili.com/x/web-interface/nav"
    const val PLAYURL_PATH = "https://api.bilibili.com/x/player/playurl"
    const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private const val OFFICIAL_LOCATION_ORIGIN = "https://www.bilibili.com"
    private const val QUALITY = "64"
    private const val DASH_FLAG = "16"
    private const val FOUR_K = "1"
    private const val MAX_JSON_CHARS = DashJson.MAX_RESPONSE_CHARS
    private const val RESULT_GLOBAL = "window.__mkAuthResult"

    internal data class Nav(val login: Boolean)

    internal data class Playurl(
        val isPreview: Boolean,
        val drmTechType: Int,
        val videos: List<DashMedia>,
        val audios: List<DashMedia>,
    )

    /** Only true when the exact official nav endpoint answered HTTP 200 with code 0. */
    fun parseNav(json: String): Nav? {
        val root = MiniJson.parseObject(json, MAX_JSON_CHARS) ?: return null
        if (root["origin_ok"] != true) return null
        if (root["http"].longValue() != 200L) return null
        if (root["code"].longValue() != 0L) return null
        val login = root["login"] as? Boolean ?: return null
        return Nav(login = login)
    }

    /**
     * Restriction markers are checked before any DASH parsing so a preview/DRM response
     * with empty or malformed tracks is still a hard rejection. Missing markers mean
     * unrestricted (the normal public playurl shape); an unexpected marker type fails
     * closed as restricted instead of being downgraded into a fallback.
     */
    fun parsePlayurl(json: String): Playurl? {
        val root = MiniJson.parseObject(json, MAX_JSON_CHARS) ?: return null
        if (root["origin_ok"] != true) return null
        if (root["http"].longValue() != 200L) return null
        if (root["code"].longValue() != 0L) return null

        val isPreview = if (root.containsKey("is_preview")) {
            when (val raw = root["is_preview"]) {
                is Boolean -> raw
                is Long -> raw != 0L
                is Double -> raw != 0.0
                else -> true
            }
        } else {
            false
        }
        val drmTechType = if (root.containsKey("drm_tech_type")) {
            root["drm_tech_type"].intValue() ?: -1
        } else {
            0
        }
        if (isPreview || drmTechType != 0) {
            return Playurl(isPreview, drmTechType, emptyList(), emptyList())
        }

        val dash = root["dash"] as? Map<*, *> ?: return null
        val videos = DashJson.representations(dash["video"]) ?: return null
        val audios = DashJson.representations(dash["audio"]) ?: return null
        return Playurl(isPreview = false, drmTechType = 0, videos = videos, audios = audios)
    }

    /**
     * Starts an async nav fetch on the exact official endpoint with redirects disabled.
     * Only `origin_ok`, `http`, `code` and the strict `isLogin === true` boolean are
     * returned. A nonzero API code is not treated as a valid login check.
     */
    fun navScript(): String = "(async function(){try{" +
        "if(location.origin!=='" + OFFICIAL_LOCATION_ORIGIN + "'){" +
        RESULT_GLOBAL + "=JSON.stringify({origin_ok:false,http:-1,code:null,login:false});return;}" +
        "const r=await fetch('" + NAV_PATH + "',{credentials:'include',redirect:'error'});" +
        "const ok=r.redirected===false&&r.url==='" + NAV_PATH + "';" +
        "let login=false,code=null;if(ok&&r.status===200){const j=await r.json();" +
        "code=j&&typeof j.code==='number'?j.code:null;" +
        "login=!!(j&&code===0&&j.data&&j.data.isLogin===true);}" +
        RESULT_GLOBAL + "=JSON.stringify({origin_ok:ok,http:r.status,code:code,login:login});" +
        "}catch(e){" + RESULT_GLOBAL + "=JSON.stringify({origin_ok:false,http:-1,code:null,login:false});}})()"

    /**
     * Starts an async playurl fetch for exactly this task's numeric identity using the
     * fixed official path and the same parameters as the anonymous source. Redirects are
     * refused, the exact endpoint URL is checked, and preview/DRM markers are decided
     * before DASH packing so malformed tracks cannot turn a restriction into a fallback.
     */
    fun playurlScript(aid: Long, cid: Long, qualityId: Int? = null): String {
        require(aid > 0L && cid > 0L && (qualityId == null || qualityId > 0))
        val url = PLAYURL_PATH + "?avid=" + aid + "&cid=" + cid +
            "&qn=" + (qualityId?.toString() ?: QUALITY) + "&fnval=" + DASH_FLAG + "&fourk=" + FOUR_K
        return "(async function(){try{" +
            "if(location.origin!=='" + OFFICIAL_LOCATION_ORIGIN + "'){" +
            RESULT_GLOBAL + "=JSON.stringify({origin_ok:false,http:-1,code:null});return;}" +
            "const r=await fetch('" + url + "',{credentials:'include',redirect:'error'," +
            "headers:{'Referer':'" + OFFICIAL_ORIGIN + "'}});" +
            "const ok=r.redirected===false&&r.url==='" + url + "';" +
            "if(!ok||r.status!==200){" +
            RESULT_GLOBAL + "=JSON.stringify({origin_ok:false,http:r.status,code:null});return;}" +
            "const j=await r.json();const code=j?j.code:null;" +
            "if(code!==0){" +
            RESULT_GLOBAL + "=JSON.stringify({origin_ok:true,http:r.status,code:code});return;}" +
            "const d=j.data||{};" +
            "function flag(v){return v===true||v===1?true:(v===false||v===0||v==null?false:true);}" +
            "function drm(v){return v==null?0:(typeof v==='number'&&isFinite(v)?v:-1);}" +
            "const preview=flag(d.is_preview),drmType=drm(d.drm_tech_type);" +
            "if(preview===true||drmType!==0){" +
            RESULT_GLOBAL + "=JSON.stringify({origin_ok:true,http:r.status,code:0," +
            "is_preview:preview,drm_tech_type:drmType,dash:{video:[],audio:[]}});return;}" +
            "function pack(list){return (Array.isArray(list)?list:[]).slice(0," +
            DashJson.MAX_REPRESENTATIONS + ").map(function(t){return t&&typeof t==='object'?{" +
            "id:t.id||0,codecid:t.codecid||0,bandwidth:t.bandwidth||0," +
            "codecs:typeof t.codecs==='string'?t.codecs.slice(0,128):''," +
            "baseUrl:t.baseUrl||'',backupUrl:Array.isArray(t.backupUrl)?" +
            "t.backupUrl.slice(0," + MediaAddressPolicy.MAX_ADDRESSES + "):[]" +
            "}:null;});}" +
            "const dash=d.dash||{};" +
            RESULT_GLOBAL + "=JSON.stringify({origin_ok:true,http:r.status,code:0," +
            "is_preview:false,drm_tech_type:0,dash:{video:pack(dash.video),audio:pack(dash.audio)}});" +
            "}catch(e){" + RESULT_GLOBAL + "=JSON.stringify({origin_ok:false,http:-1,code:null});}})()"
    }

    /** Clears the page-local result slot before each request so a stale value cannot be read. */
    fun resetScript(): String = RESULT_GLOBAL + "=null"

    fun readScript(): String = RESULT_GLOBAL

    /** Decodes one JSON string-encoded value returned by WebView.evaluateJavascript. */
    fun decodeJavascriptValue(raw: String?): String? {
        if (raw == null || raw.length > MAX_JSON_CHARS * 2) return null
        val wrapper = MiniJson.parseObject("{\"v\":$raw}", MAX_JSON_CHARS * 2) ?: return null
        val value = wrapper["v"] as? String ?: return null
        return value.takeIf { it.isNotEmpty() && it.length <= MAX_JSON_CHARS }
    }
}
