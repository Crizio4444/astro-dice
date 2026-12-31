/*
 * 占星骰子 AstroDice — Word 导出
 * Copyright (c) 2026 Criz
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.astrodice.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class DocxExporter {

    private final RulesEngine rulesEngine;
    private final ChatStore chatStore;

    public DocxExporter(RulesEngine rulesEngine, ChatStore chatStore) {
        this.rulesEngine = rulesEngine;
        this.chatStore = chatStore;
    }

    public void generate(OutputStream out, Set<String> ids, JSONArray source) throws Exception {
        StringBuilder body = new StringBuilder();
        body.append("<w:p><w:pPr><w:pStyle w:val=\"Title\"/></w:pPr><w:r><w:t>")
                .append(escapeXml("占星骰子 · 收藏记录"))
                .append("</w:t></w:r></w:p>");
        for (int i = 0; i < source.length(); i++) {
            JSONObject it = source.optJSONObject(i);
            if (it == null || !it.optBoolean("fav", false)) continue;
            if (ids != null && !ids.contains(it.optString("id"))) continue;
            String title = it.optString("time") + "   " + it.optString("title");
            String question = it.optString("question");
            String content;
            try {
                String planet = it.optString("planet");
                String sign = it.optString("sign");
                String house = it.optString("house");
                String head = rulesEngine.buildHead(planet, sign, house, question);
                String combo = rulesEngine.ruleCombo(planet, sign, house);
                String ai = it.optString("ai");
                content = head + combo + (ai.isEmpty() ? "" : "\n\n【AI 综合】\n" + ai);
            } catch (Exception e) {
                content = it.optString("title") + "\n"
                        + (question.isEmpty() ? "" : "问：" + question + "\n")
                        + "（解读生成失败）";
            }
            body.append("<w:p><w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr><w:r><w:t>")
                    .append(escapeXml(title))
                    .append("</w:t></w:r></w:p>");
            if (!question.isEmpty()) {
                body.append("<w:p><w:r><w:t>")
                        .append(escapeXml("问：" + question))
                        .append("</w:t></w:r></w:p>");
            }
            for (String line : content.split("\n")) {
                if (line.trim().isEmpty()) continue;
                body.append("<w:p><w:r><w:t>")
                        .append(escapeXml(line))
                        .append("</w:t></w:r></w:p>");
            }
            // 追加该收藏的 AI 对话记录
            try {
                JSONObject session = chatStore.session(it.optString("id"));
                if (session != null) {
                    JSONArray messages = session.optJSONArray("messages");
                    if (messages != null && messages.length() > 0) {
                        body.append("<w:p><w:pPr><w:pStyle w:val=\"Heading2\"/></w:pPr><w:r><w:t>")
                                .append(escapeXml("【AI 对话记录】"))
                                .append("</w:t></w:r></w:p>");
                        for (int m = 0; m < messages.length(); m++) {
                            JSONObject msg = messages.optJSONObject(m);
                            if (msg == null) continue;
                            String role = msg.optString("role");
                            String prefix;
                            if ("user".equals(role)) prefix = "问：";
                            else if ("assistant".equals(role)) prefix = "答：";
                            else continue;
                            String text = prefix + msg.optString("content", "");
                            for (String line : text.split("\n")) {
                                if (line.trim().isEmpty()) continue;
                                body.append("<w:p><w:r><w:t>")
                                        .append(escapeXml(line))
                                        .append("</w:t></w:r></w:p>");
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }

        String documentXml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:body>" + body + "</w:body></w:document>";

        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zos.write(("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                    + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                    + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                    + "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                    + "</Types>").getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("_rels/.rels"));
            zos.write(("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                    + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>"
                    + "</Relationships>").getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("word/_rels/document.xml.rels"));
            zos.write(("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                    + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "</Relationships>").getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("word/document.xml"));
            zos.write(documentXml.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
    }

    private static String escapeXml(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 && c != '\t' && c != '\n' && c != '\r') continue;
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&apos;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }
}
