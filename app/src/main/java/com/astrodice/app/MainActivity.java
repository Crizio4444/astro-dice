/*
 * 占星骰子 AstroDice
 * Copyright (c) 2026 Criz
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.astrodice.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

public class MainActivity extends Activity {

    private static final String[] PLANET_GLYPHS = {"☉", "☽", "☿", "♀", "♂", "♃", "♄", "♅", "♆", "♇", "⚸", "Π"};
    private static final String[] SIGN_GLYPHS = {"♈", "♉", "♊", "♋", "♌", "♍", "♎", "♏", "♐", "♑", "♒", "♓"};
    private static final String[] HOUSE_GLYPHS = {"Ⅰ", "Ⅱ", "Ⅲ", "Ⅳ", "Ⅴ", "Ⅵ", "Ⅶ", "Ⅷ", "Ⅸ", "Ⅹ", "Ⅺ", "Ⅻ"};

    private static final String PREFS = "astro_dice_prefs";
    private static final String KEY_API_BASE = "api_base";
    private static final String KEY_API_KEY = "api_key";
    private static final String KEY_API_MODEL = "api_model";
    private static final String KEY_SETTINGS_OPEN = "ai_settings_open";
    private static final String KEY_AI_ENABLED = "ai_enabled";
    private static final String KEY_HISTORY_FILTER = "history_filter";
    private static final int REQUEST_CREATE_DOC = 100;
    private static final int REQUEST_IMPORT_RULES = 101;
    private static final int REQUEST_EXPORT_RULES = 102;

    private final Random random = new Random();
    private final SecureRandom rollRandom = new SecureRandom();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private RulesEngine rulesEngine;
    private AiClient aiClient;
    private HistoryStore historyStore;
    private ChatStore chatStore;
    private DocxExporter docxExporter;

    private TextView dicePlanet, diceSign, diceHouse;
    private TextView dicePlanetGlyph, diceSignGlyph, diceHouseGlyph;
    private TextView tvResultTitle, tvResultBody;
    private LinearLayout resultCard, historyList;
    private Button btnAiRetry;
    private ScrollView mainScroll;
    private EditText etQuestion;
    private Button btnRoll;
    private EditText etApiBase, etApiKey, etApiModel;
    private Button btnSaveApi, btnTestApi;
    private Switch switchAiEnabled;
    private TextView tvApiStatus;
    private LinearLayout aiSettingsBody;
    private TextView aiSettingsArrow;
    private TextView tvHistoryAll, tvHistoryFav;
    private Button btnClearHistory, btnExportFavorites, btnChatSend;
    private TextView tvAstrologerStatus, chatTitle;
    private LinearLayout chatPanel, chatMessages;
    private ScrollView chatScroll;
    private EditText etChatInput;
    private TextView astrologerArrow;
    private LinearLayout astrologerBody;
    private WebView webCustomRules;
    private Button btnSaveRules, btnImportRules, btnExportRules, btnResetRules;
    private boolean astrologerOpen;

    private String currentHistoryId, currentHead, currentCombo;
    private String currentPlanet, currentSign, currentHouse, currentQuestion;
    private boolean settingsOpen;
    private boolean showFavoritesOnly;
    private boolean rolling = false;
    private long rollSeq;
    private long rollDeadline;
    private long shuffleDelay = 70;
    private String finalPlanet, finalSign, finalHouseNum;
    private Set<String> pendingExportIds;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        rulesEngine = new RulesEngine(this);
        rulesEngine.load();
        if (rulesEngine.getLoadError() != null) {
            toast(rulesEngine.getLoadError());
        }
        aiClient = new AiClient();
        historyStore = new HistoryStore(this);
        chatStore = new ChatStore(this);
        docxExporter = new DocxExporter(rulesEngine, chatStore);

        dicePlanet = findViewById(R.id.dice_planet);
        diceSign = findViewById(R.id.dice_sign);
        diceHouse = findViewById(R.id.dice_house);
        dicePlanetGlyph = findViewById(R.id.dice_planet_glyph);
        diceSignGlyph = findViewById(R.id.dice_sign_glyph);
        diceHouseGlyph = findViewById(R.id.dice_house_glyph);
        tvResultTitle = findViewById(R.id.tv_result_title);
        tvResultBody = findViewById(R.id.tv_result_body);
        resultCard = findViewById(R.id.result_card);
        btnAiRetry = findViewById(R.id.btn_ai_retry);
        historyList = findViewById(R.id.history_list);
        mainScroll = findViewById(R.id.main_scroll);
        etQuestion = findViewById(R.id.et_question);
        btnRoll = findViewById(R.id.btn_roll);
        etApiBase = findViewById(R.id.et_api_base);
        etApiKey = findViewById(R.id.et_api_key);
        etApiModel = findViewById(R.id.et_api_model);
        btnSaveApi = findViewById(R.id.btn_save_api);
        btnTestApi = findViewById(R.id.btn_test_api);
        switchAiEnabled = findViewById(R.id.switch_ai_enabled);
        tvApiStatus = findViewById(R.id.tv_api_status);
        aiSettingsBody = findViewById(R.id.ai_settings_body);
        aiSettingsArrow = findViewById(R.id.ai_settings_arrow);
        tvHistoryAll = findViewById(R.id.tv_history_all);
        tvHistoryFav = findViewById(R.id.tv_history_fav);
        btnClearHistory = findViewById(R.id.btn_clear_history);
        btnExportFavorites = findViewById(R.id.btn_export_favorites);
        chatPanel = findViewById(R.id.chat_panel);
        chatScroll = findViewById(R.id.chat_scroll);
        chatMessages = findViewById(R.id.chat_messages);
        chatTitle = findViewById(R.id.chat_title);
        etChatInput = findViewById(R.id.et_chat_input);
        btnChatSend = findViewById(R.id.btn_chat_send);
        chatPanel.post(() -> {
            int screenHeight = getResources().getDisplayMetrics().heightPixels;
            ViewGroup.LayoutParams lp = chatPanel.getLayoutParams();
            lp.height = Math.max(screenHeight - dp(28), dp(300));
            chatPanel.setLayoutParams(lp);
        });
        tvAstrologerStatus = findViewById(R.id.tv_astrologer_status);
        astrologerArrow = findViewById(R.id.astrologer_arrow);
        astrologerBody = findViewById(R.id.astrologer_body);
        webCustomRules = findViewById(R.id.web_custom_rules);
        btnSaveRules = findViewById(R.id.btn_save_rules);
        btnImportRules = findViewById(R.id.btn_import_rules);
        btnExportRules = findViewById(R.id.btn_export_rules);
        btnResetRules = findViewById(R.id.btn_reset_rules);

        setupCustomRulesEditor();

        btnRoll.setOnClickListener(v -> roll());
        btnAiRetry.setOnClickListener(v -> retryAi());
        btnSaveApi.setOnClickListener(v -> {
            saveApiSettings();
            toast("AI 设置已保存");
        });
        btnTestApi.setOnClickListener(v -> testApi());
        switchAiEnabled.setChecked(aiEnabled());
        switchAiEnabled.setOnCheckedChangeListener((btn, checked) -> {
            sp().edit().putBoolean(KEY_AI_ENABLED, checked).apply();
        });
        btnClearHistory.setOnClickListener(v -> clearHistory());
        btnExportFavorites.setOnClickListener(v -> exportFavorites());
        btnChatSend.setOnClickListener(v -> sendChatInput());
        btnSaveRules.setOnClickListener(v -> saveCustomRules());
        btnImportRules.setOnClickListener(v -> importCustomRules());
        btnExportRules.setOnClickListener(v -> exportCustomRules());
        btnResetRules.setOnClickListener(v -> resetCustomRules());
        astrologerOpen = false;
        applyAstrologerOpen();
        findViewById(R.id.astrologer_header).setOnClickListener(v -> {
            astrologerOpen = !astrologerOpen;
            applyAstrologerOpen();
        });
        settingsOpen = sp().getBoolean(KEY_SETTINGS_OPEN, false);
        applySettingsOpen();
        findViewById(R.id.ai_settings_header).setOnClickListener(v -> {
            settingsOpen = !settingsOpen;
            sp().edit().putBoolean(KEY_SETTINGS_OPEN, settingsOpen).apply();
            applySettingsOpen();
        });

        etApiBase.setText(apiBase());
        etApiKey.setText(apiKey());
        etApiModel.setText(apiModel());

        showFavoritesOnly = sp().getBoolean(KEY_HISTORY_FILTER, false);
        tvHistoryAll.setOnClickListener(v -> setHistoryFilter(false));
        tvHistoryFav.setOnClickListener(v -> setHistoryFilter(true));
        applyHistoryFilter();

        setupNestedScroll();
        resetChatPanel();

        renderHistory();
        refreshAstrologerStatus();
        loadRulesIntoEditor();
    }

    // ---------- 掷骰 ----------

    private void roll() {
        if (rolling) return;
        rolling = true;
        rollSeq++;
        btnRoll.setEnabled(false);
        resultCard.setVisibility(View.GONE);
        btnAiRetry.setVisibility(View.GONE);
        resetChatPanel();

        rollDeadline = System.currentTimeMillis() + 900 + random.nextInt(500);
        shuffleDelay = 70;
        shuffleRunnable.run();
    }

    private final Runnable shuffleRunnable = new Runnable() {
        @Override
        public void run() {
            int pi = random.nextInt(RulesEngine.PLANETS.length);
            int si = random.nextInt(RulesEngine.SIGNS.length);
            int hi = random.nextInt(RulesEngine.HOUSE_COUNT);
            dicePlanet.setText(RulesEngine.PLANETS[pi]);
            diceSign.setText(RulesEngine.SIGNS[si]);
            diceHouse.setText(String.valueOf(hi + 1));
            dicePlanetGlyph.setText(PLANET_GLYPHS[pi]);
            diceSignGlyph.setText(SIGN_GLYPHS[si]);
            diceHouseGlyph.setText(HOUSE_GLYPHS[hi]);
            if (System.currentTimeMillis() < rollDeadline) {
                shuffleDelay = Math.min(shuffleDelay + 9, 160);
                handler.postDelayed(this, shuffleDelay);
            } else {
                int n = rollRandom.nextInt(RulesEngine.PLANETS.length * RulesEngine.SIGNS.length * RulesEngine.HOUSE_COUNT);
                finalPlanet = RulesEngine.PLANETS[n / (RulesEngine.SIGNS.length * RulesEngine.HOUSE_COUNT)];
                finalSign = RulesEngine.SIGNS[(n / RulesEngine.HOUSE_COUNT) % RulesEngine.SIGNS.length];
                finalHouseNum = String.valueOf(n % RulesEngine.HOUSE_COUNT + 1);
                dicePlanet.setText(finalPlanet);
                diceSign.setText(finalSign);
                diceHouse.setText(finalHouseNum);
                dicePlanetGlyph.setText(PLANET_GLYPHS[indexOf(RulesEngine.PLANETS, finalPlanet)]);
                diceSignGlyph.setText(SIGN_GLYPHS[indexOf(RulesEngine.SIGNS, finalSign)]);
                diceHouseGlyph.setText(HOUSE_GLYPHS[Integer.parseInt(finalHouseNum) - 1]);
                showResult(finalPlanet, finalSign, finalHouseNum);
                rolling = false;
                btnRoll.setEnabled(true);
            }
        }
    };

    private void showResult(String planet, String sign, String houseNum) {
        String question = etQuestion.getText().toString().trim();
        String title = planet + " · " + sign + " · 第" + houseNum + "宫";
        String head;
        String combo;
        try {
            head = rulesEngine.buildHead(planet, sign, houseNum, question);
            combo = rulesEngine.ruleCombo(planet, sign, houseNum);
        } catch (Exception e) {
            tvResultTitle.setText(title);
            tvResultBody.setText("规则文件解析失败：" + e.getMessage()
                    + "\n请重新安装 App 或检查 assets/rules.json。");
            resultCard.setVisibility(View.VISIBLE);
            historyStore.add(planet, sign, houseNum, question);
            renderHistory();
            return;
        }
        tvResultTitle.setText(title);
        tvResultBody.setText(head + combo);
        resultCard.setVisibility(View.VISIBLE);
        String historyId = historyStore.add(planet, sign, houseNum, question);
        renderHistory();
        cacheCurrentResult(historyId, head, combo, planet, sign, houseNum, question);
        loadChatPanel();
        btnAiRetry.setVisibility(View.GONE);
        if (aiEnabled() && !apiKey().isEmpty()) {
            requestAi(rollSeq, historyId, head, combo, planet, sign, houseNum, question);
        }
    }

    private void cacheCurrentResult(String historyId, String head, String combo,
                                    String planet, String sign, String houseNum, String question) {
        this.currentHistoryId = historyId;
        this.currentHead = head;
        this.currentCombo = combo;
        this.currentPlanet = planet;
        this.currentSign = sign;
        this.currentHouse = houseNum;
        this.currentQuestion = question;
    }

    // ---------- 自动 AI 解读 ----------

    private void requestAi(final long seq, final String historyId, final String head, final String reference,
                           final String planet, final String sign, final String houseNum,
                           final String question) {
        final String base = apiBase();
        final String key = apiKey();
        final String model = apiModel();
        final String userPrompt;
        try {
            userPrompt = rulesEngine.buildAiPrompt(planet, sign, houseNum, question);
        } catch (Exception e) {
            return;
        }
        historyStore.markAiRequested(historyId);
        aiClient.chat(base, key, model, userPrompt, new AiClient.Callback() {
            @Override
            public void onResult(String text) {
                handleAiResult(seq, historyId, text);
            }

            @Override
            public void onError(String error) {
                handleAiResult(seq, historyId, null);
            }
        });
    }

    private void handleAiResult(long seq, String historyId, String result) {
        if (seq != rollSeq) return;
        if (result == null || result.isEmpty()) {
            if (historyId.equals(currentHistoryId)) {
                btnAiRetry.setVisibility(View.VISIBLE);
            }
            return;
        }
        historyStore.updateAi(historyId, result);
        String title = currentPlanet + " · " + currentSign + " · 第" + currentHouse + "宫";
        chatStore.addMessage(historyId, title, "assistant", result);
        if (historyId.equals(currentHistoryId)) {
            btnAiRetry.setVisibility(View.GONE);
            loadChatPanel();
        }
        renderHistory();
    }

    private void retryAi() {
        if (currentHistoryId == null || currentHead == null || currentCombo == null) return;
        btnAiRetry.setVisibility(View.GONE);
        requestAi(rollSeq, currentHistoryId, currentHead, currentCombo,
                currentPlanet, currentSign, currentHouse, currentQuestion);
    }

    // ---------- AI 对话 ----------

    private void resetChatPanel() {
        chatTitle.setText("AI 对话");
        chatMessages.removeAllViews();
        TextView hint = new TextView(this);
        hint.setText("请先掷骰子");
        hint.setTextColor(0x88FFFFFF);
        hint.setTextSize(14);
        hint.setGravity(Gravity.CENTER);
        chatMessages.addView(hint);
        etChatInput.setEnabled(false);
        btnChatSend.setEnabled(false);
    }

    private void loadChatPanel() {
        if (currentHistoryId == null) {
            resetChatPanel();
            return;
        }
        if (!aiEnabled()) {
            chatMessages.removeAllViews();
            TextView hint = new TextView(this);
            hint.setText("请先在 AI 设置中启用 AI 解读");
            hint.setTextColor(0x88FFFFFF);
            hint.setTextSize(14);
            hint.setGravity(Gravity.CENTER);
            chatMessages.addView(hint);
            etChatInput.setEnabled(false);
            btnChatSend.setEnabled(false);
            return;
        }
        if (apiKey().isEmpty()) {
            chatMessages.removeAllViews();
            TextView hint = new TextView(this);
            hint.setText("请先在 AI 设置中配置 API Key");
            hint.setTextColor(0x88FFFFFF);
            hint.setTextSize(14);
            hint.setGravity(Gravity.CENTER);
            chatMessages.addView(hint);
            etChatInput.setEnabled(false);
            btnChatSend.setEnabled(false);
            return;
        }
        chatTitle.setText("AI 对话");
        String title = currentPlanet + " · " + currentSign + " · 第" + currentHouse + "宫";
        String systemContent;
        try {
            systemContent = rulesEngine.buildAiPrompt(currentPlanet, currentSign, currentHouse, currentQuestion);
        } catch (Exception e) {
            toast("构建对话上下文失败：" + e.getMessage());
            return;
        }
        chatStore.ensureSystemContext(currentHistoryId, title, systemContent);
        chatMessages.removeAllViews();

        String oldAi = findHistoryAi(currentHistoryId);
        if (!oldAi.isEmpty()) {
            JSONArray messages = chatStore.messages(currentHistoryId);
            boolean hasAi = false;
            for (int i = 0; i < messages.length(); i++) {
                JSONObject msg = messages.optJSONObject(i);
                if (msg != null && "assistant".equals(msg.optString("role")) && oldAi.equals(msg.optString("content"))) {
                    hasAi = true;
                    break;
                }
            }
            if (!hasAi) chatStore.addMessage(currentHistoryId, title, "assistant", oldAi);
            addChatMessageView("assistant", oldAi);
        }

        etChatInput.setEnabled(true);
        btnChatSend.setEnabled(true);
    }

    private String findHistoryAi(String historyId) {
        try {
            JSONArray arr = historyStore.all();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it != null && historyId.equals(it.optString("id"))) {
                    return it.optString("ai", "");
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private void sendChatInput() {
        if (currentHistoryId == null) {
            toast("请先掷骰子");
            return;
        }
        String text = etChatInput.getText().toString().trim();
        if (text.isEmpty()) return;
        etChatInput.setText("");
        String title = currentPlanet + " · " + currentSign + " · 第" + currentHouse + "宫";
        addChatMessageView("user", text);
        chatStore.addMessage(currentHistoryId, title, "user", text);
        chatScroll.post(() -> chatScroll.fullScroll(ScrollView.FOCUS_DOWN));
        sendChatMessage(title);
    }

    private void addChatMessageView(String role, String content) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(6), 0, dp(6));

        TextView bubble = new TextView(this);
        bubble.setText(content);
        bubble.setTextSize(14);
        bubble.setTextColor(0xFFE8E8E8);
        bubble.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        if ("user".equals(role)) {
            bubble.setBackgroundResource(R.drawable.chat_bubble_user);
            lp.gravity = Gravity.END;
            lp.leftMargin = dp(40);
        } else {
            bubble.setBackgroundResource(R.drawable.chat_bubble_ai);
            lp.gravity = Gravity.START;
            lp.rightMargin = dp(40);
        }
        bubble.setLayoutParams(lp);
        row.addView(bubble);
        chatMessages.addView(row);
    }

    private void sendChatMessage(String title) {
        JSONArray messages = chatStore.messages(currentHistoryId);
        aiClient.chatWithHistory(apiBase(), apiKey(), apiModel(), messages, new AiClient.Callback() {
            @Override
            public void onResult(String text) {
                addChatMessageView("assistant", text);
                chatStore.addMessage(currentHistoryId, title, "assistant", text);
                chatScroll.post(() -> chatScroll.fullScroll(ScrollView.FOCUS_DOWN));
                renderHistory();
            }

            @Override
            public void onError(String error) {
                addChatMessageView("assistant", "（AI 回复失败：" + error + "）");
                chatScroll.post(() -> chatScroll.fullScroll(ScrollView.FOCUS_DOWN));
                renderHistory();
            }
        });
    }

    // ---------- AI 设置 ----------

    private SharedPreferences sp() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private String apiBase() {
        return sp().getString(KEY_API_BASE, AiClient.DEFAULT_API_BASE).trim();
    }

    private String apiKey() {
        String k = sp().getString(KEY_API_KEY, BuildConfig.MOONSHOT_API_KEY);
        return k == null ? "" : k.trim();
    }

    private boolean aiEnabled() {
        return sp().getBoolean(KEY_AI_ENABLED, false);
    }

    private String apiModel() {
        String m = sp().getString(KEY_API_MODEL, BuildConfig.MOONSHOT_MODEL);
        m = m == null ? "" : m.trim();
        return m.isEmpty() ? "kimi-k2.6" : m;
    }

    private void saveApiSettings() {
        sp().edit()
                .putString(KEY_API_BASE, etApiBase.getText().toString().trim())
                .putString(KEY_API_KEY, etApiKey.getText().toString().trim())
                .putString(KEY_API_MODEL, etApiModel.getText().toString().trim())
                .apply();
    }

    private void applySettingsOpen() {
        aiSettingsBody.setVisibility(settingsOpen ? View.VISIBLE : View.GONE);
        aiSettingsArrow.setText(settingsOpen ? "▾" : "▸");
    }

    private void testApi() {
        saveApiSettings();
        final String base = apiBase();
        final String key = apiKey();
        final String model = apiModel();
        if (key.isEmpty()) {
            tvApiStatus.setText("⚠ 请先填写 API Key 再测试");
            return;
        }
        tvApiStatus.setText("测试中…");
        btnTestApi.setEnabled(false);
        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            String error = null;
            int modelCount = -1;
            try {
                modelCount = aiClient.listModels(base, key);
                aiClient.pingChat(base, key, model);
            } catch (Exception e) {
                error = e.getMessage();
            }
            final boolean ok = error == null;
            final long ms = System.currentTimeMillis() - t0;
            final int n = modelCount;
            final String text = ok
                    ? "✓ 连接成功（" + ms + "ms）：发现 " + n + " 个模型，" + model + " 可用"
                    : "✗ 测试失败：" + error;
            handler.post(() -> {
                tvApiStatus.setText(text);
                btnTestApi.setEnabled(true);
            });
        }).start();
    }

    // ---------- 历史记录 ----------

    private void setHistoryFilter(boolean favoritesOnly) {
        showFavoritesOnly = favoritesOnly;
        sp().edit().putBoolean(KEY_HISTORY_FILTER, favoritesOnly).apply();
        applyHistoryFilter();
    }

    private void applyHistoryFilter() {
        tvHistoryAll.setTextColor(showFavoritesOnly ? 0x88FFFFFF : 0xFFFFFFFF);
        tvHistoryFav.setTextColor(showFavoritesOnly ? 0xFFFFFFFF : 0x88FFFFFF);
        btnClearHistory.setVisibility(showFavoritesOnly ? View.GONE : View.VISIBLE);
        btnExportFavorites.setVisibility(showFavoritesOnly ? View.VISIBLE : View.GONE);
        renderHistory();
    }

    private void renderHistory() {
        historyList.removeAllViews();
        try {
            JSONArray arr = historyStore.all();
            boolean hasAny = false;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null) continue;
                if (obj.optBoolean("fav", false) == showFavoritesOnly) {
                    hasAny = true;
                    break;
                }
            }
            if (arr.length() == 0 || !hasAny) {
                TextView empty = new TextView(this);
                empty.setText(showFavoritesOnly ? "还没有收藏" : "还没有记录");
                empty.setTextColor(0x88FFFFFF);
                historyList.addView(empty);
                return;
            }
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null) continue;
                if (it.optBoolean("fav", false) != showFavoritesOnly) continue;

                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                int padV = dp(8);
                row.setPadding(0, padV, 0, padV);

                final String itemId = it.optString("id");

                TextView tv = new TextView(this);
                String q = it.optString("question");
                String line = it.optString("time") + "   " + it.optString("title");
                if (!it.optString("ai").isEmpty()) line += "   ✦AI";
                if (!q.isEmpty()) line += "\n问：" + q;
                tv.setText(line);
                tv.setTextColor(0xDDFFFFFF);
                tv.setTextSize(13);
                tv.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
                final JSONObject openIt = it;
                tv.setOnClickListener(v -> openHistory(openIt));
                tv.setOnLongClickListener(v -> {
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("删除记录")
                            .setMessage("确定要删除这条记录吗？")
                            .setPositiveButton("确定", (d, which) -> {
                                historyStore.delete(itemId);
                                chatStore.delete(itemId);
                                renderHistory();
                                toast("已删除该记录");
                            })
                            .setNegativeButton("取消", null)
                            .show();
                    return true;
                });

                TextView star = new TextView(this);
                star.setText(it.optBoolean("fav", false) ? "★" : "☆");
                star.setTextColor(0xBBFFFFFF);
                star.setTextSize(16);
                int starPad = dp(6);
                star.setPadding(starPad, 0, starPad, 0);
                star.setOnClickListener(v -> {
                    historyStore.toggleFavorite(itemId);
                    renderHistory();
                });

                TextView chatMark = new TextView(this);
                chatMark.setText(chatStore.hasSession(itemId) ? "💬" : "");
                chatMark.setTextColor(0xBBFFFFFF);
                chatMark.setTextSize(14);
                chatMark.setPadding(starPad, 0, starPad, 0);
                chatMark.setOnClickListener(v -> openHistory(it));

                row.addView(tv);
                row.addView(chatMark);
                row.addView(star);
                historyList.addView(row);
                View div = new View(this);
                div.setBackgroundColor(0x22FFFFFF);
                historyList.addView(div, new LinearLayout.LayoutParams(-1, dp(1)));
            }
        } catch (Exception ignored) {
        }
    }

    private void openHistory(JSONObject it) {
        if (rolling) return;
        String planet = it.optString("planet");
        String sign = it.optString("sign");
        String houseNum = it.optString("house");
        String question = it.optString("question");
        String title = it.optString("title");
        if (title.isEmpty()) title = planet + " · " + sign + " · 第" + houseNum + "宫";
        if (planet.isEmpty() || sign.isEmpty() || houseNum.isEmpty()) {
            tvResultTitle.setText(title);
            tvResultBody.setText("该记录缺少骰子明细，无法还原解读。");
            resultCard.setVisibility(View.VISIBLE);
            scrollToResult();
            return;
        }
        rollSeq++;
        try {
            dicePlanet.setText(planet);
            diceSign.setText(sign);
            diceHouse.setText(houseNum);
            dicePlanetGlyph.setText(PLANET_GLYPHS[indexOf(RulesEngine.PLANETS, planet)]);
            diceSignGlyph.setText(SIGN_GLYPHS[indexOf(RulesEngine.SIGNS, sign)]);
            diceHouseGlyph.setText(HOUSE_GLYPHS[Integer.parseInt(houseNum) - 1]);
        } catch (Exception ignored) {
        }
        String head;
        String combo;
        try {
            head = rulesEngine.buildHead(planet, sign, houseNum, question);
            combo = rulesEngine.ruleCombo(planet, sign, houseNum);
        } catch (Exception e) {
            tvResultTitle.setText(title);
            tvResultBody.setText("规则文件解析失败：" + e.getMessage()
                    + "\n请重新安装 App 或检查 assets/rules.json。");
            resultCard.setVisibility(View.VISIBLE);
            scrollToResult();
            return;
        }
        tvResultTitle.setText(title);
        String historyId = it.optString("id");
        cacheCurrentResult(historyId, head, combo, planet, sign, houseNum, question);
        tvResultBody.setText(head + combo);
        resultCard.setVisibility(View.VISIBLE);
        boolean aiMissing = it.optString("ai").isEmpty();
        btnAiRetry.setVisibility(aiMissing && aiEnabled() && !apiKey().isEmpty() ? View.VISIBLE : View.GONE);
        loadChatPanel();
        scrollToResult();
    }

    private void scrollToResult() {
        mainScroll.post(() -> mainScroll.smoothScrollTo(0, resultCard.getTop()));
    }

    private void clearHistory() {
        JSONArray arr = historyStore.all();
        java.util.Set<String> keepIds = new java.util.HashSet<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject it = arr.optJSONObject(i);
            if (it != null && it.optBoolean("fav", false)) keepIds.add(it.optString("id"));
        }
        int removed = historyStore.clearNonFavorites();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject it = arr.optJSONObject(i);
            if (it != null && !it.optBoolean("fav", false)) chatStore.delete(it.optString("id"));
        }
        renderHistory();
        toast(removed > 0 ? "已清空非收藏历史" : "没有可清空的非收藏历史");
    }

    // ---------- 占星师专属功能：自定义规则 ----------

    private void applyAstrologerOpen() {
        astrologerBody.setVisibility(astrologerOpen ? View.VISIBLE : View.GONE);
        astrologerArrow.setText(astrologerOpen ? "▾" : "▸");
        if (astrologerOpen) {
            webCustomRules.post(() -> {
                webCustomRules.requestLayout();
                loadRulesIntoEditor();
            });
        }
    }

    private void setupCustomRulesEditor() {
        WebSettings settings = webCustomRules.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportZoom(false);
        webCustomRules.setVerticalScrollBarEnabled(false);
        webCustomRules.setNestedScrollingEnabled(true);
        webCustomRules.addJavascriptInterface(new RulesJsInterface(), "Android");
        webCustomRules.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                loadRulesIntoEditor();
            }
        });
        webCustomRules.setOnTouchListener(new View.OnTouchListener() {
            private float lastY;
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        lastY = event.getY();
                        v.getParent().requestDisallowInterceptTouchEvent(true);
                        break;
                    case MotionEvent.ACTION_MOVE:
                        float dy = event.getY() - lastY;
                        lastY = event.getY();
                        boolean atTop = !webCustomRules.canScrollVertically(-1);
                        boolean atBottom = !webCustomRules.canScrollVertically(1);
                        boolean allowParent = (atTop && dy > 0) || (atBottom && dy < 0);
                        v.getParent().requestDisallowInterceptTouchEvent(!allowParent);
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.getParent().requestDisallowInterceptTouchEvent(false);
                        break;
                }
                return false;
            }
        });
        webCustomRules.loadUrl("file:///android_asset/json_editor/editor.html");
    }

    private void setupNestedScroll() {
        // 聊天消息区的 ScrollView 嵌套在主 ScrollView 内，需要把垂直滑动留给自己
        chatScroll.setOnTouchListener(new View.OnTouchListener() {
            private float lastY;
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        lastY = event.getY();
                        v.getParent().requestDisallowInterceptTouchEvent(true);
                        break;
                    case MotionEvent.ACTION_MOVE:
                        float dy = event.getY() - lastY;
                        lastY = event.getY();
                        // 只有聊天 ScrollView 到达顶部且继续下滑、或到达底部且继续上滑时，才允许外层接管
                        boolean atTop = !chatScroll.canScrollVertically(-1);
                        boolean atBottom = !chatScroll.canScrollVertically(1);
                        boolean allowParent = (atTop && dy > 0) || (atBottom && dy < 0);
                        v.getParent().requestDisallowInterceptTouchEvent(!allowParent);
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.getParent().requestDisallowInterceptTouchEvent(false);
                        break;
                }
                return false;
            }
        });

        // 规则编辑 WebView 的触摸逻辑：水平滑动交给 WebView，垂直滑动默认交给主 ScrollView
        // 已在 setupCustomRulesEditor() 中设置，这里仅做补充说明。
    }

    private void loadRulesIntoEditor() {
        try {
            JSONObject r = rulesEngine.rules();
            if (r != null) {
                String js = "setRules(" + JSONObject.quote(r.toString()) + ")";
                webCustomRules.evaluateJavascript(js, null);
            }
        } catch (Exception ignored) {
        }
    }

    private void refreshAstrologerStatus() {
        tvAstrologerStatus.setText(rulesEngine.hasCustomRules()
                ? "当前使用：自定义规则" : "当前使用：内置规则");
    }

    private void saveCustomRules() {
        webCustomRules.evaluateJavascript("JSON.parse(getRules())", value -> {
            if (value == null || value.isEmpty() || "null".equals(value)) {
                toast("规则内容为空");
                return;
            }
            String error = rulesEngine.setCustomRules(value);
            if (error == null) {
                refreshAstrologerStatus();
                clearCurrentResult();
                renderHistory();
                toast("自定义规则已保存并生效");
            } else {
                toast("规则保存失败：" + error);
            }
        });
    }

    private class RulesJsInterface {
        @JavascriptInterface
        public void onJsonChanged() {
            // 可在此标记规则已改动，当前由保存按钮主动读取
        }

        @JavascriptInterface
        public void setWebViewHeight(final int heightPx) {
            handler.post(() -> {
                int maxPx = dp(500);
                int targetPx = Math.min(Math.max(heightPx, dp(120)), maxPx);
                ViewGroup.LayoutParams lp = webCustomRules.getLayoutParams();
                if (lp == null) {
                    lp = new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                }
                lp.height = targetPx;
                webCustomRules.setLayoutParams(lp);
                webCustomRules.requestLayout();
                View parent = (View) webCustomRules.getParent();
                if (parent != null) {
                    parent.requestLayout();
                    parent.postInvalidate();
                }
                if (mainScroll != null) {
                    mainScroll.requestLayout();
                    mainScroll.postInvalidate();
                    if (mainScroll.getChildCount() > 0) {
                        mainScroll.getChildAt(0).requestLayout();
                    }
                }
                webCustomRules.postDelayed(() -> {
                    ViewGroup.LayoutParams lp2 = webCustomRules.getLayoutParams();
                    if (lp2 != null && lp2.height != targetPx) {
                        lp2.height = targetPx;
                        webCustomRules.setLayoutParams(lp2);
                    }
                    webCustomRules.requestLayout();
                }, 100);
            });
        }
    }

    private void importCustomRules() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("application/json");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(intent, REQUEST_IMPORT_RULES);
        } catch (Exception e) {
            toast("未找到文件选择器");
        }
    }

    private void exportCustomRules() {
        if (!rulesEngine.hasCustomRules()) {
            toast("没有自定义规则可导出");
            return;
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, "astro_dice_custom_rules.json");
        try {
            startActivityForResult(intent, REQUEST_EXPORT_RULES);
        } catch (Exception e) {
            toast("无法打开导出界面");
        }
    }

    private void resetCustomRules() {
        new AlertDialog.Builder(this)
                .setTitle("恢复内置规则")
                .setMessage("确定要清除自定义规则并恢复内置规则吗？")
                .setPositiveButton("确定", (d, which) -> {
                    rulesEngine.clearCustomRules();
                    refreshAstrologerStatus();
                    loadRulesIntoEditor();
                    clearCurrentResult();
                    toast("已恢复内置规则");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void clearCurrentResult() {
        currentHistoryId = null;
        currentHead = null;
        currentCombo = null;
        currentPlanet = null;
        currentSign = null;
        currentHouse = null;
        currentQuestion = null;
        resultCard.setVisibility(View.GONE);
        btnAiRetry.setVisibility(View.GONE);
        resetChatPanel();
    }

    // ---------- 导出收藏为 Word (.docx) ----------

    private void exportFavorites() {
        try {
            JSONArray arr = historyStore.all();
            JSONArray favs = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it != null && it.optBoolean("fav", false)) favs.put(it);
            }
            if (favs.length() == 0) {
                toast("没有收藏可导出");
                return;
            }
            showExportSelectionDialog(favs);
        } catch (Exception e) {
            toast("导出失败：" + e.getMessage());
        }
    }

    private void showExportSelectionDialog(JSONArray favs) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        container.setPadding(pad, pad, pad, pad);

        TextView label = new TextView(this);
        label.setText("文件名");
        label.setTextColor(0xBBFFFFFF);
        label.setTextSize(13);
        container.addView(label);

        EditText etFileName = new EditText(this);
        etFileName.setText("astro_dice_favorites.docx");
        etFileName.setTextColor(0xFFFFFFFF);
        etFileName.setTextSize(14);
        etFileName.setPadding(dp(10), dp(10), dp(10), dp(10));
        etFileName.setBackgroundResource(R.drawable.card_bg);
        container.addView(etFileName);

        View gap = new View(this);
        gap.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(12)));
        container.addView(gap);

        final Set<String> selected = new HashSet<>();
        final CheckBox[] boxes = new CheckBox[favs.length()];
        for (int i = 0; i < favs.length(); i++) {
            JSONObject it = favs.optJSONObject(i);
            if (it == null) continue;
            CheckBox cb = new CheckBox(this);
            cb.setTextColor(0xDDFFFFFF);
            cb.setText(it.optString("time") + "   " + it.optString("title"));
            final String id = it.optString("id");
            cb.setChecked(true);
            selected.add(id);
            cb.setOnCheckedChangeListener((btn, checked) -> {
                if (checked) selected.add(id);
                else selected.remove(id);
            });
            boxes[i] = cb;
            container.addView(cb);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(container);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("选择要导出的收藏")
                .setView(scroll)
                .setPositiveButton("导出", (d, which) -> {
                    if (selected.isEmpty()) {
                        toast("未选择任何收藏");
                        return;
                    }
                    pendingExportIds = selected;
                    String fileName = etFileName.getText().toString().trim();
                    if (fileName.isEmpty()) fileName = "astro_dice_favorites.docx";
                    Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    intent.setType("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
                    intent.putExtra(Intent.EXTRA_TITLE, fileName);
                    startActivityForResult(intent, REQUEST_CREATE_DOC);
                })
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(0xFFFFFFFF);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(0xBBFFFFFF);
        });
        dialog.show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != Activity.RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null) return;

        if (requestCode == REQUEST_CREATE_DOC) {
            new Thread(() -> {
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    docxExporter.generate(out, pendingExportIds, historyStore.all());
                    handler.post(() -> {
                        toast("收藏已导出");
                        openDocxForEdit(uri);
                    });
                } catch (Exception e) {
                    handler.post(() -> toast("导出失败：" + e.getMessage()));
                } finally {
                    pendingExportIds = null;
                }
            }).start();
        } else if (requestCode == REQUEST_IMPORT_RULES) {
            new Thread(() -> {
                String error = null;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    String json = readAll(in);
                    error = rulesEngine.setCustomRules(json);
                } catch (Exception e) {
                    error = e.getMessage();
                }
                final String msg = error;
                handler.post(() -> {
                    if (msg == null) {
                        refreshAstrologerStatus();
                        loadRulesIntoEditor();
                        clearCurrentResult();
                        renderHistory();
                        toast("自定义规则已导入并生效");
                    } else {
                        toast("规则导入失败：" + msg);
                    }
                });
            }).start();
        } else if (requestCode == REQUEST_EXPORT_RULES) {
            new Thread(() -> {
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    rulesEngine.exportCustomRules(out);
                    handler.post(() -> toast("自定义规则已导出"));
                } catch (Exception e) {
                    handler.post(() -> toast("规则导出失败：" + e.getMessage()));
                }
            }).start();
        }
    }

    private void openDocxForEdit(Uri uri) {
        Intent intent = new Intent(Intent.ACTION_EDIT);
        intent.setDataAndType(uri, "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        if (intent.resolveActivity(getPackageManager()) == null) {
            intent.setAction(Intent.ACTION_VIEW);
        }
        try {
            startActivity(intent);
        } catch (Exception e) {
            toast("未找到可编辑 Word 的应用");
        }
    }

    // ---------- 工具 ----------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private static int indexOf(String[] arr, String v) {
        for (int i = 0; i < arr.length; i++) {
            if (arr[i].equals(v)) return i;
        }
        return 0;
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream is = in) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) out.write(buf, 0, n);
        }
        return out.toString("UTF-8");
    }
}
