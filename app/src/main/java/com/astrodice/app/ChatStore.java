/*
 * 占星骰子 AstroDice — 聊天会话存储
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
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;

public class ChatStore {

    private static final String PREFS = "astro_dice_prefs";
    private static final String KEY_CHAT = "chat_sessions";
    private static final int MAX_SESSIONS = 100;
    private static final int MAX_MESSAGES_PER_SESSION = 300;

    private final SharedPreferences sp;
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());

    public ChatStore(Context context) {
        this.sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public boolean hasSession(String historyId) {
        return load().optJSONObject(historyId) != null;
    }

    public JSONArray messages(String historyId) {
        JSONObject session = load().optJSONObject(historyId);
        return session == null ? new JSONArray() : session.optJSONArray("messages");
    }

    public JSONObject session(String historyId) {
        return load().optJSONObject(historyId);
    }

    public void addMessage(String historyId, String title, String role, String content) {
        if (historyId == null || historyId.isEmpty() || role == null || content == null) return;
        try {
            JSONObject all = load();
            JSONObject session = all.optJSONObject(historyId);
            if (session == null) {
                session = new JSONObject();
                session.put("title", title == null || title.isEmpty() ? "对话" : title);
                session.put("time", timeFmt.format(new Date()));
                session.put("messages", new JSONArray());
                all.put(historyId, session);
            }
            JSONArray messages = session.optJSONArray("messages");
            if (messages == null) {
                messages = new JSONArray();
                session.put("messages", messages);
            }
            messages.put(new JSONObject().put("role", role).put("content", content).put("time", timeFmt.format(new Date())));
            while (messages.length() > MAX_MESSAGES_PER_SESSION) {
                // 保留 system 上下文，删除最早的用户/助手消息
                int removeAt = 1;
                while (removeAt < messages.length()) {
                    JSONObject m = messages.optJSONObject(removeAt);
                    if (m != null && !"system".equals(m.optString("role"))) break;
                    removeAt++;
                }
                if (removeAt >= messages.length()) removeAt = 1;
                JSONArray next = new JSONArray();
                for (int i = 0; i < messages.length(); i++) {
                    if (i != removeAt) next.put(messages.optJSONObject(i));
                }
                messages = next;
                session.put("messages", messages);
            }
            session.put("time", timeFmt.format(new Date()));
            all = trimSessions(all);
            save(all);
        } catch (Exception ignored) {
        }
    }

    public void ensureSystemContext(String historyId, String title, String systemContent) {
        if (historyId == null || historyId.isEmpty()) return;
        try {
            JSONObject all = load();
            JSONObject session = all.optJSONObject(historyId);
            if (session == null) {
                session = new JSONObject();
                session.put("title", title == null || title.isEmpty() ? "对话" : title);
                session.put("time", timeFmt.format(new Date()));
                session.put("messages", new JSONArray());
                all.put(historyId, session);
            }
            JSONArray messages = session.optJSONArray("messages");
            if (messages == null) {
                messages = new JSONArray();
                session.put("messages", messages);
            }
            // 如果第一条不是 system，则插入
            if (messages.length() == 0 || !"system".equals(messages.optJSONObject(0).optString("role"))) {
                JSONArray next = new JSONArray();
                next.put(new JSONObject().put("role", "system").put("content", systemContent));
                for (int i = 0; i < messages.length(); i++) next.put(messages.optJSONObject(i));
                session.put("messages", next);
                save(trimSessions(all));
            }
        } catch (Exception ignored) {
        }
    }

    public void delete(String historyId) {
        if (historyId == null || historyId.isEmpty()) return;
        try {
            JSONObject all = load();
            all.remove(historyId);
            save(all);
        } catch (Exception ignored) {
        }
    }

    public void deleteAll(Set<String> historyIds) {
        if (historyIds == null || historyIds.isEmpty()) return;
        try {
            JSONObject all = load();
            for (String id : historyIds) all.remove(id);
            save(all);
        } catch (Exception ignored) {
        }
    }

    public void clearAll() {
        save(new JSONObject());
    }

    public String toPrompt(String historyId, String systemPrompt, String template) {
        JSONArray messages = messages(historyId);
        if (messages.length() > 0) {
            JSONObject first = messages.optJSONObject(0);
            if (first != null && "system".equals(first.optString("role"))) {
                systemPrompt = first.optString("content", systemPrompt);
            }
        }
        StringBuilder sb = new StringBuilder();
        if ("llama3".equals(template)) {
            sb.append("<|begin_of_text|><|start_header_id|>system<|end_header_id|>\n\n")
              .append(systemPrompt).append("<|eot_id|>");
            for (int i = 0; i < messages.length(); i++) {
                JSONObject msg = messages.optJSONObject(i);
                if (msg == null) continue;
                String role = msg.optString("role");
                String content = msg.optString("content");
                if ("user".equals(role)) {
                    sb.append("<|start_header_id|>user<|end_header_id|>\n\n")
                      .append(content).append("<|eot_id|>");
                } else if ("assistant".equals(role)) {
                    sb.append("<|start_header_id|>assistant<|end_header_id|>\n\n")
                      .append(content).append("<|eot_id|>");
                }
            }
            sb.append("<|start_header_id|>assistant<|end_header_id|>\n\n");
        } else if ("phi3".equals(template)) {
            sb.append("<|system|>").append(systemPrompt).append("<|end|>");
            for (int i = 0; i < messages.length(); i++) {
                JSONObject msg = messages.optJSONObject(i);
                if (msg == null) continue;
                String role = msg.optString("role");
                String content = msg.optString("content");
                if ("user".equals(role)) {
                    sb.append("<|user|>").append(content).append("<|end|>");
                } else if ("assistant".equals(role)) {
                    sb.append("<|assistant|>").append(content).append("<|end|>");
                }
            }
            sb.append("<|assistant|>");
        } else if ("gemma".equals(template)) {
            sb.append("<start_of_turn>user\n").append(systemPrompt).append("<end_of_turn>\n");
            for (int i = 0; i < messages.length(); i++) {
                JSONObject msg = messages.optJSONObject(i);
                if (msg == null) continue;
                String role = msg.optString("role");
                String content = msg.optString("content");
                if ("user".equals(role)) {
                    sb.append("<start_of_turn>user\n").append(content).append("<end_of_turn>\n");
                } else if ("assistant".equals(role)) {
                    sb.append("<start_of_turn>model\n").append(content).append("<end_of_turn>\n");
                }
            }
            sb.append("<start_of_turn>model\n");
        } else if ("lfm".equals(template)) {
            sb.append(systemPrompt).append("\n");
            for (int i = 0; i < messages.length(); i++) {
                JSONObject msg = messages.optJSONObject(i);
                if (msg == null) continue;
                String role = msg.optString("role");
                String content = msg.optString("content");
                if ("user".equals(role) || "assistant".equals(role)) {
                    sb.append(content).append("\n");
                }
            }
        } else {
            sb.append("<|im_start|>system\n").append(systemPrompt).append("<|im_end|>\n");
            for (int i = 0; i < messages.length(); i++) {
                JSONObject msg = messages.optJSONObject(i);
                if (msg == null) continue;
                String role = msg.optString("role");
                String content = msg.optString("content");
                if ("user".equals(role)) {
                    sb.append("<|im_start|>user\n").append(content).append("<|im_end|>\n");
                } else if ("assistant".equals(role)) {
                    sb.append("<|im_start|>assistant\n").append(content).append("<|im_end|>\n");
                }
            }
            sb.append("<|im_start|>assistant\n");
        }
        return sb.toString();
    }

    private JSONObject load() {
        try {
            return new JSONObject(sp.getString(KEY_CHAT, "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private void save(JSONObject all) {
        sp.edit().putString(KEY_CHAT, all.toString()).apply();
    }

    private JSONObject trimSessions(JSONObject all) {
        if (all.length() <= MAX_SESSIONS) return all;
        // 按 time 字符串排序，删除最早的；简单做法：保留最近 MAX_SESSIONS 个
        // 由于 time 格式是 MM-dd HH:mm，字符串序近似时间序
        String[] keys = new String[all.length()];
        Iterator<String> it = all.keys();
        int i = 0;
        while (it.hasNext()) keys[i++] = it.next();
        java.util.Arrays.sort(keys, (a, b) -> {
            String ta = all.optJSONObject(a).optString("time", "");
            String tb = all.optJSONObject(b).optString("time", "");
            return ta.compareTo(tb);
        });
        JSONObject trimmed = new JSONObject();
        int start = Math.max(0, keys.length - MAX_SESSIONS);
        for (int j = start; j < keys.length; j++) {
            try {
                trimmed.put(keys[j], all.optJSONObject(keys[j]));
            } catch (Exception ignored) {
            }
        }
        return trimmed;
    }
}
