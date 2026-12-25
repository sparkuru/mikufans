package im.majo.mikufans.voprototype;

import java.net.URI;
import java.net.URLConnection;
import java.util.Locale;

/**
 * Mirrors the project's MediaAddressPolicy: https-only first-party media hosts,
 * with a narrow redirect-only mirror allowance. No cookie store is attached to
 * these connections, so no account state is ever forwarded to the CDN.
 */
final class SafeUrl {
    private static final int MAX_LENGTH = 4096;
    private static final String HTTPS = "https://";
    private static final String[] BASE_SUFFIXES = {
        "bilivideo.com", "bilivideo.cn", "biliapi.net"
    };
    private static final String[] REDIRECT_SUFFIXES = {"yirujs.com"};

    private SafeUrl() {
    }

    static String normalize(String raw, boolean redirect) {
        if (raw == null) return null;
        String value = raw.trim();
        if (value.isEmpty() || value.length() > MAX_LENGTH) return null;
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) < ' ') return null;
        }
        if (value.startsWith("//")) {
            value = HTTPS + value.substring(2);
        } else if (value.regionMatches(true, 0, "http://", 0, 7)) {
            value = HTTPS + value.substring(7);
        } else if (value.regionMatches(true, 0, HTTPS, 0, 8)) {
            value = HTTPS + value.substring(8);
        } else {
            return null;
        }
        try {
            URI uri = new URI(value);
            if (!"https".equalsIgnoreCase(uri.getScheme())) return null;
            if (uri.getRawUserInfo() != null) return null;
            String host = uri.getHost();
            if (host == null) return null;
            host = host.toLowerCase(Locale.US);
            if (host.isEmpty() || host.endsWith(".")) return null;
            if (uri.getPort() != -1 && uri.getPort() != 443) return null;
            String path = uri.getRawPath();
            if (path == null || !path.startsWith("/")) return null;
            if (!allowed(host, redirect)) return null;
            StringBuilder out = new StringBuilder(value.length());
            out.append(HTTPS).append(host).append(path);
            if (uri.getRawQuery() != null) out.append('?').append(uri.getRawQuery());
            return out.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    static String normalizeRedirect(String base, String location) {
        if (location == null) return null;
        String value = location.trim();
        if (value.isEmpty() || value.length() > MAX_LENGTH) return null;
        try {
            URI resolved = new URI(base).resolve(value);
            return normalize(resolved.toString(), true);
        } catch (Throwable ignored) {
            return null;
        }
    }

    static java.net.HttpURLConnection openValidated(String address) throws Exception {
        java.net.HttpURLConnection connection =
                (java.net.HttpURLConnection) new java.net.URL(address).openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(30000);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Referer", "https://www.bilibili.com/");
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 BiliDroid/3.20.4 (bbcallen@gmail.com)");
        return connection;
    }

    private static boolean allowed(String host, boolean redirect) {
        String[] suffixes = redirect ? REDIRECT_SUFFIXES : BASE_SUFFIXES;
        for (String suffix : suffixes) {
            if (host.equals(suffix) || host.endsWith("." + suffix)) return true;
        }
        return redirect && allowed(host, false);
    }
}
