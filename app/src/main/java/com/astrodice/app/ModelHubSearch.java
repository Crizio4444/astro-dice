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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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
    public static final String MODELSCOPE = "https://www.modelscope.cn";
    private static final String[] SOURCE_ORDER = {MODELSCOPE, HF_MIRROR, HF};
    private static final int MAX_REPOS = 5;
    private static final int MAX_FILES_PER_REPO = 1;

    public static void search(final List<String> keywords, final String preferredSource,
                              final Callback callback) {
        new Thread(() -> {
            boolean hasPreferred = preferredSource != null && preferredSource.startsWith("http");
            List<String> order = new ArrayList<>();
            if (hasPreferred) {
                order.add(preferredSource);
            }
            for (String base : SOURCE_ORDER) {
                if (!order.contains(base)) order.add(base);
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

    public static String sourceName(String url) {
        if (url == null) return "?";
        if (url.contains("hf-mirror")) return "hf-mirror";
        if (url.contains("huggingface")) return "huggingface";
        if (url.contains("modelscope")) return "modelscope";
        return url;
    }

    private static List<ModelInfo> searchOnSource(String baseUrl, List<String> keywords) throws Exception {
        if (baseUrl.contains("modelscope")) {
            return searchModelScope(keywords);
        }
        return searchHuggingFace(baseUrl, keywords);
    }

    private static List<ModelInfo> searchHuggingFace(String baseUrl, List<String> keywords) throws Exception {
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
                info.sizeBytes = 0;
                info.downloadUrl = baseUrl + "/" + modelId + "/resolve/main/" + path;
                info.source = baseUrl;
                detectTemplate(info);
                result.put(normKey, info);
                count++;
            }
        }
        return new ArrayList<>(result.values());
    }

    private static List<ModelInfo> searchModelScope(List<String> keywords) throws Exception {
        LinkedHashMap<String, JSONObject> repos = new LinkedHashMap<>();
        for (String kw : keywords) {
            if (kw == null || kw.trim().isEmpty()) continue;
            String firstToken = kw.trim().split("\\s+")[0];
            if (firstToken.isEmpty()) continue;
            String body = "{\"page_number\":1,\"page_size\":10,\"Name\":\"" + escapeJson(firstToken) + "\"}";
            String json = httpPutJson(MODELSCOPE + "/api/v1/models", body);
            JSONObject root = new JSONObject(json);
            JSONObject data = root.optJSONObject("Data");
            if (data == null) continue;
            JSONArray arr = data.optJSONArray("Models");
            if (arr == null) continue;
            for (int i = 0; i < arr.length() && repos.size() < MAX_REPOS; i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null) continue;
                String owner = obj.optString("Path", "");
                String name = obj.optString("Name", "");
                if (owner.isEmpty() || name.isEmpty()) continue;
                String repoId = owner + "/" + name;
                if (!repos.containsKey(repoId)) {
                    repos.put(repoId, obj);
                }
            }
        }

        LinkedHashMap<String, ModelInfo> result = new LinkedHashMap<>();
        for (JSONObject obj : repos.values()) {
            String owner = obj.optString("Path", "");
            String name = obj.optString("Name", "");
            if (owner.isEmpty() || name.isEmpty()) continue;
            String repoId = owner + "/" + name;
            String listUrl = MODELSCOPE + "/api/v1/models/" + owner + "/" + name + "/repo/files?Recursive=true";
            String listJson = httpGet(listUrl);
            JSONObject listRoot = new JSONObject(listJson);
            JSONObject listData = listRoot.optJSONObject("Data");
            if (listData == null) continue;
            JSONArray files = listData.optJSONArray("Files");
            if (files == null) continue;

            java.util.LinkedHashMap<String, Long> pathToSize = new java.util.LinkedHashMap<>();
            for (int i = 0; i < files.length(); i++) {
                JSONObject f = files.optJSONObject(i);
                if (f == null) continue;
                String path = f.optString("Path", "");
                if (path.toLowerCase(Locale.US).endsWith(".gguf")) {
                    pathToSize.put(path, f.optLong("Size", 0L));
                }
            }
            if (pathToSize.isEmpty()) continue;

            List<String> ggufPaths = new ArrayList<>(pathToSize.keySet());
            java.util.Collections.sort(ggufPaths, (a, b) -> {
                int sa = quantScore(a);
                int sb = quantScore(b);
                if (sa != sb) return sa - sb;
                return a.compareTo(b);
            });

            int count = 0;
            for (String path : ggufPaths) {
                if (count >= MAX_FILES_PER_REPO) break;
                String normKey = normalizeKey(repoId, path);
                if (result.containsKey(normKey)) continue;
                String encodedPath = path.contains("/") ? encodePath(path) : URLEncoder.encode(path, "UTF-8").replace("+", "%20");
                ModelInfo info = new ModelInfo();
                info.repoId = repoId;
                info.fileName = path;
                info.id = sanitizeId(repoId + "_" + path.replace(".gguf", ""));
                info.name = new java.io.File(path).getName().replace(".gguf", "");
                info.sizeBytes = pathToSize.getOrDefault(path, 0L);
                info.downloadUrl = MODELSCOPE + "/models/" + owner + "/" + name + "/resolve/master/" + encodedPath;
                info.source = MODELSCOPE;
                detectTemplate(info);
                result.put(normKey, info);
                count++;
            }
        }
        return new ArrayList<>(result.values());
    }

    private static String encodePath(String path) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (String part : path.split("/")) {
            if (sb.length() > 0) sb.append("/");
            sb.append(URLEncoder.encode(part, "UTF-8").replace("+", "%20"));
        }
        return sb.toString();
    }

    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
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
        String text = readSafe(stream);
        if (code < 200 || code >= 300) {
            throw new RuntimeException("HTTP " + code + ": " + text.trim());
        }
        return text;
    }

    private static String httpPutJson(String urlStr, String body) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("PUT");
        conn.setDoOutput(true);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(20000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        byte[] payload = body.getBytes(StandardCharsets.UTF_8);
        conn.setFixedLengthStreamingMode(payload.length);
        try (OutputStream out = conn.getOutputStream()) {
            out.write(payload);
        }
        int code = conn.getResponseCode();
        InputStream stream = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
        String text = readSafe(stream);
        if (code < 200 || code >= 300) {
            throw new RuntimeException("HTTP " + code + ": " + text.trim());
        }
        return text;
    }

    private static String readSafe(InputStream stream) throws Exception {
        if (stream == null) return "";
        byte[] bytes = readAllBytes(stream);
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE);
        return decoder.decode(ByteBuffer.wrap(bytes)).toString();
    }

    private static byte[] readAllBytes(InputStream stream) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = stream.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static void postResult(final Callback callback, final List<ModelInfo> result, final String sourceUsed) {
        new Handler(Looper.getMainLooper()).post(() -> callback.onResult(result, sourceUsed));
    }

    private static void postError(final Callback callback, final String error) {
        new Handler(Looper.getMainLooper()).post(() -> callback.onError(error));
    }
}
