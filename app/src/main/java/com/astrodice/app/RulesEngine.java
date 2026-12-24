/*
 * 占星骰子 AstroDice — 规则引擎
 * Copyright (c) 2026 Criz
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.astrodice.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

public class RulesEngine {

    public static final String[] PLANETS = {
            "太阳", "月亮", "水星", "金星", "火星", "木星",
            "土星", "天王星", "海王星", "冥王星", "莉莉丝", "普里阿普斯"
    };
    public static final String[] SIGNS = {
            "白羊座", "金牛座", "双子座", "巨蟹座", "狮子座", "处女座",
            "天秤座", "天蝎座", "射手座", "摩羯座", "水瓶座", "双鱼座"
    };
    public static final int HOUSE_COUNT = 12;

    private static final String[] ASPECT_NAMES =
            {"合相", "邻宫", "六合", "刑", "拱", "梅花", "冲", "梅花", "拱", "刑", "六合", "邻宫"};

    private static final String CUSTOM_RULES_FILE = "custom_rules.json";

    private final Context context;
    private final File customFile;
    private JSONObject rules;
    private String loadError;
    private Map<String, JSONObject> planetMap, signMap, houseMap;
    private Map<String, Integer> planetIndex, signIndex;
    private Map<String, String> dignityMatrix;
    private String[][] aspectNameMatrix;
    private int[][] aspectDegreeMatrix;

    public RulesEngine(Context context) {
        this.context = context;
        this.customFile = context.getFileStreamPath(CUSTOM_RULES_FILE);
    }

    public boolean isLoaded() {
        return rules != null;
    }

    public JSONObject rules() {
        return rules;
    }

    public String getLoadError() {
        return loadError;
    }

    public boolean hasCustomRules() {
        return customFile.exists();
    }

    public void load() {
        String json = null;
        // 优先加载占星师自定义规则
        if (customFile.exists()) {
            try {
                json = readAll(context.openFileInput(CUSTOM_RULES_FILE));
            } catch (Exception ignored) {
            }
            if (json != null) {
                try {
                    rules = new JSONObject(json);
                    buildCache();
                    return;
                } catch (Exception e) {
                    loadError = "自定义规则文件无效（" + e.getMessage() + "），已使用内置规则";
                }
            }
        }
        // 回退到 assets/rules.json
        json = null;
        try {
            json = readAll(context.getAssets().open("rules.json"));
        } catch (Exception ignored) {
        }
        if (json != null) {
            try {
                rules = new JSONObject(json);
                buildCache();
                return;
            } catch (Exception e) {
                if (loadError == null) loadError = "";
                loadError += (loadError.isEmpty() ? "" : "\n")
                        + "规则文件无效（" + e.getMessage() + "），已使用内置简版规则";
            }
        } else {
            if (loadError == null) loadError = "";
            loadError += (loadError.isEmpty() ? "" : "\n")
                    + "规则文件缺失，已使用内置简版规则";
        }
        rules = fallbackRules();
        try {
            buildCache();
        } catch (Exception ignored) {
        }
    }

    /**
     * 导入自定义规则。先校验结构，通过后再写入本地文件并生效。
     * @return 错误信息；成功返回 null
     */
    public String setCustomRules(String json) {
        if (json == null || json.trim().isEmpty()) {
            return "规则内容为空";
        }
        try {
            JSONObject candidate = new JSONObject(json);
            validateRules(candidate);
            try (OutputStream out = context.openFileOutput(CUSTOM_RULES_FILE, Context.MODE_PRIVATE)) {
                out.write(candidate.toString().getBytes(StandardCharsets.UTF_8));
            }
            rules = candidate;
            buildCache();
            loadError = null;
            return null;
        } catch (Exception e) {
            return e.getMessage();
        }
    }

    public void clearCustomRules() {
        if (customFile.exists()) {
            customFile.delete();
        }
        load();
    }

    public void exportCustomRules(OutputStream out) throws Exception {
        if (!customFile.exists()) {
            throw new Exception("没有自定义规则");
        }
        try (InputStream in = context.openFileInput(CUSTOM_RULES_FILE)) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        }
    }

    // ---------- 解读（本地规则） ----------

    public String buildHead(String planet, String sign, String houseNum, String question) throws Exception {
        String tpl = rules.getString("template");
        int cut = tpl.indexOf("{combo}");
        String head = fill(cut >= 0 ? tpl.substring(0, cut) : tpl, planet, sign, houseNum, question);
        if (cut < 0) head += "\n\n";
        return head;
    }

    public String ruleCombo(String planet, String sign, String houseNum) throws Exception {
        JSONObject p = planetMap.get(planet);
        JSONObject s = signMap.get(sign);
        JSONObject h = houseMap.get(houseNum);
        if (p == null || s == null || h == null) {
            throw new Exception("rules.json 缺少骰面条目：" + planet + "/" + sign + "/第" + houseNum + "宫");
        }
        String key = planet + "|" + sign + "|" + houseNum + "宫";
        JSONObject ov = rules.optJSONObject("overrides");
        if (ov != null && ov.has(key)) return ov.getString(key);
        String pKw = p.optString("kw", joinKeywords(p.optJSONArray("keywords")));
        String sKw = s.optString("kw", "");
        String hKw = h.optString("kw", "");
        String ps = planetSignKeyword(planet, sign);
        String ph = planetHouseKeyword(planet, houseNum);
        String sh = signHouseKeyword(sign, houseNum);
        StringBuilder combo = new StringBuilder();
        combo.append("「").append(planet).append("」在").append(sign)
                .append("，落于第").append(houseNum).append("宫——")
                .append(pKw).append("之流遇").append(sKw).append("之境，归于")
                .append(hKw).append("之域。");
        if (!ps.isEmpty()) combo.append("行星落座：").append(ps).append("。");
        if (!ph.isEmpty()) combo.append("行星落宫：").append(ph).append("。");
        if (!sh.isEmpty()) combo.append("星座宫位：").append(sh).append("。");
        return combo.toString();
    }

    public String dignityLine(String planet, String sign) {
        String st = dignityStatus(planet, sign);
        return planet + "在" + sign + "：" + st + "——" + dignityNote(st);
    }

    public String aspectLine(String sign, int house) {
        String name = aspectName(sign, house);
        return sign + "与第" + house + "宫成" + name + "（" + aspectDegree(sign, house) + "°）：" + aspectNote(name);
    }

    public String buildAiPrompt(String planet, String sign, String houseNum, String question, String reference) throws Exception {
        JSONObject p = planetMap.get(planet);
        JSONObject s = signMap.get(sign);
        JSONObject h = houseMap.get(houseNum);
        if (p == null || s == null || h == null) {
            throw new Exception("rules.json 缺少骰面条目：" + planet + "/" + sign + "/第" + houseNum + "宫");
        }
        StringBuilder sb = new StringBuilder();
        if (!question.isEmpty()) sb.append("问：").append(question).append('\n');
        sb.append("【骰面】").append(planet).append(" · ").append(sign).append(" · 第").append(houseNum).append("宫\n");
        sb.append("【关键词】").append(p.optString("kw", "")).append(" · ")
                .append(s.optString("kw", "")).append(" · ").append(h.optString("kw", "")).append('\n');
        sb.append("【星座其他关键词】").append(joinKeywords(s.optJSONArray("keywords"))).append('\n');
        sb.append("【水性】").append(planet).append("——");
        String water = p.optString("water", "");
        sb.append(water.isEmpty() ? p.optString("core", "") : water).append('\n');
        sb.append("【流法】").append(sign).append("（").append(s.optString("element", ""))
                .append("·").append(s.optString("mode", "")).append("），流水")
                .append(s.optString("phase", "")).append("：").append(s.optString("style", "")).append('\n');
        sb.append("【归处】").append(h.optString("name", "")).append("，流水")
                .append(h.optString("phase", "")).append("：").append(h.optString("domain", "")).append('\n');
        sb.append("【宫主星】").append(h.optString("ruler", "")).append('\n');
        sb.append("【行星落座关键词】").append(planetSignKeyword(planet, sign)).append('\n');
        sb.append("【行星落宫关键词】").append(planetHouseKeyword(planet, houseNum)).append('\n');
        sb.append("【星座宫位关键词】").append(signHouseKeyword(sign, houseNum)).append('\n');
        sb.append("【参考断语】").append(reference);
        return sb.toString();
    }

    public JSONObject planet(String name) {
        return planetMap.get(name);
    }

    public JSONObject sign(String name) {
        return signMap.get(name);
    }

    public JSONObject house(String num) {
        return houseMap.get(num);
    }

    // ---------- 内部方法 ----------

    private String fill(String tpl, String planet, String sign, String houseNum, String question) throws Exception {
        JSONObject p = planetMap.get(planet);
        JSONObject s = signMap.get(sign);
        JSONObject h = houseMap.get(houseNum);
        if (p == null || s == null || h == null) {
            throw new Exception("rules.json 缺少骰面条目：" + planet + "/" + sign + "/第" + houseNum + "宫");
        }
        int house = Integer.parseInt(houseNum);
        return tpl
                .replace("{question}", question.isEmpty() ? "" : "问：" + question + "\n\n")
                .replace("{planet}", planet)
                .replace("{planet_core}", p.optString("core", ""))
                .replace("{planet_water}", p.optString("water", ""))
                .replace("{planet_keywords}", joinKeywords(p.optJSONArray("keywords")))
                .replace("{planet_kw}", p.optString("kw", joinKeywords(p.optJSONArray("keywords"))))
                .replace("{sign}", sign)
                .replace("{sign_element}", s.optString("element", ""))
                .replace("{sign_mode}", s.optString("mode", ""))
                .replace("{sign_style}", s.optString("style", ""))
                .replace("{sign_phase}", s.optString("phase", ""))
                .replace("{sign_kw}", s.optString("kw", ""))
                .replace("{sign_keywords}", joinKeywords(s.optJSONArray("keywords")))
                .replace("{house}", houseNum)
                .replace("{house_name}", h.optString("name", ""))
                .replace("{house_domain}", h.optString("domain", ""))
                .replace("{house_phase}", h.optString("phase", ""))
                .replace("{house_kw}", h.optString("kw", ""))
                .replace("{house_ruler}", h.optString("ruler", ""))
                .replace("{dignity}", dignityLine(planet, sign))
                .replace("{aspect}", aspectLine(sign, house))
                .replace("{planet_sign_kw}", planetSignKeyword(planet, sign))
                .replace("{planet_house_kw}", planetHouseKeyword(planet, houseNum))
                .replace("{sign_house_kw}", signHouseKeyword(sign, houseNum));
    }

    private String dignityStatus(String planet, String sign) {
        String st = dignityMatrix.get(planet + "|" + sign);
        return st == null ? "平" : st;
    }

    private String computeDignity(String planet, String sign) {
        JSONObject dignity = rules.optJSONObject("dignity");
        if (dignity == null) return "平";
        JSONObject d = dignity.optJSONObject(planet);
        if (d == null) return "平";
        if (hasString(d.optJSONArray("domicile"), sign)) return "入庙";
        if (sign.equals(d.optString("exaltation", ""))) return "擢升";
        if (hasString(d.optJSONArray("detriment"), sign)) return "失势";
        if (sign.equals(d.optString("fall", ""))) return "落陷";
        return "平";
    }

    private String dignityNote(String st) {
        JSONObject notes = rules.optJSONObject("dignityNotes");
        String note = notes == null ? "" : notes.optString(st, "");
        return note.isEmpty() ? defaultDignityNote(st) : note;
    }

    private static String defaultDignityNote(String st) {
        if ("入庙".equals(st)) return "得势：水在自家河道，助力天然，放手去流。";
        if ("擢升".equals(st)) return "得势：水被高高托起，势能正盛，宜乘势而上。";
        if ("失势".equals(st)) return "受制：水入陌生河床，处处别扭，宜减速慎行。";
        if ("落陷".equals(st)) return "受制：水势低徊无力，先固本蓄力，勿强求。";
        return "无奇：水性如常，顺逆皆看流法与归处的配合。";
    }

    private String aspectName(String sign, int house) {
        Integer si = signIndex.get(sign);
        return aspectNameMatrix[si == null ? indexOf(SIGNS, sign) : si][house - 1];
    }

    private int aspectDegree(String sign, int house) {
        Integer si = signIndex.get(sign);
        return aspectDegreeMatrix[si == null ? indexOf(SIGNS, sign) : si][house - 1];
    }

    private String aspectNote(String name) {
        JSONObject notes = rules.optJSONObject("aspectNotes");
        String note = notes == null ? "" : notes.optString(name, "");
        return note.isEmpty() ? defaultAspectNote(name) : note;
    }

    private String planetSignKeyword(String planet, String sign) {
        JSONObject k = rules.optJSONObject("planetSignKeywords");
        return k == null ? "" : k.optString(planet + "|" + sign, "");
    }

    private String planetHouseKeyword(String planet, String houseNum) {
        JSONObject k = rules.optJSONObject("planetHouseKeywords");
        return k == null ? "" : k.optString(planet + "|" + houseNum + "宫", "");
    }

    private String signHouseKeyword(String sign, String houseNum) {
        JSONObject k = rules.optJSONObject("signHouseKeywords");
        return k == null ? "" : k.optString(sign + "|" + houseNum + "宫", "");
    }

    private static String defaultAspectNote(String name) {
        if ("合相".equals(name)) return "同位共振：流法与归处同境，现路即去路，一顺百顺。";
        if ("邻宫".equals(name)) return "相邻相承：只差一境，顺势微调即达。";
        if ("六合".equals(name)) return "六合相扶：来去相就，水到渠成。";
        if ("刑".equals(name)) return "刑克相顶：流法与归处相别，过程有摩擦，宜绕行缓图。";
        if ("拱".equals(name)) return "拱照同气：流法与归处相和，来去皆顺。";
        if ("冲".equals(name)) return "对冲相张：流法与归处正对，张力最大，成在破立之间的平衡。";
        return "梅花相错：流法与归处错开半境，需调整适应，勿硬拧。";
    }

    // ---------- 缓存与校验 ----------

    private void buildCache() throws Exception {
        validateRules(rules);
        dignityMatrix = new HashMap<>();
        for (String planet : PLANETS) {
            for (String sign : SIGNS) {
                dignityMatrix.put(planet + "|" + sign, computeDignity(planet, sign));
            }
        }
        aspectNameMatrix = new String[SIGNS.length][HOUSE_COUNT];
        aspectDegreeMatrix = new int[SIGNS.length][HOUSE_COUNT];
        for (int s = 0; s < SIGNS.length; s++) {
            for (int house = 1; house <= HOUSE_COUNT; house++) {
                int d = ((house - (s + 1)) % 12 + 12) % 12;
                aspectNameMatrix[s][house - 1] = ASPECT_NAMES[d];
                aspectDegreeMatrix[s][house - 1] = Math.min(d, 12 - d) * 30;
            }
        }
    }

    private void validateRules(JSONObject r) throws Exception {
        JSONObject planets = r.optJSONObject("planets");
        if (planets == null) throw new Exception("rules.json 缺少 planets");
        JSONObject signs = r.optJSONObject("signs");
        if (signs == null) throw new Exception("rules.json 缺少 signs");
        JSONObject houses = r.optJSONObject("houses");
        if (houses == null) throw new Exception("rules.json 缺少 houses");
        planetMap = new HashMap<>();
        planetIndex = new HashMap<>();
        for (int i = 0; i < PLANETS.length; i++) {
            JSONObject o = planets.optJSONObject(PLANETS[i]);
            if (o == null) throw new Exception("rules.json 缺少 planets." + PLANETS[i]);
            planetMap.put(PLANETS[i], o);
            planetIndex.put(PLANETS[i], i);
        }
        signMap = new HashMap<>();
        signIndex = new HashMap<>();
        for (int i = 0; i < SIGNS.length; i++) {
            JSONObject o = signs.optJSONObject(SIGNS[i]);
            if (o == null) throw new Exception("rules.json 缺少 signs." + SIGNS[i]);
            signMap.put(SIGNS[i], o);
            signIndex.put(SIGNS[i], i);
        }
        houseMap = new HashMap<>();
        for (int i = 1; i <= HOUSE_COUNT; i++) {
            String k = String.valueOf(i);
            JSONObject o = houses.optJSONObject(k);
            if (o == null) throw new Exception("rules.json 缺少 houses." + k);
            houseMap.put(k, o);
        }
        if (r.optString("template", "").isEmpty()) throw new Exception("rules.json 缺少 template");
        validateDignityRefs();
        validateOverrideKeys();
    }

    private void validateDignityRefs() throws Exception {
        JSONObject dignity = rules.optJSONObject("dignity");
        if (dignity == null) return;
        Iterator<String> it = dignity.keys();
        while (it.hasNext()) {
            String planet = it.next();
            if (!planetMap.containsKey(planet)) {
                throw new Exception("rules.json dignity 含未知行星：" + planet);
            }
            JSONObject d = dignity.optJSONObject(planet);
            if (d == null) continue;
            checkSignList(d.optJSONArray("domicile"), planet, "domicile");
            checkSign(d.optString("exaltation", ""), planet, "exaltation");
            checkSignList(d.optJSONArray("detriment"), planet, "detriment");
            checkSign(d.optString("fall", ""), planet, "fall");
        }
    }

    private void checkSignList(JSONArray arr, String planet, String field) throws Exception {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            checkSign(arr.optString(i), planet, field);
        }
    }

    private void checkSign(String sign, String planet, String field) throws Exception {
        if (!sign.isEmpty() && !signMap.containsKey(sign)) {
            throw new Exception("rules.json dignity." + planet + "." + field + " 含未知星座：" + sign);
        }
    }

    private void validateOverrideKeys() throws Exception {
        JSONObject ov = rules.optJSONObject("overrides");
        if (ov == null) return;
        Iterator<String> it = ov.keys();
        while (it.hasNext()) {
            String key = it.next();
            String[] parts = key.split("\\|", -1);
            if (parts.length != 3) throw new Exception("rules.json overrides 键格式错误（应为 行星|星座|N宫）：" + key);
            if (!planetMap.containsKey(parts[0])) throw new Exception("rules.json overrides 含未知行星：" + key);
            if (!signMap.containsKey(parts[1])) throw new Exception("rules.json overrides 含未知星座：" + key);
            if (!parts[2].matches("(?:[1-9]|1[0-2])宫")) {
                throw new Exception("rules.json overrides 宫位写法错误（应为 1宫~12宫）：" + key);
            }
        }
    }

    // ---------- 兜底规则 ----------

    private static JSONObject fallbackRules() {
        JSONObject r = new JSONObject();
        try {
            JSONObject p = new JSONObject()
                    .put("太阳", entry("自我与生命力", "凝水")).put("月亮", entry("情绪与安全感", "静水"))
                    .put("水星", entry("思维与沟通", "潜流")).put("金星", entry("爱情与价值观", "圆流"))
                    .put("火星", entry("行动与欲望", "奔涌")).put("木星", entry("幸运与扩张", "浩荡"))
                    .put("土星", entry("责任与考验", "凝止")).put("天王星", entry("突变与自由", "激变"))
                    .put("海王星", entry("幻想与灵性", "漫融")).put("冥王星", entry("转化与权力", "潜压"))
                    .put("莉莉丝", entry("本能与禁忌", "暗涌")).put("普里阿普斯", entry("繁衍与丰饶", "明流"));
            JSONObject s = new JSONObject()
                    .put("白羊座", sign("火象", "基本宫", "冲动之水涌出泉眼", "涌出", new JSONArray().put("冲动").put("开创").put("直率")))
                    .put("金牛座", sign("土象", "固定宫", "稳水聚成深潭", "聚潭", new JSONArray().put("稳定").put("蓄积").put("务实")))
                    .put("双子座", sign("风象", "变动宫", "内流水分岔通达", "分流", new JSONArray().put("灵活").put("沟通").put("多变")))
                    .put("巨蟹座", sign("水象", "基本宫", "静水回流归根", "归根", new JSONArray().put("滋养").put("守护").put("情感")))
                    .put("狮子座", sign("火象", "固定宫", "众水汇聚成阔面", "汇聚", new JSONArray().put("光芒").put("自信").put("展现")))
                    .put("处女座", sign("土象", "变动宫", "细水内流滋养", "内流", new JSONArray().put("细致").put("服务").put("修整")))
                    .put("天秤座", sign("风象", "基本宫", "水面平流如镜", "平流", new JSONArray().put("平衡").put("关系").put("协调")))
                    .put("天蝎座", sign("水象", "固定宫", "深水潜渊暗涌", "潜渊", new JSONArray().put("深刻").put("转化").put("隐秘")))
                    .put("射手座", sign("火象", "变动宫", "惯性之水跌落成瀑", "瀑布", new JSONArray().put("自由").put("探索").put("信念")))
                    .put("摩羯座", sign("土象", "基本宫", "静水凝止成潭", "水潭", new JSONArray().put("坚韧").put("结构").put("责任")))
                    .put("水瓶座", sign("风象", "固定宫", "冲击之水汇入大海", "入海", new JSONArray().put("革新").put("独立").put("未来")))
                    .put("双鱼座", sign("水象", "变动宫", "漫延之水化作海浪", "海浪", new JSONArray().put("融合").put("灵性").put("慈悲")));
            JSONObject hd = new JSONObject()
                    .put("1", house("第1宫·命宫", "自我形象", "泉源", "火星")).put("2", house("第2宫·财帛宫", "金钱与价值", "聚潭", "金星"))
                    .put("3", house("第3宫·兄弟宫", "沟通与学习", "分流", "水星")).put("4", house("第4宫·田宅宫", "家庭与归属", "归根", "月亮"))
                    .put("5", house("第5宫·子女宫", "恋爱与创作", "汇聚", "太阳")).put("6", house("第6宫·奴仆宫", "工作与健康", "内流", "水星"))
                    .put("7", house("第7宫·夫妻宫", "伴侣与合作", "平流", "金星")).put("8", house("第8宫·疾厄宫", "深层转化", "潜渊", "冥王星"))
                    .put("9", house("第9宫·迁移宫", "远行与信念", "瀑布", "木星")).put("10", house("第10宫·官禄宫", "事业与名望", "深潭", "土星"))
                    .put("11", house("第11宫·福德宫", "朋友与理想", "入海", "天王星")).put("12", house("第12宫·玄秘宫", "潜意识与隐秘", "浪潮", "海王星"));
            r.put("planets", p).put("signs", s).put("houses", hd)
                    .put("overrides", new JSONObject())
                    .put("planetSignKeywords", new JSONObject())
                    .put("planetHouseKeywords", new JSONObject())
                    .put("signHouseKeywords", new JSONObject())
                    .put("template",
                            "{question}【骰面】{planet} · {sign} · 第{house}宫\n\n"
                                    + "{planet}是{planet_kw}之水，流入{sign}的{sign_kw}之境，最终归于第{house}宫的{house_kw}之域。"
                                    + "宫主星{house_ruler}守其归处。\n"
                                    + "行星落座：{planet_sign_kw}\n"
                                    + "行星落宫：{planet_house_kw}\n"
                                    + "星座宫位：{sign_house_kw}\n\n"
                                    + "【综合】{combo}");
        } catch (Exception ignored) {
        }
        return r;
    }

    private static JSONObject entry(String core, String kw) throws Exception {
        return new JSONObject().put("core", core).put("kw", kw).put("keywords", new JSONArray());
    }

    private static JSONObject sign(String element, String mode, String style, String kw, JSONArray keywords) throws Exception {
        return new JSONObject()
                .put("element", element).put("mode", mode).put("style", style).put("kw", kw)
                .put("keywords", keywords);
    }

    private static JSONObject house(String name, String domain, String kw, String ruler) throws Exception {
        return new JSONObject().put("name", name).put("domain", domain).put("kw", kw).put("ruler", ruler);
    }

    // ---------- 工具方法 ----------

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream is = in) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        }
        return out.toString("UTF-8");
    }

    private static boolean hasString(JSONArray arr, String v) {
        if (arr == null) return false;
        for (int i = 0; i < arr.length(); i++) {
            if (v.equals(arr.optString(i))) return true;
        }
        return false;
    }

    private static String joinKeywords(JSONArray arr) {
        if (arr == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            if (i > 0) sb.append("、");
            sb.append(arr.optString(i));
        }
        return sb.toString();
    }

    private static int indexOf(String[] arr, String v) {
        for (int i = 0; i < arr.length; i++) {
            if (arr[i].equals(v)) return i;
        }
        return 0;
    }
}
