/*
 * 占星骰子 AstroDice — 历史记录存储
 * Copyright (c) 2026 Criz
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.astrodice.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

public class HistoryStore {

    private static final String PREFS = "astro_dice_prefs";
    private static final String KEY_HISTORY = "history";
    private static final int HISTORY_LIMIT = 100;

    private final SharedPreferences sp;
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());

    public HistoryStore(Context context) {
        this.sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public JSONArray all() {
        return load();
    }

    public String add(String planet, String sign, String houseNum, String question) {
        try {
            JSONArray arr = load();
            JSONArray next = new JSONArray();
            JSONObject item = new JSONObject();
            String id = UUID.randomUUID().toString();
            item.put("id", id);
            item.put("time", timeFmt.format(new Date()));
            item.put("title", planet + " · " + sign + " · 第" + houseNum + "宫");
            item.put("question", question);
            item.put("planet", planet);
            item.put("sign", sign);
            item.put("house", houseNum);
            item.put("fav", false);
            item.put("ai_requested", false);
            next.put(item);
            int nonFavKept = 0;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject old = arr.optJSONObject(i);
                if (old == null) continue;
                if (old.optBoolean("fav", false)) {
                    next.put(old);
                } else if (nonFavKept < HISTORY_LIMIT - 1) {
                    next.put(old);
                    nonFavKept++;
                }
            }
            save(next);
            return id;
        } catch (Exception ignored) {
            return null;
        }
    }

    public void delete(String id) {
        if (id == null) return;
        try {
            JSONArray arr = load();
            JSONArray next = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null) continue;
                if (!id.equals(it.optString("id"))) next.put(it);
            }
            save(next);
        } catch (Exception ignored) {
        }
    }

    public void toggleFavorite(String id) {
        if (id == null) return;
        try {
            JSONArray arr = load();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it != null && id.equals(it.optString("id"))) {
                    it.put("fav", !it.optBoolean("fav", false));
                    break;
                }
            }
            save(arr);
        } catch (Exception ignored) {
        }
    }

    public int clearNonFavorites() {
        try {
            JSONArray arr = load();
            JSONArray next = new JSONArray();
            int removed = 0;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it != null && it.optBoolean("fav", false)) {
                    next.put(it);
                } else {
                    removed++;
                }
            }
            save(next);
            return removed;
        } catch (Exception ignored) {
            return 0;
        }
    }

    public void markAiRequested(String id) {
        if (id == null) return;
        try {
            JSONArray arr = load();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it != null && id.equals(it.optString("id"))) {
                    it.put("ai_requested", true);
                    break;
                }
            }
            save(arr);
        } catch (Exception ignored) {
        }
    }

    public void updateAi(String id, String ai) {
        if (id == null || ai == null || ai.isEmpty()) return;
        try {
            JSONArray arr = load();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it != null && id.equals(it.optString("id"))) {
                    it.put("ai", ai);
                    break;
                }
            }
            save(arr);
        } catch (Exception ignored) {
        }
    }

    private JSONArray load() {
        try {
            return new JSONArray(sp.getString(KEY_HISTORY, "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private void save(JSONArray arr) {
        sp.edit().putString(KEY_HISTORY, arr.toString()).apply();
    }
}
