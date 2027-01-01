/*
 * 占星骰子 AstroDice — 模型平台搜索（HuggingFace 镜像）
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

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
    }

    public interface Callback {
        void onResult(List<ModelInfo> models);
        void onError(String error);
    }

    private static final String HF_MIRROR = "https://hf-mirror.com";
    private static final int MAX_REPOS = 8;
    private static final int MAX_FILES_PER_REPO = 5;

    public static void search(final List<String> keywords, final Callback callback) {
        new Thread(() -> {
            try {
                Map<String, String> repoIds = new LinkedHashMap<>();
                for (String kw : keywords) {
                    if (kw == null || kw.trim().isEmpty()) continue;
                    String encoded = URLEncoder.encode(kw.trim(), "UTF-8");
                    String url = HF_MIRROR + "/api/models?search=" + encoded + "&sort=downloads&limit=10";
                    String json = httpGet(url);
                    JSONArray arr = new JSONArray(json);
                    for (int i = 0; i < arr.length() && repoIds.size() < MAX_REPOS; i++) {
                        JSONObject obj = arr.optJSONObject(i);
                        if (obj == null) continue;
                        String modelId = obj.optString("modelId", "");
                        if (modelId.isEmpty()) continue;
                        JSONArray tags = obj.optJSONArray("tags");
                        boolean isGguf = false;
                        if (tags != null) {
                            for (int t = 0; t < tags.length(); t++) {
                                if ("gguf".equalsIgnoreCase(tags.optString(t))) {
                                    isGguf = true;
                                    break;
                                }
                            }
                        }
                        if (!isGguf) continue;
                        if (!repoIds.containsKey(modelId)) {
                            repoIds.put(modelId, obj.optString("id", modelId));
                        }
                    }
                }

                List<ModelInfo> result = new ArrayList<>();
                for (Map.Entry<String, String> entry : repoIds.entrySet()) {
                    String modelId = entry.getKey();
                    List<ModelInfo> files = listGgufFiles(modelId);
                    result.addAll(files);
                }
                postResult(callback, result);
            } catch (Exception e) {
                postError(callback, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
        }).start();
    }

    private static List<ModelInfo> listGgufFiles(String modelId) {
        List<ModelInfo> list = new ArrayList<>();
        try {
            String encoded = modelId.replace("/", "%2F");
            String url = HF_MIRROR + "/api/models/" + encoded + "/tree/main/";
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
                info.downloadUrl = HF_MIRROR + "/" + modelId + "/resolve/main/" + path;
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

    private static void postResult(final Callback callback, final List<ModelInfo> result) {
        new Handler(Looper.getMainLooper()).post(() -> callback.onResult(result));
    }

    private static void postError(final Callback callback, final String error) {
        new Handler(Looper.getMainLooper()).post(() -> callback.onError(error));
    }
}
