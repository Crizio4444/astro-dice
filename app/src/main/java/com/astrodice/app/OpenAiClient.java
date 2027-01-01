/*
 * 占星骰子 AstroDice — OpenAI 兼容 API 客户端
 * Copyright (c) 2026 Criz
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.astrodice.app;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class OpenAiClient {

    public interface Callback {
        void onResult(String text);
        void onError(String error);
    }

    public static void chatCompletion(String baseUrl, String apiKey, String model,
                                       JSONArray messages, int maxTokens, float temperature,
                                       final Callback callback) {
        new Thread(() -> {
            try {
                String endpoint = baseUrl;
                if (!endpoint.endsWith("/")) endpoint += "/";
                endpoint += "chat/completions";

                JSONObject body = new JSONObject();
                body.put("model", model);
                body.put("messages", messages);
                body.put("max_tokens", maxTokens);
                body.put("temperature", (double) temperature);

                HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(60000);
                conn.setDoInput(true);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                if (apiKey != null && !apiKey.isEmpty()) {
                    conn.setRequestProperty("Authorization", "Bearer " + apiKey);
                }

                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                conn.setFixedLengthStreamingMode(payload.length);
                try (OutputStream out = conn.getOutputStream()) {
                    out.write(payload);
                    out.flush();
                }

                int code = conn.getResponseCode();
                InputStream stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
                StringBuilder sb = new StringBuilder();
                if (stream != null) {
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) sb.append(line).append("\n");
                    }
                }
                String response = sb.toString().trim();

                if (code < 200 || code >= 300) {
                    postError(callback, "HTTP " + code + ": " + response);
                    return;
                }

                JSONObject json = new JSONObject(response);
                JSONArray choices = json.optJSONArray("choices");
                if (choices == null || choices.length() == 0) {
                    postError(callback, "Empty choices");
                    return;
                }
                JSONObject message = choices.optJSONObject(0).optJSONObject("message");
                String content = message == null ? "" : message.optString("content", "");
                postResult(callback, content);
            } catch (Exception e) {
                postError(callback, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
        }).start();
    }

    private static void postResult(final Callback callback, final String text) {
        new Handler(Looper.getMainLooper()).post(() -> callback.onResult(text));
    }

    private static void postError(final Callback callback, final String error) {
        new Handler(Looper.getMainLooper()).post(() -> callback.onError(error));
    }
}
