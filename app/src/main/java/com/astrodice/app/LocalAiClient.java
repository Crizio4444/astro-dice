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
import java.util.concurrent.atomic.AtomicBoolean;

public class LocalAiClient {

    private static final String BUILT_IN_MODEL_ID = BuildConfig.DEFAULT_MODEL.replace(".gguf", "");
    private static final String BUILT_IN_ASSET = "models/" + BuildConfig.DEFAULT_MODEL;
    private static final int DEFAULT_MAX_TOKENS = 128;
    private static final float TEMPERATURE = 0.7f;
    private static final long GENERATE_TIMEOUT_MS = 90000;
    private static final String[] STOP_SEQUENCES = {
            "<|im_end|>", "<|end|>", "<|im_start|>", "<|think|>", "<|/think|>",
            "<|eot_id|>", "<|end_of_text|>", "<|start_header_id|>", "<|end_header_id|>",
            "<end_of_turn>", "<start_of_turn>"
    };

    private final Context context;
    private final ModelManager modelManager;
    private final Handler handler;
    private final ExecutorService executor;

    private boolean modelLoaded = false;
    private boolean preparing = false;
    private final java.util.List<Callback> pendingCallbacks = new java.util.ArrayList<>();

    public interface Callback {
        void onResult(String text);
        void onError(String error);
    }

    public LocalAiClient(Context context, ModelManager modelManager) {
        this.context = context.getApplicationContext();
        this.modelManager = modelManager;
        this.handler = new Handler(Looper.getMainLooper());
        this.executor = Executors.newSingleThreadExecutor();
    }

    public boolean isModelReady() {
        return modelLoaded;
    }

    public boolean isPreparing() {
        return preparing;
    }

    public synchronized void ensureModel(final Callback callback) {
        if (modelLoaded) {
            callback.onResult("");
            return;
        }
        pendingCallbacks.add(callback);
        if (preparing) {
            return;
        }
        String currentId = modelManager.getCurrentModelId();
        if (currentId == null) {
            modelManager.setCurrentModelId(BUILT_IN_MODEL_ID);
            currentId = BUILT_IN_MODEL_ID;
        }
        final String modelId = currentId;
        final File modelFile = modelManager.getModelFile(modelId);
        if (modelFile == null) {
            pendingCallbacks.remove(callback);
            callback.onError("未选择本地模型");
            return;
        }
        preparing = true;
        executor.execute(() -> {
            String error = null;
            try {
                if (!modelFile.exists()) {
                    if (modelId.equals(BUILT_IN_MODEL_ID)) {
                        copyAssetModel(modelFile);
                    } else {
                        throw new IOException("模型文件不存在：" + modelFile.getName());
                    }
                }
                boolean ok = LlamaBridge.nativeLoadModel(modelFile.getAbsolutePath());
                modelLoaded = ok;
                if (!ok) error = "无法加载本地模型";
            } catch (Exception e) {
                modelLoaded = false;
                error = e.getMessage() == null ? "模型准备失败" : e.getMessage();
            }
            final String finalError = error;
            synchronized (LocalAiClient.this) {
                preparing = false;
                final java.util.List<Callback> listeners = new java.util.ArrayList<>(pendingCallbacks);
                pendingCallbacks.clear();
                handler.post(() -> {
                    for (Callback cb : listeners) {
                        if (finalError == null) cb.onResult("");
                        else cb.onError(finalError);
                    }
                });
            }
        });
    }

    public void generate(final String prompt, final int maxTokens, final Callback callback) {
        generate(prompt, maxTokens, callback, null);
    }

    public void generate(final String prompt, final int maxTokens, final Callback callback, final LlamaBridge.ProgressCallback progress) {
        final LlamaBridge.ProgressCallback mainProgress = progress == null ? null : new LlamaBridge.ProgressCallback() {
            @Override
            public void onProgress(int percent) {
                handler.post(() -> progress.onProgress(percent));
            }
        };
        final int tokens = Math.max(16, Math.min(maxTokens, 2048));
        if (!modelLoaded) {
            ensureModel(new Callback() {
                @Override
                public void onResult(String text) {
                    generate(prompt, tokens, callback, progress);
                }

                @Override
                public void onError(String error) {
                    callback.onError(error);
                }
            });
            return;
        }
        if (mainProgress != null) {
            handler.post(() -> mainProgress.onProgress(0));
        }
        final AtomicBoolean finished = new AtomicBoolean(false);
        executor.execute(() -> {
            try {
                String result = LlamaBridge.nativeGenerate(prompt, tokens, TEMPERATURE, STOP_SEQUENCES, mainProgress);
                if (finished.getAndSet(true)) return;
                final String trimmed = result == null ? "" : result.trim();
                handler.post(() -> callback.onResult(trimmed));
            } catch (Exception e) {
                if (finished.getAndSet(true)) return;
                final String err = e.getMessage() == null ? "本地生成失败" : e.getMessage();
                handler.post(() -> callback.onError(err));
            }
        });
        new Thread(() -> {
            try {
                Thread.sleep(GENERATE_TIMEOUT_MS);
            } catch (InterruptedException ignored) {
            }
            if (!finished.getAndSet(true)) {
                LlamaBridge.nativeStop();
                handler.post(() -> callback.onError("本地模型生成超时"));
            }
        }).start();
    }

    public void stop() {
        LlamaBridge.nativeStop();
    }

    public void unload() {
        LlamaBridge.nativeUnload();
        modelLoaded = false;
    }

    private void copyAssetModel(File outFile) throws Exception {
        outFile.getParentFile().mkdirs();
        AssetManager am = context.getAssets();
        try (InputStream in = am.open(BUILT_IN_ASSET);
             FileOutputStream out = new FileOutputStream(outFile)) {
            copyStream(in, out);
            return;
        } catch (IOException ignored) {
        }

        FileOutputStream out = new FileOutputStream(outFile);
        boolean any = false;
        int idx = 0;
        while (true) {
            String partName = BUILT_IN_ASSET + ".part" + idx;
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
            throw new IOException("Model asset not found: " + BUILT_IN_ASSET);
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
