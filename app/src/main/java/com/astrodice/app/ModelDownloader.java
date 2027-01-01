/*
 * 占星骰子 AstroDice — 模型下载器
 * Copyright (c) 2026 Criz
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.astrodice.app;

import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class ModelDownloader {

    public interface ProgressCallback {
        void onProgress(long downloaded, long total, int percent);
        void onComplete(File file);
        void onError(String error);
    }

    public static class Task {
        private final Thread thread;
        private volatile boolean cancelled = false;

        Task(Thread thread) { this.thread = thread; }

        public void cancel() {
            cancelled = true;
            thread.interrupt();
        }

        public boolean isCancelled() { return cancelled; }
    }

    public static Task download(final String url, final File tmpFile, final File finalFile,
                                 final long expectedSize, final ProgressCallback cb) {
        Thread t = new Thread(() -> {
            HttpURLConnection conn = null;
            FileOutputStream out = null;
            try {
                tmpFile.getParentFile().mkdirs();
                if (tmpFile.exists()) tmpFile.delete();
                conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                conn.setInstanceFollowRedirects(true);
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    postError(cb, "HTTP " + code);
                    return;
                }
                long total = expectedSize > 0 ? expectedSize : conn.getContentLengthLong();
                InputStream in = conn.getInputStream();
                out = new FileOutputStream(tmpFile);
                byte[] buf = new byte[8192];
                long downloaded = 0;
                int n;
                long lastReport = 0;
                while ((n = in.read(buf)) != -1) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new InterruptedException("Cancelled");
                    }
                    out.write(buf, 0, n);
                    downloaded += n;
                    if (downloaded - lastReport > 256 * 1024) {
                        lastReport = downloaded;
                        int pct = total > 0 ? (int) (downloaded * 100 / total) : 0;
                        postProgress(cb, downloaded, total, pct);
                    }
                }
                out.close();
                if (finalFile.exists()) finalFile.delete();
                if (!tmpFile.renameTo(finalFile)) {
                    postError(cb, "Rename failed");
                    return;
                }
                postComplete(cb, finalFile);
            } catch (Exception e) {
                if (tmpFile.exists()) tmpFile.delete();
                postError(cb, e.getMessage() == null ? "Download failed" : e.getMessage());
            } finally {
                try { if (out != null) out.close(); } catch (Exception ignored) {}
                if (conn != null) conn.disconnect();
            }
        });
        Task task = new Task(t);
        t.start();
        return task;
    }

    private static void postProgress(final ProgressCallback cb, final long downloaded, final long total, final int percent) {
        new Handler(Looper.getMainLooper()).post(() -> cb.onProgress(downloaded, total, percent));
    }

    private static void postComplete(final ProgressCallback cb, final File file) {
        new Handler(Looper.getMainLooper()).post(() -> cb.onComplete(file));
    }

    private static void postError(final ProgressCallback cb, final String error) {
        new Handler(Looper.getMainLooper()).post(() -> cb.onError(error));
    }
}
