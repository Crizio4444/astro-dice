/*
 * 占星骰子 AstroDice — 模型源延迟探测
 * Copyright (c) 2026 Criz
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.astrodice.app;

import android.os.Handler;
import android.os.Looper;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public class SourceSelector {

    public interface Callback {
        void onResult(String source, int latencyMs);
        void onError(String error);
    }

    private static final int CONNECT_TIMEOUT = 3000;
    private static final int READ_TIMEOUT = 5000;
    private static final int PROBE_TIMEOUT_MS = 6000;

    public static void selectBestSource(final List<String> candidates, final Callback callback) {
        new Thread(() -> {
            ExecutorService executor = Executors.newFixedThreadPool(Math.max(2, candidates.size()));
            List<Future<ProbeResult>> futures = new ArrayList<>();
            for (final String base : candidates) {
                futures.add(executor.submit(new Callable<ProbeResult>() {
                    @Override
                    public ProbeResult call() {
                        return probe(base);
                    }
                }));
            }

            String bestSource = null;
            int bestLatency = Integer.MAX_VALUE;
            StringBuilder errors = new StringBuilder();
            try {
                for (int i = 0; i < futures.size(); i++) {
                    ProbeResult r;
                    try {
                        r = futures.get(i).get(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                    } catch (Exception e) {
                        r = new ProbeResult(candidates.get(i), -1, e.getClass().getSimpleName());
                    }
                    if (r.latencyMs >= 0) {
                        if (r.latencyMs < bestLatency) {
                            bestLatency = r.latencyMs;
                            bestSource = r.source;
                        }
                    } else {
                        if (errors.length() > 0) errors.append("; ");
                        errors.append(sourceName(r.source)).append(": ").append(r.error);
                    }
                }
            } finally {
                executor.shutdownNow();
            }

            final String finalBest = bestSource;
            final int finalLatency = bestLatency == Integer.MAX_VALUE ? -1 : bestLatency;
            final String finalErrors = errors.toString();
            new Handler(Looper.getMainLooper()).post(() -> {
                if (finalBest != null) {
                    callback.onResult(finalBest, finalLatency);
                } else {
                    callback.onError(finalErrors.isEmpty() ? "All sources unreachable" : finalErrors);
                }
            });
        }).start();
    }

    private static ProbeResult probe(String base) {
        long start = System.currentTimeMillis();
        HttpURLConnection conn = null;
        try {
            String sep = base.endsWith("/") ? "" : "/";
            URL url = new URL(base + sep + "api/models?limit=1");
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT);
            conn.setReadTimeout(READ_TIMEOUT);
            conn.setInstanceFollowRedirects(true);
            int code = conn.getResponseCode();
            if (code >= 200 && code < 300) {
                int latency = (int) (System.currentTimeMillis() - start);
                return new ProbeResult(base, latency, null);
            }
            return new ProbeResult(base, -1, "HTTP " + code);
        } catch (Exception e) {
            return new ProbeResult(base, -1, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String sourceName(String url) {
        if (url == null) return "?";
        if (url.contains("hf-mirror")) return "hf-mirror";
        if (url.contains("huggingface")) return "huggingface";
        return url;
    }

    private static class ProbeResult {
        final String source;
        final int latencyMs;
        final String error;

        ProbeResult(String source, int latencyMs, String error) {
            this.source = source;
            this.latencyMs = latencyMs;
            this.error = error;
        }
    }
}
