package im.majo.mikufans.voprototype;

import android.app.Application;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Authorized comparison inside the host's own first-party WebView context.
 * WebView/CookieManager manages the official session automatically: this class
 * never reads, copies, sets or assembles cookies, tokens or account identifiers.
 */
final class HostExperiment {
    private static final String SIDE = "AUTH";
    private static final String OFFICIAL_ORIGIN = "https://www.bilibili.com/";
    private static final AtomicBoolean RUNNING = new AtomicBoolean();

    private HostExperiment() {
    }

    static void trigger(final Application hostApp, final ExperimentCore.Config config, final File dir) {
        if (!RUNNING.compareAndSet(false, true)) {
            Report.line("side=" + SIDE + " phase=RUN status=already_running");
            return;
        }
        Thread starter = new Thread(() -> {
            try {
                ExperimentCore.prepareDir(dir);
                new Handler(Looper.getMainLooper()).post(() -> startWebView(hostApp, config, dir));
            } catch (Throwable ignored) {
                Report.line("side=" + SIDE + " phase=RUN status=init_failed");
                RUNNING.set(false);
            }
        }, "vo-proto-host-init");
        starter.setDaemon(true);
        starter.start();
    }

    private static void startWebView(final Application hostApp,
                                     final ExperimentCore.Config config, final File dir) {
        final WebView[] holder = new WebView[1];
        final AtomicBoolean finished = new AtomicBoolean();
        try {
            final WebView view = new WebView(hostApp.getApplicationContext());
            holder[0] = view;
            WebSettings settings = view.getSettings();
            settings.setJavaScriptEnabled(true);
            settings.setUserAgentString("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36");
            view.setWebViewClient(new WebViewClient() {
                @Override
                public void onPageFinished(WebView webView, String url) {
                    if (!finished.compareAndSet(false, true)) return;
                    Report.line("side=" + SIDE + " phase=WEBVIEW origin=" + originClass(url));
                    if (url == null || !(url.startsWith("https://www.bilibili.com/")
                            || url.startsWith("https://m.bilibili.com/"))) {
                        fail(view);
                        return;
                    }
                    evaluateAsync(webView, navJs(), value -> onNav(config, dir, view, value));
                }

                @Override
                public void onReceivedError(WebView webView, int errorCode, String description, String failingUrl) {
                    if (finished.compareAndSet(false, true)) {
                        Report.line("side=" + SIDE + " phase=WEBVIEW status=load_error code=" + errorCode);
                        fail(view);
                    }
                }
            });
            view.loadUrl(OFFICIAL_ORIGIN);
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (finished.compareAndSet(false, true)) {
                    Report.line("side=" + SIDE + " phase=WEBVIEW status=timeout");
                    fail(view);
                }
            }, 20000L);
        } catch (Throwable ignored) {
            Report.line("side=" + SIDE + " phase=WEBVIEW status=unavailable");
            fail(holder[0]);
        }
    }

    /**
     * WebView.evaluateJavascript does not reliably await a Promise result, so the
     * page-local async function stores its bounded JSON result in a page global
     * and native polls that value on the main looper.
     */
    private static void evaluateAsync(WebView view, String asyncJs, java.util.function.Consumer<String> done) {
        final int[] polls = new int[1];
        final Handler handler = new Handler(Looper.getMainLooper());
        view.evaluateJavascript("window.__voResult=null;" + asyncJs, null);
        Runnable poll = new Runnable() {
            @Override
            public void run() {
                view.evaluateJavascript("window.__voResult", value -> {
                    if (value != null && value.length() > 2 && value.startsWith("\"")) {
                        done.accept(value);
                        return;
                    }
                    if (++polls[0] >= 60) {
                        done.accept("\"{}\"");
                        return;
                    }
                    handler.postDelayed(this, 300L);
                });
            }
        };
        handler.postDelayed(poll, 150L);
    }

    private static String navJs() {
        return "(async function(){try{"
                + "const r=await fetch('" + ExperimentCore.API_HOST + ExperimentCore.NAV_PATH
                + "',{credentials:'include'});"
                + "const j=await r.json();const d=(j&&j.data)||{};const w=d.wbi_img||{};"
                + "function tail(s){return typeof s==='string'&&s.length>=32?s.substring(s.length-32):'';}"
                + "window.__voResult=JSON.stringify({navHttp:r.status,login:d.isLogin===true,"
                + "img:tail(w.img_url),sub:tail(w.sub_url)});"
                + "}catch(e){window.__voResult=JSON.stringify({navHttp:-2,login:null,img:'',sub:'',"
                + "err:(e&&e.name==='TypeError')?'fetch_type_error':'js_other'});}})()";
    }

    private static void onNav(ExperimentCore.Config config, File dir, WebView view, String value) {
        int navHttp = -1;
        Boolean login = null;
        String img = "";
        String sub = "";
        try {
            JSONObject nav = parseJsObject(value);
            navHttp = nav.optInt("navHttp", -1);
            if (nav.has("login") && !nav.isNull("login")) login = nav.optBoolean("login");
            img = nav.optString("img", "");
            sub = nav.optString("sub", "");
            if (navHttp < 0) {
                Report.line("side=" + SIDE + " phase=NAV status=" + nav.optString("err", "js_unknown"));
            }
        } catch (Throwable ignored) {
            Report.line("side=" + SIDE + " phase=NAV status=parse_failed");
        }
        Report.line("side=" + SIDE + " phase=NAV http=" + navHttp + " server_login=" + ExperimentCore.boolText(login));

        Map<String, String> params = config.baseParams();
        if (config.wbi) {
            if (!ExperimentCore.boolText(login).equals("true") || img.length() != 32 || sub.length() != 32) {
                Report.line("side=" + SIDE + " phase=PLAYURL status=wbi_keys_unavailable");
                fail(view);
                return;
            }
            params = new LinkedHashMap<>(params);
            params.put("wts", Long.toString(System.currentTimeMillis() / 1000L));
            try {
                params.put("w_rid", Wbi.md5(config.query(params) + Wbi.mixinKey(img, sub)));
            } catch (Throwable ignored) {
                Report.line("side=" + SIDE + " phase=PLAYURL status=wbi_sign_failed");
                fail(view);
                return;
            }
        }
        final Boolean loginHolder = login;
        String js = playurlJs(config.playPath, config.query(params));
        try {
            evaluateAsync(view, js, result -> onPlayurl(config, dir, view, result, loginHolder));
        } catch (Throwable ignored) {
            Report.line("side=" + SIDE + " phase=PLAYURL status=js_failed");
            fail(view);
        }
    }

    private static String playurlJs(String path, String query) {
        String url = ExperimentCore.API_HOST + path + "?" + query;
        return "(async function(){try{"
                + "const r=await fetch(" + JSONObject.quote(url)
                + ",{credentials:'include',headers:{'Referer':'https://www.bilibili.com/'}});"
                + "const j=await r.json();const d=(j&&j.data)||{};const dash=d.dash||{};"
                + "function pack(list){return (list||[]).map(function(t){return {"
                + "id:t.id||0,codecid:t.codecid||0,width:t.width||0,height:t.height||0,"
                + "bandwidth:t.bandwidth||0,baseUrl:t.baseUrl||'',backupUrl:t.backupUrl||[]};});}"
                + "window.__voResult=JSON.stringify({http:r.status,code:j.code,"
                + "data_present:!!(j&&j.data),key_count:Object.keys(d).length,"
                + "tags:{dash:!!d.dash,durl:!!d.durl,quality:!!d.quality,"
                + "accept_quality:!!d.accept_quality,play_conf:!!d.play_conf,"
                + "view_info:!!d.view_info},"
                + "quality:d.quality||-1,accept_quality:d.accept_quality||[],"
                + "is_preview:!!d.is_preview,drm_tech_type:d.drm_tech_type||-1,"
                + "durl:(d.durl||[]).map(function(e){return {quality:e.quality||0,"
                + "url:e.url||'',backup_url:e.backup_url||[]};}),"
                + "dash:{video:pack(dash.video),audio:pack(dash.audio)}});"
                + "}catch(e){window.__voResult=JSON.stringify({http:-2,code:-997,"
                + "err:(e&&e.name==='TypeError')?'fetch_type_error':'js_other'});}})()";
    }

    private static void onPlayurl(ExperimentCore.Config config, File dir, WebView view,
                                  String value, Boolean login) {
        int http = -1;
        String body = null;
        try {
            JSONObject parsed = parseJsObject(value);
            http = parsed.optInt("http", -1);
            if (http < 0) {
                Report.line("side=" + SIDE + " phase=PLAYURL status=" + parsed.optString("err", "js_unknown"));
            }
            body = parsed.toString();
        } catch (Throwable ignored) {
            Report.line("side=" + SIDE + " phase=PLAYURL status=js_result_failed");
        }
        destroy(view);
        ExperimentCore.Playurl playurl = ExperimentCore.parsePlayurl(body, http, login);
        ExperimentCore.logPlayurl(SIDE, config, playurl);
        try {
            JSONObject parsed = parseJsObject(value);
            JSONObject tags = parsed.optJSONObject("tags");
            StringBuilder flags = new StringBuilder();
            if (tags != null) {
                for (String key : new String[]{"dash", "durl", "quality", "accept_quality", "play_conf", "view_info"}) {
                    if (tags.optBoolean(key, false)) {
                        if (flags.length() > 0) flags.append(',');
                        flags.append(key);
                    }
                }
            }
            Report.line("side=" + SIDE + " phase=SHAPE data_present=" + parsed.optBoolean("data_present", false)
                    + " key_count=" + parsed.optInt("key_count", -1)
                    + " flags=" + (flags.length() == 0 ? "none" : flags));
        } catch (Throwable ignored) {
            Report.line("side=" + SIDE + " phase=SHAPE status=unavailable");
        }
        Thread worker = new Thread(() -> {
            try {
                ExperimentCore.downloadAndVerify(config, playurl, dir, SIDE);
            } catch (Throwable ignored) {
                Report.line("side=" + SIDE + " phase=DONE status=download_exception");
            } finally {
                ExperimentCore.deleteQuietly(new File(dir, "video.m4s"));
                ExperimentCore.deleteQuietly(new File(dir, "audio.m4s"));
                RUNNING.set(false);
            }
        }, "vo-proto-host-download");
        worker.setDaemon(true);
        worker.start();
    }

    private static String originClass(String url) {
        if (url == null || url.isEmpty()) return "none";
        if (url.startsWith("https://www.bilibili.com/")) return "www";
        if (url.startsWith("https://m.bilibili.com/")) return "mobile";
        if (url.contains("bilibili.com")) return "other_bilibili";
        return "non_bilibili";
    }

    private static JSONObject parseJsObject(String value) throws Exception {
        if (value == null) throw new IllegalArgumentException();
        Object first = new JSONTokener(value).nextValue();
        if (first instanceof String) return new JSONObject((String) first);
        if (first instanceof JSONObject) return (JSONObject) first;
        throw new IllegalStateException();
    }

    private static void fail(WebView view) {
        RUNNING.set(false);
        destroy(view);
    }

    private static void destroy(final WebView view) {
        if (view == null) return;
        try {
            new Handler(Looper.getMainLooper()).post(() -> {
                try { view.destroy(); } catch (Throwable ignored2) { }
            });
        } catch (Throwable ignored2) {
            // WebView teardown is best effort.
        }
    }
}
