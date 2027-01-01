/*
 * 占星骰子 AstroDice — 模型平台搜索（多源）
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
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

public class ModelHubSearch {

    public static class ModelInfo {
        public String id;
        public String name;
        public String repoId;
        public String fileName;
        public long sizeBytes;
        public String downloadUrl;
        public String language;
        public String template;
        public String source;
    }

    public interface Callback {
        void onResult(List<ModelInfo> models, String sourceUsed);
        void onError(String error);
    }

    public static final String HF_MIRROR = "https://hf-mirror.com";
    public static final String HF = "https://huggingface.co";
    private static final String[] SOURCE_ORDER = {HF_MIRROR, HF};
    private static final int MAX_REPOS = 12;
    private static final int MAX_FILES_PER_REPO = 5;

    public static void search(final List<String> keywords, final String preferredSource,
                              final Callback callback) {
        new Thread(() -> {
            boolean hasPreferred = preferredSource != null && preferredSource.startsWith("http");
            List<String> order = new ArrayList<>();
            if (hasPreferred) {
                order.add(preferredSource);
            } else {
                order.add(HF_MIRROR);
                order.add(HF);
            }

            String lastError = null;
            for (String base : order) {
                try {
                    List<ModelInfo> result = searchOnSource(base, keywords);
                    if (!result.isEmpty()) {
                        postResult(callback, result, base);
                        return;
                    }
                    lastError = sourceName(base) + ": " + "no .gguf files found";
                } catch (Exception e) {
                    lastError = sourceName(base) + ": " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                }
            }
            postError(callback, lastError == null ? "Search failed" : lastError);
        }).start();
    }

    private static String sourceName(String url) {
        if (url == null) return "?";
        if (url.contains("hf-mirror")) return "hf-mirror";
        if (url.contains("huggingface")) return "huggingface";
        return url;
    }

    private static List<ModelInfo> searchOnSource(String baseUrl, List<String> keywords) throws Exception {
        LinkedHashMap<String, String> repoIds = new LinkedHashMap<>();
        for (String kw : keywords) {
            if (kw == null || kw.trim().isEmpty()) continue;
            String encoded = URLEncoder.encode(kw.trim(), "UTF-8");
            String url = baseUrl + "/api/models?search=" + encoded + "&sort=downloads&limit=20";
            String json = httpGet(url);
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length() && repoIds.size() < MAX_REPOS; i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null) continue;
                String modelId = obj.optString("modelId", "");
                if (modelId.isEmpty()) continue;
                if (!repoIds.containsKey(modelId)) {
                    repoIds.put(modelId, obj.optString("id", modelId));
                }
            }
        }

        List<ModelInfo> result = new ArrayList<>();
        for (String modelId : repoIds.keySet()) {
            List<ModelInfo> files = listGgufFiles(baseUrl, modelId);
            result.addAll(files);
        }
        return result;
    }

    private static List<ModelInfo> listGgufFiles(String baseUrl, String modelId) {
        List<ModelInfo> list = new ArrayList<>();
        try {
            String encoded = modelId.replace("/", "%2F");
            String url = baseUrl + "/api/models/" + encoded + "/tree/main/";
            String json = httpGet(url);
            JSONArray arr = new JSONArray(json);
            int count = 0;
            for (int i = 0; i < arr.length() && count < MAX_FILES_PER_REPO; i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null || !"file".equals(obj.optString("type"))) continue;
                String path = obj.optString("path", "");
                if (!path.toLowerCase(Locale.US).endsWith(".gguf")) continue;
                long size = obj.optLong("size", 0);
                ModelInfo info = new ModelInfo();
                info.repoId = modelId;
                info.fileName = path;
                info.id = sanitizeId(modelId + "_" + path.replace(".gguf", ""));
                info.name = path.replace(".gguf", "");
                info.sizeBytes = size;
                info.downloadUrl = baseUrl + "/" + modelId + "/resolve/main/" + path;
                info.source = baseUrl;
                detectLanguage(info);
                list.add(info);
                count++;
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    private static void detectLanguage(ModelInfo info) {
        String text = (info.repoId + " " + info.fileName).toLowerCase(Locale.US);
        if (text.contains("qwen") || text.contains("chatglm") || text.contains("baichuan")) {
            info.language = "zh";
            info.template = "qwen2";
        } else if (text.contains("llama") || text.contains("mistral") || text.contains("phi") || text.contains("gemma")) {
            info.language = "en";
            info.template = "llama3";
        } else {
            info.language = "en";
            info.template = "llama3";
        }
    }

    private static String sanitizeId(String raw) {
        return raw.replaceAll("[^a-zA-Z0-9_-]", "_").replaceAll("_+", "_");
    }

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(20000);
        conn.setInstanceFollowRedirects(true);
        int code = conn.getResponseCode();
        InputStream stream = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (stream != null) {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line).append("\n");
            }
        }
        if (code < 200 || code >= 300) {
            throw new RuntimeException("HTTP " + code + ": " + sb.toString().trim());
        }
        return sb.toString().trim();
    }

    private static void postResult(final Callback callback, final List<ModelInfo> result, final String sourceUsed) {
        new Handler(Looper.getMainLooper()).post(() -> callback.onResult(result, sourceUsed));
    }

    private static void postError(final Callback callback, final String error) {
        new Handler(Looper.getMainLooper()).post(() -> callback.onError(error));
    }
}
