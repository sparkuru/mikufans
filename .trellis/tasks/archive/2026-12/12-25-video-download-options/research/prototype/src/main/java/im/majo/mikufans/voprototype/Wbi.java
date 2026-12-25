package im.majo.mikufans.voprototype;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Public WBI request signing from nav's public image keys; uses no credentials. */
final class Wbi {
    private static final char[] MIXIN_TABLE = {
        46, 48, 49, 50, 51, 52, 53, 54, 55, 56, 57, 65, 66, 67, 68, 69,
        70, 71, 72, 73, 74, 75, 76, 77, 78, 79, 80, 81, 82, 83, 84, 85,
        86, 87, 88, 89, 90, 95, 97, 98, 99, 100, 101, 102, 103, 104, 105,
        106, 107, 108, 109, 110, 111, 112, 113, 114, 115, 116, 117, 118,
        119, 120, 121, 122
    };

    private Wbi() {
    }

    static String mixinKey(String imgKey, String subKey) {
        String raw = imgKey + subKey;
        StringBuilder out = new StringBuilder(32);
        for (int i = 0; i < 32; i++) {
            out.append(MIXIN_TABLE[(raw.charAt(i) + 21) % 64]);
        }
        return out.toString();
    }

    static String signedQuery(Map<String, String> params, long wts, String mixinKey) throws Exception {
        List<String> keys = new ArrayList<>(params.keySet());
        keys.add("wts");
        Collections.sort(keys);
        StringBuilder query = new StringBuilder(512);
        for (String key : keys) {
            String value = key.equals("wts") ? Long.toString(wts) : params.get(key);
            if (value == null) continue;
            StringBuilder clean = new StringBuilder(value.length());
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                if (c != '\'' && c != '(' && c != ')' && c != '*' && c != '%') clean.append(c);
            }
            if (query.length() > 0) query.append('&');
            query.append(key).append('=').append(clean);
        }
        return query.toString() + "&w_rid=" + md5(query.toString() + mixinKey);
    }

    static String md5(String input) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("MD5");
        byte[] bytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
        char[] hex = "0123456789abcdef".toCharArray();
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            out[i * 2] = hex[(bytes[i] & 0xff) >>> 4];
            out[i * 2 + 1] = hex[bytes[i] & 0x0f];
        }
        return new String(out);
    }
}
