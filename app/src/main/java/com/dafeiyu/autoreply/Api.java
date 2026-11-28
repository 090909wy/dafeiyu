package com.dafeiyu.autoreply;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** 最小可用的 OpenAI 兼容 chat/completions 客户端 */
public final class Api {
    private static final String TAG = "Dafeiyu";

    public static volatile String lastError = "";
    public static volatile long lastOkAt = 0;

    private Api() {
    }

    private static String endpoint(String base) {
        String b = base.trim();
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        if (b.endsWith("/chat/completions")) {
            return b;
        }
        if (b.endsWith("/v1")) {
            return b + "/chat/completions";
        }
        return b + "/v1/chat/completions";
    }

    /**
     * @param history 每项 [user, assistant]，可为 null
     */
    public static String chat(Context ctx, String userText, List<String[]> history) {
        String base = Prefs.str(ctx, Prefs.K_BASE_URL, "");
        String key = Prefs.str(ctx, Prefs.K_API_KEY, "");
        if (base.isEmpty() || key.isEmpty()) {
            lastError = "没配置 base_url 或 key";
            return null;
        }
        HttpURLConnection conn = null;
        try {
            JSONObject body = new JSONObject();
            body.put("model", Prefs.activeModel(ctx));
            body.put("temperature", 0.9);
            body.put("max_tokens", 120);

            JSONArray msgs = new JSONArray();
            JSONObject sys = new JSONObject();
            sys.put("role", "system");
            sys.put("content", Prefs.persona(ctx));
            msgs.put(sys);

            if (history != null) {
                for (String[] pair : history) {
                    if (pair == null || pair.length < 2) continue;
                    if (pair[0] != null && !pair[0].isEmpty()) {
                        JSONObject u = new JSONObject();
                        u.put("role", "user");
                        u.put("content", pair[0]);
                        msgs.put(u);
                    }
                    if (pair[1] != null && !pair[1].isEmpty()) {
                        JSONObject a = new JSONObject();
                        a.put("role", "assistant");
                        a.put("content", pair[1]);
                        msgs.put(a);
                    }
                }
            }
            JSONObject cur = new JSONObject();
            cur.put("role", "user");
            cur.put("content", userText);
            msgs.put(cur);
            body.put("messages", msgs);

            URL url = new URL(endpoint(base));
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(45000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + key);
            conn.setRequestProperty("Accept", "application/json");

            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }

            int code = conn.getResponseCode();
            InputStream is = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
            String resp = readAll(is);
            if (code < 200 || code >= 300) {
                lastError = "HTTP " + code + ": " + cut(resp, 200);
                Log.w(TAG, lastError);
                return null;
            }

            JSONObject json = new JSONObject(resp);
            JSONArray choices = json.optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                lastError = "返回没有 choices: " + cut(resp, 200);
                return null;
            }
            JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
            String text = msg == null ? null : msg.optString("content", "");
            if (text == null || text.trim().isEmpty()) {
                JSONObject delta = choices.getJSONObject(0).optJSONObject("delta");
                text = delta == null ? "" : delta.optString("content", "");
            }
            text = clean(text);
            if (text.isEmpty()) {
                lastError = "回复为空";
                return null;
            }
            lastError = "";
            lastOkAt = System.currentTimeMillis();
            return text;
        } catch (Throwable e) {
            lastError = e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage());
            Log.w(TAG, "chat failed", e);
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readAll(InputStream is) throws Exception {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            char[] buf = new char[2048];
            int n;
            while ((n = br.read(buf)) > 0) {
                sb.append(buf, 0, n);
                if (sb.length() > 200000) break;
            }
        }
        return sb.toString();
    }

    private static String cut(String s, int n) {
        if (s == null) return "";
        s = s.replace("\n", " ");
        return s.length() <= n ? s : s.substring(0, n) + "…";
    }

    /** 清掉模型爱加的引号、前缀、换行，控制在一条短消息内 */
    public static String clean(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        s = s.replaceAll("^[「\"'『\\[（(]+", "").replaceAll("[」\"'』\\]）)]+$", "");
        s = s.replace("\r", "").replace("\n", " ");
        s = s.replaceAll("\\s{2,}", " ").trim();
        if (s.startsWith("大肥鱼：")) s = s.substring(4).trim();
        if (s.startsWith("大肥鱼:")) s = s.substring(4).trim();
        if (s.length() > 80) s = s.substring(0, 80);
        return s;
    }

    public static List<String[]> newHistory() {
        return new ArrayList<>();
    }
}
