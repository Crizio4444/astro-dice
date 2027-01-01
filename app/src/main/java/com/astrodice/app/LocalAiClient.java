/*
 * 占星骰子 AstroDice — 本地 AI 客户端
 * Copyright (c) 2026 Criz
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.astrodice.app;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class LocalAiClient {

    private static final String MODEL_FILE = BuildConfig.DEFAULT_MODEL;
    private static final String MODEL_ASSET = "models/" + BuildConfig.DEFAULT_MODEL;
    private static final int MAX_TOKENS = 128;
    private static final float TEMPERATURE = 0.7f;
    private static final String[] STOP_SEQUENCES = {
            "<|im_end|>", "<|end|>", "<|im_start|>", "<|think|>", "<|/think|>",
            "<|eot_id|>", "<|end_of_text|>", "<|start_header_id|>", "<|end_header_id|>"
    };

    private final Context context;
    private final Handler handler;
    private final ExecutorService executor;

    private boolean modelLoaded = false;
    private boolean preparing = false;

    public interface Callback {
        void onResult(String text);
        void onError(String error);
    }

    public LocalAiClient(Context context) {
        this.context = context.getApplicationContext();
        this.handler = new Handler(Looper.getMainLooper());
        this.executor = Executors.newSingleThreadExecutor();
    }

    public boolean isModelReady() {
        return modelLoaded;
    }

    public boolean isPreparing() {
        return preparing;
    }

    public void ensureModel(final Callback callback) {
        if (modelLoaded) {
            callback.onResult("");
            return;
        }
        preparing = true;
        executor.execute(() -> {
            try {
                File modelFile = new File(context.getFilesDir(), MODEL_FILE);
                if (!modelFile.exists()) {
                    copyAssetModel(modelFile);
                }
                boolean ok = LlamaBridge.nativeLoadModel(modelFile.getAbsolutePath());
                modelLoaded = ok;
                preparing = false;
                final String error = ok ? null : "无法加载本地模型";
                handler.post(() -> {
                    if (error == null) callback.onResult("");
                    else callback.onError(error);
                });
            } catch (Exception e) {
                modelLoaded = false;
                preparing = false;
                final String err = e.getMessage() == null ? "模型准备失败" : e.getMessage();
                handler.post(() -> callback.onError(err));
            }
        });
    }

    public void generate(final String prompt, final Callback callback) {
        generate(prompt, callback, null);
    }

    public void generate(final String prompt, final Callback callback, final LlamaBridge.ProgressCallback progress) {
        final LlamaBridge.ProgressCallback mainProgress = progress == null ? null : new LlamaBridge.ProgressCallback() {
            @Override
            public void onProgress(int percent) {
                handler.post(() -> progress.onProgress(percent));
            }
        };
        if (!modelLoaded) {
            ensureModel(new Callback() {
                @Override
                public void onResult(String text) {
                    generate(prompt, callback, progress);
                }

                @Override
                public void onError(String error) {
                    callback.onError(error);
                }
            });
            return;
        }
        executor.execute(() -> {
            try {
                String result = LlamaBridge.nativeGenerate(prompt, MAX_TOKENS, TEMPERATURE, STOP_SEQUENCES, mainProgress);
                final String trimmed = result == null ? "" : result.trim();
                handler.post(() -> callback.onResult(trimmed));
            } catch (Exception e) {
                final String err = e.getMessage() == null ? "本地生成失败" : e.getMessage();
                handler.post(() -> callback.onError(err));
            }
        });
    }

    public void stop() {
        LlamaBridge.nativeStop();
    }

    public void unload() {
        LlamaBridge.nativeUnload();
        modelLoaded = false;
    }

    private void copyAssetModel(File outFile) throws Exception {
        AssetManager am = context.getAssets();
        try (InputStream in = am.open(MODEL_ASSET);
             FileOutputStream out = new FileOutputStream(outFile)) {
            copyStream(in, out);
            return;
        } catch (IOException ignored) {
        }

        FileOutputStream out = new FileOutputStream(outFile);
        boolean any = false;
        int idx = 0;
        while (true) {
            String partName = MODEL_ASSET + ".part" + idx;
            try (InputStream in = am.open(partName)) {
                copyStream(in, out);
                any = true;
            } catch (IOException e) {
                break;
            }
            idx++;
        }
        out.close();
        if (!any) {
            throw new IOException("Model asset not found: " + MODEL_ASSET);
        }
    }

    private void copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
    }
}
