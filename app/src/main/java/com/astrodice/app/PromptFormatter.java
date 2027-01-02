/*
 * 占星骰子 AstroDice — 本地模型对话模板格式化
 * Copyright (c) 2026 Criz
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.astrodice.app;

import org.json.JSONArray;
import org.json.JSONObject;

public final class PromptFormatter {

    private PromptFormatter() {}

    public static String detectTemplate(String modelId) {
        String text = (modelId == null ? "" : modelId).toLowerCase();
        if (text.contains("qwen3")) return "qwen3";
        if (text.contains("lfm") || text.contains("liquid")) return "lfm";
        if (text.contains("phi")) return "phi3";
        if (text.contains("gemma")) return "gemma";
        if (text.contains("qwen") || text.contains("chatglm") || text.contains("baichuan")) return "qwen2";
        return "llama3";
    }

    /** Format a single-turn prompt: system + user -> assistant. */
    public static String singleTurn(String template, String system, String user) {
        if ("llama3".equals(template)) {
            return "<|begin_of_text|><|start_header_id|>system<|end_header_id|>\n\n"
                    + system + "<|eot_id|>"
                    + "<|start_header_id|>user<|end_header_id|>\n\n" + user + "<|eot_id|>"
                    + "<|start_header_id|>assistant<|end_header_id|>\n\n";
        }
        if ("phi3".equals(template)) {
            return "<|system|>" + system + "<|end|>"
                    + "<|user|>" + user + "<|end|>"
                    + "<|assistant|>";
        }
        if ("gemma".equals(template)) {
            return "<start_of_turn>user\n" + system + "\n" + user + "<end_of_turn>\n"
                    + "<start_of_turn>model\n";
        }
        if ("lfm".equals(template)) {
            return system + "\n" + user + "\n";
        }
        // qwen3 / qwen2 / fallback
        String userSuffix = "";
        if ("qwen3".equals(template) && !user.trim().endsWith("/no_think") && !user.trim().endsWith("/think")) {
            userSuffix = " /no_think";
        }
        return "<|im_start|>system\n" + system + "<|im_end|>\n"
                + "<|im_start|>user\n" + user + userSuffix + "<|im_end|>\n"
                + "<|im_start|>assistant\n";
    }

    /** Format a multi-turn chat prompt from stored messages. */
    public static String chat(String template, String systemPrompt, JSONArray messages) {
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
            // qwen3 / qwen2 / fallback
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
}
