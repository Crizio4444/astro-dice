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
    private static final int MAX_REPOS = 5;
    private static final int MAX_FILES_PER_REPO = 1;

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
        LinkedHashMap<String, JSONObject> repos = new LinkedHashMap<>();
        for (String kw : keywords) {
            if (kw == null || kw.trim().isEmpty()) continue;
            String encoded = URLEncoder.encode(kw.trim(), "UTF-8");
            String url = baseUrl + "/api/models?search=" + encoded + "&filter=gguf&full=true&sort=downloads&limit=20";
            String json = httpGet(url);
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length() && repos.size() < MAX_REPOS; i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null) continue;
                String modelId = obj.optString("modelId", "");
                if (modelId.isEmpty()) continue;
                if (!repos.containsKey(modelId)) {
                    repos.put(modelId, obj);
                }
            }
        }

        LinkedHashMap<String, ModelInfo> result = new LinkedHashMap<>();
        for (JSONObject obj : repos.values()) {
            String modelId = obj.optString("modelId", "");
            JSONArray siblings = obj.optJSONArray("siblings");
            if (modelId.isEmpty() || siblings == null) continue;

            List<String> ggufPaths = new ArrayList<>();
            for (int i = 0; i < siblings.length(); i++) {
                JSONObject sib = siblings.optJSONObject(i);
                if (sib == null) continue;
                String path = sib.optString("rfilename", "");
                if (path.toLowerCase(Locale.US).endsWith(".gguf")) {
                    ggufPaths.add(path);
                }
            }
            if (ggufPaths.isEmpty()) continue;

            java.util.Collections.sort(ggufPaths, (a, b) -> {
                int sa = quantScore(a);
                int sb = quantScore(b);
                if (sa != sb) return sa - sb;
                return a.compareTo(b);
            });

            int count = 0;
            for (String path : ggufPaths) {
                if (count >= MAX_FILES_PER_REPO) break;
                String normKey = normalizeKey(modelId, path);
                if (result.containsKey(normKey)) continue;
                ModelInfo info = new ModelInfo();
                info.repoId = modelId;
                info.fileName = path;
                info.id = sanitizeId(modelId + "_" + path.replace(".gguf", ""));
                info.name = path.replace(".gguf", "");
                info.sizeBytes = 0; // will be filled from Content-Length during download
                info.downloadUrl = baseUrl + "/" + modelId + "/resolve/main/" + path;
                info.source = baseUrl;
                detectTemplate(info);
                result.put(normKey, info);
                count++;
            }
        }
        return new ArrayList<>(result.values());
    }

    private static int quantScore(String path) {
        String lower = path.toLowerCase(Locale.US);
        if (lower.contains("q4_k_m")) return 0;
        if (lower.contains("q4_0")) return 1;
        if (lower.contains("q4")) return 2;
        if (lower.contains("q5")) return 3;
        if (lower.contains("q3")) return 4;
        if (lower.contains("q2")) return 5;
        if (lower.contains("q6")) return 6;
        if (lower.contains("q8")) return 7;
        return 100;
    }

    private static void detectTemplate(ModelInfo info) {
        String text = (info.repoId + " " + info.fileName).toLowerCase(Locale.US);
        if (text.contains("qwen") || text.contains("chatglm") || text.contains("baichuan")) {
            info.language = text.contains("qwen3") ? "zh" : "zh";
            info.template = "qwen2";
        } else if (text.contains("phi")) {
            info.language = "en";
            info.template = "phi3";
        } else if (text.contains("gemma")) {
            info.language = "en";
            info.template = "gemma";
        } else if (text.contains("llama") || text.contains("mistral")) {
            info.language = "en";
            info.template = "llama3";
        } else {
            info.language = "en";
            info.template = "llama3";
        }
    }

    private static String normalizeKey(String repoId, String fileName) {
        String r = repoId == null ? "" : repoId.toLowerCase(Locale.US);
        String f = fileName == null ? "" : fileName.toLowerCase(Locale.US);
        if (f.endsWith(".gguf")) f = f.substring(0, f.length() - 5);
        return r + "/" + f;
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
