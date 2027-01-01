/*
 * 占星骰子 AstroDice — 本地模型管理器
 * Copyright (c) 2026 Criz
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.astrodice.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class ModelManager {

    private static final String PREFS = "astro_dice_prefs";
    private static final String KEY_CURRENT_MODEL = "current_model_id";

    private final Context context;
    private final SharedPreferences prefs;

    public ModelManager(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public File modelsDir() {
        File dir = new File(context.getFilesDir(), "models");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public File getModelFile(String id) {
        if (id == null || id.isEmpty()) return null;
        return new File(modelsDir(), id + ".gguf");
    }

    public File getTempFile(String id) {
        if (id == null || id.isEmpty()) return null;
        return new File(modelsDir(), id + ".gguf.tmp");
    }

    public String getCurrentModelId() {
        return prefs.getString(KEY_CURRENT_MODEL, null);
    }

    public void setCurrentModelId(String id) {
        prefs.edit().putString(KEY_CURRENT_MODEL, id).apply();
    }

    public File getCurrentModelFile() {
        return getModelFile(getCurrentModelId());
    }

    public List<InstalledModel> getInstalledModels() {
        List<InstalledModel> list = new ArrayList<>();
        File dir = modelsDir();
        File[] files = dir.listFiles();
        if (files == null) return list;
        for (File f : files) {
            if (f.isFile() && f.getName().endsWith(".gguf") && !f.getName().endsWith(".tmp")) {
                InstalledModel m = new InstalledModel();
                m.id = f.getName().replace(".gguf", "");
                m.name = m.id;
                m.sizeBytes = f.length();
                m.file = f;
                list.add(m);
            }
        }
        Collections.sort(list, new Comparator<InstalledModel>() {
            @Override
            public int compare(InstalledModel a, InstalledModel b) {
                return Long.compare(b.file.lastModified(), a.file.lastModified());
            }
        });
        return list;
    }

    public void deleteModel(String id) {
        File f = getModelFile(id);
        if (f != null && f.exists()) f.delete();
        File tmp = getTempFile(id);
        if (tmp != null && tmp.exists()) tmp.delete();
        if (id != null && id.equals(getCurrentModelId())) {
            setCurrentModelId(null);
        }
    }

    public static class InstalledModel {
        public String id;
        public String name;
        public long sizeBytes;
        public File file;
    }
}
