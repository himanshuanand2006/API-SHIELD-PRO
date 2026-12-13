package com.apishield.local;

import java.util.*;

public final class JsonMini {

    private JsonMini() {}

    public static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    public static Map<String, String> parseFlatObject(String json) {
        Map<String, String> map = new LinkedHashMap<>();
        if (json == null) return map;
        String t = json.trim();
        if (t.startsWith("{")) t = t.substring(1);
        if (t.endsWith("}")) t = t.substring(0, t.length() - 1);

        int i = 0;
        int n = t.length();
        while (i < n) {
            while (i < n && (Character.isWhitespace(t.charAt(i)) || t.charAt(i) == ',')) i++;
            if (i >= n || t.charAt(i) != '"') break;
            int kStart = i + 1;
            int kEnd = findClosingQuote(t, kStart);
            if (kEnd < 0) break;
            String key = t.substring(kStart, kEnd);
            i = kEnd + 1;
            while (i < n && t.charAt(i) != ':') i++;
            i++;
            while (i < n && Character.isWhitespace(t.charAt(i))) i++;
            if (i >= n) break;
            if (t.charAt(i) == '"') {
                int vStart = i + 1;
                int vEnd = findClosingQuote(t, vStart);
                if (vEnd < 0) break;
                map.put(key, unescape(t.substring(vStart, vEnd)));
                i = vEnd + 1;
            } else {
                int vStart = i;
                while (i < n && t.charAt(i) != ',' && !Character.isWhitespace(t.charAt(i))) i++;
                map.put(key, t.substring(vStart, i));
            }
        }
        return map;
    }

    private static int findClosingQuote(String s, int from) {
        for (int i = from; i < s.length(); i++) {
            if (s.charAt(i) == '\\') { i++; continue; }
            if (s.charAt(i) == '"') return i;
        }
        return -1;
    }

    private static String unescape(String s) {
        return s.replace("\\\"", "\"").replace("\\\\", "\\");
    }
}
