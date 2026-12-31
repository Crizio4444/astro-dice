/*
 * 占星骰子 AstroDice — AI 客户端
 * Copyright (c) 2026 Criz
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.astrodice.app;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class AiClient {

    public static final String DEFAULT_API_BASE = "https://api.moonshot.cn/v1";

    private static final String AI_SYSTEM =
            "你是「占星骰子·一条河」体系的解读者。三颗骰子：行星=水性，星座=流法，宫位=归处。"
                    + "请结合用户提供的行星落座、行星落宫、星座宫位关键词与宫主星信息，"
                    + "把三颗骰子的意象融成一条河的叙事，语气简净如断语，"
                    + "结尾给出一句宜/忌建议，只输出解读正文。请用中文回复。";

    private final Handler handler = new Handler(Looper.getMainLooper());

    public interface Callback {
        void onResult(String text);
        void onError(String error);
    }

    public int listModels(String base, String key) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(normalizeBase(base) + "/models").openConnection();
        try {
            c.setRequestMethod("GET");
            c.setConnectTimeout(10000);
            c.setReadTimeout(20000);
            c.setRequestProperty("Authorization", "Bearer " + key);
            String resp;
            try {
                resp = readAll(c.getInputStream());
            } catch (Exception e) {
                throw new Exception("无法获取模型列表（" + c.getResponseCode() + "）：" + readError(c));
            }
            return new JSONObject(resp).optJSONArray("data").length();
        } finally {
            c.disconnect();
        }
    }

    public void pingChat(String base, String key, String model) throws Exception {
        JSONObject usr = new JSONObject().put("role", "user").put("content", "回复：ok");
        JSONArray messages = new JSONArray().put(usr);
        JSONObject payload = new JSONObject()
                .put("model", model)
                .put("messages", messages)
                .put("max_tokens", 8)
                .put("thinking", new JSONObject().put("type", "disabled"));
        JSONObject resp = postJson(normalizeBase(base) + "/chat/completions", key, payload);
        if (resp.optJSONArray("choices") == null || resp.optJSONArray("choices").length() == 0) {
            throw new Exception("模型 " + model + " 未返回内容");
        }
    }

    public void chat(String base, String key, String model, String userPrompt, Callback callback) {
        new Thread(() -> {
            String lastError = null;
            for (int attempt = 0; attempt < 3; attempt++) {
                try {
                    JSONObject resp = postJson(normalizeBase(base) + "/chat/completions", key,
                            chatPayload(model, userPrompt, 0));
                    String content = resp.getJSONArray("choices").getJSONObject(0)
                            .getJSONObject("message").getString("content");
                    handler.post(() -> callback.onResult(content == null ? "" : content.trim()));
                    return;
                } catch (Exception e) {
                    lastError = e.getMessage() == null ? "网络请求失败" : e.getMessage();
                    if (!isRetryableError(lastError) || attempt == 2) break;
                    try {
                        Thread.sleep(800 + attempt * 400L);
                    } catch (InterruptedException ignored) {
                        break;
                    }
                }
            }
            final String err = lastError;
            handler.post(() -> callback.onError(err));
        }).start();
    }

    public void chatWithHistory(String base, String key, String model, JSONArray messages, Callback callback) {
        new Thread(() -> {
            String lastError = null;
            for (int attempt = 0; attempt < 3; attempt++) {
                try {
                    JSONObject payload = new JSONObject()
                            .put("model", model)
                            .put("messages", messages)
                            .put("thinking", new JSONObject().put("type", "disabled"));
                    JSONObject resp = postJson(normalizeBase(base) + "/chat/completions", key, payload);
                    String content = resp.getJSONArray("choices").getJSONObject(0)
                            .getJSONObject("message").getString("content");
                    handler.post(() -> callback.onResult(content == null ? "" : content.trim()));
                    return;
                } catch (Exception e) {
                    lastError = e.getMessage() == null ? "网络请求失败" : e.getMessage();
                    if (!isRetryableError(lastError) || attempt == 2) break;
                    try {
                        Thread.sleep(800 + attempt * 400L);
                    } catch (InterruptedException ignored) {
                        break;
                    }
                }
            }
            final String err = lastError;
            handler.post(() -> callback.onError(err));
        }).start();
    }

    private static boolean isRetryableError(String error) {
        if (error == null) return false;
        return error.contains("HTTP 502") || error.contains("HTTP 503") || error.contains("HTTP 504")
                || error.contains("Gateway") || error.contains("gateway");
    }

    public static String normalizeBase(String base) {
        if (base == null || base.trim().isEmpty()) return DEFAULT_API_BASE;
        String b = base.trim();
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        return b;
    }

    private static JSONObject chatPayload(String model, String userPrompt, int maxTokens) throws Exception {
        JSONObject sys = new JSONObject().put("role", "system").put("content", AI_SYSTEM);
        JSONObject usr = new JSONObject().put("role", "user").put("content", userPrompt);
        JSONArray messages = new JSONArray().put(sys).put(usr);
        JSONObject payload = new JSONObject()
                .put("model", model)
                .put("messages", messages)
                .put("thinking", new JSONObject().put("type", "disabled"));
        if (maxTokens > 0) payload.put("max_tokens", maxTokens);
        return payload;
    }

    private static JSONObject postJson(String url, String key, JSONObject payload) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod("POST");
            c.setConnectTimeout(10000);
            c.setReadTimeout(25000);
            c.setRequestProperty("Authorization", "Bearer " + key);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setDoOutput(true);
            try (OutputStream os = c.getOutputStream()) {
                os.write(payload.toString().getBytes(StandardCharsets.UTF_8));
            }
            String resp;
            try {
                resp = readAll(c.getInputStream());
            } catch (Exception e) {
                throw new Exception(readError(c));
            }
            return new JSONObject(resp);
        } finally {
            c.disconnect();
        }
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream is = in) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) out.write(buf, 0, n);
        }
        return out.toString("UTF-8");
    }

    private static String readError(HttpURLConnection c) {
        int code = -1;
        try {
            code = c.getResponseCode();
        } catch (Exception ignored) {
        }
        try {
            InputStream es = c.getErrorStream();
            if (es == null) return "HTTP " + code;
            String body = readAll(es);
            try {
                JSONObject j = new JSONObject(body);
                String msg = j.optJSONObject("error") != null
                        ? j.optJSONObject("error").optString("message", body)
                        : body;
                return "HTTP " + code + "：" + msg;
            } catch (Exception e) {
                return "HTTP " + code + "：" + body;
            }
        } catch (Exception e) {
            return "HTTP " + code;
        }
    }
}
