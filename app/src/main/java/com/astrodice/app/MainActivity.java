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
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

public class MainActivity extends Activity {

    private static final String[] PLANET_GLYPHS = {"☉", "☽", "☿", "♀", "♂", "♃", "♄", "♅", "♆", "♇", "⚸", "Π"};
    private static final String[] SIGN_GLYPHS = {"♈", "♉", "♊", "♋", "♌", "♍", "♎", "♏", "♐", "♑", "♒", "♓"};
    private static final String[] HOUSE_GLYPHS = {"Ⅰ", "Ⅱ", "Ⅲ", "Ⅳ", "Ⅴ", "Ⅵ", "Ⅶ", "Ⅷ", "Ⅸ", "Ⅹ", "Ⅺ", "Ⅻ"};

    private static final String PREFS = "astro_dice_prefs";
    private static final String KEY_HISTORY_FILTER = "history_filter";
    private static final String KEY_CHAT_OPEN = "chat_open";
    private static final int REQUEST_CREATE_DOC = 100;
    private static final int REQUEST_IMPORT_RULES = 101;
    private static final int REQUEST_EXPORT_RULES = 102;

    private static final boolean IS_EN = "en".equals(BuildConfig.APP_LANGUAGE);
    private static final int ACCENT = 0xFF5A6B9A;
    private static final int ACCENT_TRANSLUCENT = 0xB35A6B9A;

    private final Random random = new Random();
    private final SecureRandom rollRandom = new SecureRandom();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private RulesEngine rulesEngine;
    private ModelManager modelManager;
    private LocalAiClient localAiClient;
    private HistoryStore historyStore;
    private ChatStore chatStore;
    private DocxExporter docxExporter;

    private TextView dicePlanet, diceSign, diceHouse;
    private TextView dicePlanetGlyph, diceSignGlyph, diceHouseGlyph;
    private TextView tvResultTitle, tvResultBody, tvAiResult;
    private LinearLayout resultCard, historyList;
    private Button btnAiRetry;
    private ScrollView mainScroll;
    private EditText etQuestion;
    private Button btnRoll;
    private TextView tvHistoryTitle, tvHistoryAll, tvHistoryFav;
    private Button btnClearHistory, btnExportFavorites, btnChatSend;
    private TextView tvAstrologerStatus, chatTitle, tvAiModel, tvAiStatus, tvFooter;
    private LinearLayout chatPanel, chatMessages;
    private ScrollView chatScroll;
    private EditText etChatInput;
    private TextView astrologerArrow;
    private LinearLayout astrologerBody;
    private WebView webCustomRules;
    private Button btnSaveRules, btnImportRules, btnExportRules, btnResetRules;
    private boolean astrologerOpen;
    private LinearLayout chatHeader, chatBody;
    private TextView chatArrow;
    private boolean chatOpen = true;
    private int chatExpandedHeight = -1;

    private LinearLayout mainContainer, tabBar;
    private TextView tvTabMain, tvTabAiConfig;
    private ScrollView aiConfigScroll;
    private CheckBox cbAiEnabled;
    private RadioGroup rgAiMode, rgAiOutputLength;
    private RadioButton rbAiLocal, rbAiRemote;
    private RadioButton rbLenFast, rbLenBalanced, rbLenQuality, rbLenMax;
    private TextView tvOutputLengthRecommend;
    private EditText etAiApiUrl, etAiApiKey, etAiModel;
    private Button btnAiTest, btnAiSave;
    private TextView tvAiConfigStatus;
    private LinearLayout aiLocalPanel, aiRemotePanel;
    private TextView tvLocalModelStatus, tvDeviceInfo, tvSearchStatus, tvLocalModelLog;
    private ScrollView svLocalModelLog;
    private Button btnGetDeviceInfo, btnSearchModels, btnLoadModel, btnClearModelLog;
    private LinearLayout llSearchResults, llInstalledModels;
    private TextView tvInstalledModelsTitle, tvLocalLogTitle;
    private int selectedTab = 0;
    private final StringBuilder localModelLog = new StringBuilder();
    private static final int MAX_LOCAL_MODEL_LOG_LINES = 200;

    private String currentHistoryId, currentHead, currentCombo;
    private String currentPlanet, currentSign, currentHouse, currentQuestion;
    private boolean showFavoritesOnly;
    private boolean rolling = false;
    private long rollSeq;
    private long shuffleDelay = 70;
    private String finalPlanet, finalSign, finalHouseNum;
    private Set<String> pendingExportIds;

    private static final long AI_ROLL_TIMEOUT_MS = 8000;
    private volatile boolean aiRollPending;
    private volatile long aiRollSeq;
    private volatile String aiRollPlanet;
    private volatile String aiRollSign;
    private volatile String aiRollHouse;
    private final Object aiRollLock = new Object();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        if (IS_EN) {
            Locale locale = new Locale("en");
            Locale.setDefault(locale);
            android.content.res.Configuration config = getResources().getConfiguration();
            config.setLocale(locale);
            getResources().updateConfiguration(config, getResources().getDisplayMetrics());
        }
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        rulesEngine = new RulesEngine(this);
        rulesEngine.load();
        if (rulesEngine.getLoadError() != null) {
            toast(rulesEngine.getLoadError());
        }
        modelManager = new ModelManager(this);
        if (modelManager.getCurrentModelId() == null) {
            modelManager.setCurrentModelId(BuildConfig.DEFAULT_MODEL.replace(".gguf", ""));
        }
        localAiClient = new LocalAiClient(this, modelManager);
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
        tvAiResult = findViewById(R.id.tv_ai_result);
        resultCard = findViewById(R.id.result_card);
        btnAiRetry = findViewById(R.id.btn_ai_retry);
        historyList = findViewById(R.id.history_list);
        mainScroll = findViewById(R.id.main_scroll);
        etQuestion = findViewById(R.id.et_question);
        btnRoll = findViewById(R.id.btn_roll);
        btnRoll.setText(t("✦ 掷 骰 子 ✦", "✦ Roll Dice ✦"));
        tvHistoryTitle = findViewById(R.id.tv_history_title);
        tvHistoryAll = findViewById(R.id.tv_history_all);
        tvHistoryFav = findViewById(R.id.tv_history_fav);
        btnClearHistory = findViewById(R.id.btn_clear_history);
        btnExportFavorites = findViewById(R.id.btn_export_favorites);
        chatPanel = findViewById(R.id.chat_panel);
        chatHeader = findViewById(R.id.chat_header);
        chatBody = findViewById(R.id.chat_body);
        chatArrow = findViewById(R.id.chat_arrow);
        chatScroll = findViewById(R.id.chat_scroll);
        chatMessages = findViewById(R.id.chat_messages);
        chatTitle = findViewById(R.id.chat_title);
        tvAiModel = findViewById(R.id.tv_ai_model);
        tvAiStatus = findViewById(R.id.tv_ai_status);
        etChatInput = findViewById(R.id.et_chat_input);
        btnChatSend = findViewById(R.id.btn_chat_send);
        chatPanel.post(() -> {
            int screenHeight = getResources().getDisplayMetrics().heightPixels;
            chatExpandedHeight = Math.max(screenHeight - dp(28), dp(300));
            applyChatOpen();
        });
        tvAstrologerStatus = findViewById(R.id.tv_astrologer_status);
        tvFooter = findViewById(R.id.tv_footer);
        astrologerArrow = findViewById(R.id.astrologer_arrow);
        astrologerBody = findViewById(R.id.astrologer_body);
        webCustomRules = findViewById(R.id.web_custom_rules);
        btnSaveRules = findViewById(R.id.btn_save_rules);
        btnImportRules = findViewById(R.id.btn_import_rules);
        btnExportRules = findViewById(R.id.btn_export_rules);
        btnResetRules = findViewById(R.id.btn_reset_rules);

        mainContainer = findViewById(R.id.main_container);
        tabBar = findViewById(R.id.tab_bar);
        tvTabMain = findViewById(R.id.tv_tab_main);
        tvTabAiConfig = findViewById(R.id.tv_tab_ai_config);
        mainScroll = findViewById(R.id.main_scroll);
        aiConfigScroll = findViewById(R.id.ai_config_scroll);
        cbAiEnabled = findViewById(R.id.cb_ai_enabled);
        rgAiMode = findViewById(R.id.rg_ai_mode);
        rbAiLocal = findViewById(R.id.rb_ai_local);
        rbAiRemote = findViewById(R.id.rb_ai_remote);
        rgAiOutputLength = findViewById(R.id.rg_ai_output_length);
        rbLenFast = findViewById(R.id.rb_len_fast);
        rbLenBalanced = findViewById(R.id.rb_len_balanced);
        rbLenQuality = findViewById(R.id.rb_len_quality);
        rbLenMax = findViewById(R.id.rb_len_max);
        tvOutputLengthRecommend = findViewById(R.id.tv_output_length_recommend);
        etAiApiUrl = findViewById(R.id.et_ai_api_url);
        etAiApiKey = findViewById(R.id.et_ai_api_key);
        etAiModel = findViewById(R.id.et_ai_model);
        btnAiTest = findViewById(R.id.btn_ai_test);
        btnAiSave = findViewById(R.id.btn_ai_save);
        tvAiConfigStatus = findViewById(R.id.tv_ai_config_status);
        aiLocalPanel = findViewById(R.id.ai_local_panel);
        aiRemotePanel = findViewById(R.id.ai_remote_panel);
        tvLocalModelStatus = findViewById(R.id.tv_local_model_status);
        tvDeviceInfo = findViewById(R.id.tv_device_info);
        tvSearchStatus = findViewById(R.id.tv_search_status);
        tvLocalModelLog = findViewById(R.id.tv_local_model_log);
        svLocalModelLog = findViewById(R.id.sv_local_model_log);
        btnGetDeviceInfo = findViewById(R.id.btn_get_device_info);
        btnSearchModels = findViewById(R.id.btn_search_models);
        btnLoadModel = findViewById(R.id.btn_load_model);
        btnClearModelLog = findViewById(R.id.btn_clear_model_log);
        llSearchResults = findViewById(R.id.ll_search_results);
        llInstalledModels = findViewById(R.id.ll_installed_models);
        tvInstalledModelsTitle = findViewById(R.id.tv_installed_models_title);
        tvLocalLogTitle = findViewById(R.id.tv_local_log_title);

        setupAiConfigPanel();
        updateAiModelLabel();

        setupCustomRulesEditor();

        btnRoll.setOnClickListener(v -> roll());
        btnAiRetry.setOnClickListener(v -> retryAi());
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
        chatOpen = sp().getBoolean(KEY_CHAT_OPEN, true);
        chatHeader.setOnClickListener(v -> {
            chatOpen = !chatOpen;
            sp().edit().putBoolean(KEY_CHAT_OPEN, chatOpen).apply();
            applyChatOpen();
        });

        showFavoritesOnly = sp().getBoolean(KEY_HISTORY_FILTER, false);
        tvHistoryAll.setOnClickListener(v -> setHistoryFilter(false));
        tvHistoryFav.setOnClickListener(v -> setHistoryFilter(true));
        applyHistoryFilter();

        setupNestedScroll();
        resetChatPanel();

        renderHistory();
        refreshAstrologerStatus();
        loadRulesIntoEditor();
        if (tvFooter != null) {
            tvFooter.setText(IS_EN ? "✦ by Criz · AGPL3 Open Source ✦" : "✦ by Criz · AGPL3 开源 ✦");
        }
        applyEnglishLabels();
    }

    private void applyEnglishLabels() {
        if (!IS_EN) return;
        if (tvTabMain != null) tvTabMain.setText("Astro");
        if (tvTabAiConfig != null) tvTabAiConfig.setText("AI Config");
        if (tvHistoryTitle != null) tvHistoryTitle.setText("History");
        if (tvHistoryAll != null) tvHistoryAll.setText("All");
        if (tvHistoryFav != null) tvHistoryFav.setText("Favorites");
        if (btnClearHistory != null) btnClearHistory.setText("Clear");
        if (tvInstalledModelsTitle != null) tvInstalledModelsTitle.setText("Installed models");
        if (tvLocalLogTitle != null) tvLocalLogTitle.setText("Local model log");
        if (tvAiConfigStatus != null) tvAiConfigStatus.setText("Status");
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
        btnRoll.setText(t("AI 正在掷骰…", "AI is rolling…"));

        synchronized (aiRollLock) {
            aiRollPending = true;
            aiRollSeq = rollSeq;
            aiRollPlanet = null;
            aiRollSign = null;
            aiRollHouse = null;
        }

        shuffleDelay = 70;
        handler.post(shuffleRunnable);
        requestAiRoll(rollSeq);

        handler.postDelayed(() -> onAiRollTimeout(rollSeq), AI_ROLL_TIMEOUT_MS);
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
            synchronized (aiRollLock) {
                if (aiRollPending && aiRollSeq == rollSeq) {
                    shuffleDelay = Math.min(shuffleDelay + 9, 160);
                    handler.postDelayed(this, shuffleDelay);
                    return;
                }
            }
            finalizeRoll();
        }
    };

    private void finalizeRoll() {
        String planet, sign, houseNum;
        synchronized (aiRollLock) {
            if (aiRollPlanet != null && aiRollSign != null && aiRollHouse != null) {
                planet = aiRollPlanet;
                sign = aiRollSign;
                houseNum = aiRollHouse;
            } else {
                int n = rollRandom.nextInt(RulesEngine.PLANETS.length * RulesEngine.SIGNS.length * RulesEngine.HOUSE_COUNT);
                planet = RulesEngine.PLANETS[n / (RulesEngine.SIGNS.length * RulesEngine.HOUSE_COUNT)];
                sign = RulesEngine.SIGNS[(n / RulesEngine.HOUSE_COUNT) % RulesEngine.SIGNS.length];
                houseNum = String.valueOf(n % RulesEngine.HOUSE_COUNT + 1);
            }
        }
        finalPlanet = planet;
        finalSign = sign;
        finalHouseNum = houseNum;
        dicePlanet.setText(finalPlanet);
        diceSign.setText(finalSign);
        diceHouse.setText(finalHouseNum);
        dicePlanetGlyph.setText(PLANET_GLYPHS[Math.max(0, indexOf(RulesEngine.PLANETS, finalPlanet))]);
        diceSignGlyph.setText(SIGN_GLYPHS[Math.max(0, indexOf(RulesEngine.SIGNS, finalSign))]);
        diceHouseGlyph.setText(HOUSE_GLYPHS[Math.max(0, Integer.parseInt(finalHouseNum) - 1)]);
        btnRoll.setText(t("✦ 掷 骰 子 ✦", "✦ Roll Dice ✦"));
        showResult(finalPlanet, finalSign, finalHouseNum);
        rolling = false;
        btnRoll.setEnabled(true);
    }

    private void requestAiRoll(final long seq) {
        final String system = IS_EN
                ? "You are the AstroDice roller. Pick randomly."
                : "你是占星骰子的掷骰助手，请随机选择。";
        final String user = IS_EN
                ? "Randomly pick one planet, one zodiac sign, and one house (1-12). Output only one line in the format: Planet|Sign|House N. Example: Sun|Aries|House 1. No explanation."
                : "请随机选择一颗行星、一个星座和一个宫位（1-12）。只输出一行，格式为：行星|星座|N宫。例如：太阳|白羊座|1宫。不要解释。";

        if (isRemoteMode()) {
            String url = getApiUrl();
            String key = getApiKey();
            String model = getApiModel();
            if (url.isEmpty() || model.isEmpty()) {
                onAiRollResult(seq, null, null, null);
                return;
            }
            OpenAiClient.chatCompletion(url, key, model, buildRemoteMessages(system, user), getAiMaxTokens(), 1.0f,
                    new OpenAiClient.Callback() {
                        @Override
                        public void onResult(String text) {
                            applyAiRollResult(seq, text);
                        }

                        @Override
                        public void onError(String error) {
                            onAiRollResult(seq, null, null, null);
                        }
                    });
            return;
        }

        String prompt = buildChatPrompt(system, user);
        logLocalModelEvent(t("开始 AI 掷骰随机", "Start AI dice random"));
        localAiClient.generate(prompt, getAiMaxTokens(), new LocalAiClient.Callback() {
            @Override
            public void onResult(String text) {
                logLocalModelEvent(t("AI 掷骰随机完成", "AI dice random completed"));
                applyAiRollResult(seq, text);
            }

            @Override
            public void onError(String error) {
                logLocalModelEvent(t("AI 掷骰随机失败：", "AI dice random failed: ") + desensitizeError(error));
                onAiRollResult(seq, null, null, null);
            }
        }, null);
    }

    private void applyAiRollResult(long seq, String text) {
        String[] parts = parseAiRollResult(text);
        if (parts != null) {
            onAiRollResult(seq, parts[0], parts[1], parts[2]);
        } else {
            onAiRollResult(seq, null, null, null);
        }
    }

    private String[] parseAiRollResult(String text) {
        if (text == null) return null;
        text = text.replace("```", "").replace("`", "").trim();
        int pipe1 = text.indexOf('|');
        int pipe2 = text.indexOf('|', pipe1 + 1);
        if (pipe1 < 0 || pipe2 < 0) return null;
        String planet = text.substring(0, pipe1).trim();
        String sign = text.substring(pipe1 + 1, pipe2).trim();
        String housePart = text.substring(pipe2 + 1).trim();
        String houseNum = housePart.replaceAll("[^0-9]", "");
        if (planet.isEmpty() || sign.isEmpty() || houseNum.isEmpty()) return null;
        if (indexOf(RulesEngine.PLANETS, planet) < 0) return null;
        if (indexOf(RulesEngine.SIGNS, sign) < 0) return null;
        int h;
        try {
            h = Integer.parseInt(houseNum);
        } catch (NumberFormatException e) {
            return null;
        }
        if (h < 1 || h > RulesEngine.HOUSE_COUNT) return null;
        return new String[]{planet, sign, String.valueOf(h)};
    }

    private void onAiRollResult(long seq, String planet, String sign, String houseNum) {
        synchronized (aiRollLock) {
            if (seq != rollSeq || !aiRollPending) return;
            aiRollPending = false;
            aiRollPlanet = planet;
            aiRollSign = sign;
            aiRollHouse = houseNum;
        }
    }

    private void onAiRollTimeout(long seq) {
        synchronized (aiRollLock) {
            if (seq != rollSeq || !aiRollPending) return;
            aiRollPending = false;
        }
    }

    private void showResult(String planet, String sign, String houseNum) {
        String question = etQuestion.getText().toString().trim();
        String title = formatTitle(planet, sign, houseNum);
        String head;
        String combo;
        try {
            head = rulesEngine.buildHead(planet, sign, houseNum, question);
            combo = rulesEngine.ruleCombo(planet, sign, houseNum);
        } catch (Exception e) {
            tvResultTitle.setText(title);
            tvResultBody.setText(t("规则文件解析失败：", "Failed to parse rules: ") + e.getMessage()
                    + "\n" + t("请重新安装 App 或检查 assets/rules.json。", "Please reinstall the app or check assets/rules.json."));
            resultCard.setVisibility(View.VISIBLE);
            historyStore.add(planet, sign, houseNum, question);
            renderHistory();
            return;
        }
        tvResultTitle.setText(title);
        tvResultBody.setText(head + combo);
        resultCard.setVisibility(View.VISIBLE);
        tvAiResult.setVisibility(View.GONE);
        String historyId = historyStore.add(planet, sign, houseNum, question);
        renderHistory();
        cacheCurrentResult(historyId, head, combo, planet, sign, houseNum, question);
        loadChatPanel();
        btnAiRetry.setVisibility(View.GONE);
        if (aiEnabled()) {
            tvAiResult.setVisibility(View.VISIBLE);
            tvAiResult.setText(t("正在生成 AI 解读…", "Generating AI interpretation…"));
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
        final String userPrompt;
        try {
            userPrompt = rulesEngine.buildAiPrompt(planet, sign, houseNum, question);
        } catch (Exception e) {
            return;
        }
        historyStore.markAiRequested(historyId);

        if (isRemoteMode()) {
            String url = getApiUrl();
            String key = getApiKey();
            String model = getApiModel();
            if (url.isEmpty() || model.isEmpty()) {
                tvAiStatus.setText(t("外接 API 未配置", "Remote API not configured"));
                handleAiResult(seq, historyId, null);
                return;
            }
            tvAiStatus.setText(t("正在调用外接 API…", "Calling remote API…"));
            OpenAiClient.chatCompletion(url, key, model,
                    buildRemoteMessages(systemPrompt(), userPrompt), getAiMaxTokens(), 0.7f,
                    new OpenAiClient.Callback() {
                        @Override
                        public void onResult(String aiText) {
                            tvAiStatus.setText(t("外接 API 调用成功", "Remote API call succeeded"));
                            handleAiResult(seq, historyId, aiText);
                        }

                        @Override
                        public void onError(String error) {
                            tvAiStatus.setText(t("外接 API 调用失败", "Remote API call failed"));
                            handleAiResult(seq, historyId, null);
                        }
                    });
            return;
        }

        tvAiStatus.setText(t("正在准备本地模型…", "Preparing local model…"));
        logLocalModelEvent(t("准备本地模型…", "Preparing local model…"));
        localAiClient.ensureModel(new LocalAiClient.Callback() {
            @Override
            public void onResult(String text) {
                tvAiStatus.setText(t("正在调用本地模型生成解读…", "Generating with local model…"));
                logLocalModelEvent(t("开始生成 AI 解读", "Start AI interpretation"));
                String prompt = buildChatPrompt(systemPrompt(), userPrompt);
                localAiClient.generate(prompt, getAiMaxTokens(), new LocalAiClient.Callback() {
                    @Override
                    public void onResult(String aiText) {
                        tvAiStatus.setText(t("本地模型调用成功", "Local model call succeeded"));
                        logLocalModelEvent(t("AI 解读生成完成", "AI interpretation completed"));
                        handleAiResult(seq, historyId, aiText);
                    }

                    @Override
                    public void onError(String error) {
                        tvAiStatus.setText(t("本地模型调用失败", "Local model call failed"));
                        logLocalModelEvent(t("AI 解读生成失败：", "AI interpretation failed: ") + desensitizeError(error));
                        handleAiResult(seq, historyId, null);
                    }
                }, percent -> {
                    String label = t("正在生成 AI 解读…", "Generating AI interpretation…");
                    String status = t("正在调用本地模型生成解读", "Generating with local model");
                    tvAiResult.setText(label + " " + percent + "%");
                    tvAiStatus.setText(status + " " + percent + "%");
                    if (percent % 25 == 0) {
                        logLocalModelEvent(t("生成进度", "Generation progress") + " " + percent + "%");
                    }
                });
            }

            @Override
            public void onError(String error) {
                tvAiStatus.setText(t("本地模型准备失败", "Local model preparation failed"));
                logLocalModelEvent(t("本地模型准备失败：", "Local model preparation failed: ") + desensitizeError(error));
                handleAiResult(seq, historyId, null);
            }
        });
    }

    private String cleanAiOutput(String text) {
        if (text == null) return "";
        // Truncate at the first occurrence of any special/end token
        String[] stopTokens = {
                "<|im_end|>", "<|im_start|>", "<|think|>", "<|/think|>", "<|end|>",
                "<|eot_id|>", "<|end_of_text|>", "<|start_header_id|>", "<|end_header_id|>",
                "<|begin_of_text|>", "<|user|>", "<|assistant|>", "<end_of_turn>", "<start_of_turn>"
        };
        for (String token : stopTokens) {
            int idx = text.indexOf(token);
            if (idx >= 0) text = text.substring(0, idx);
        }
        // Remove markdown code blocks
        text = text.replaceAll("```[\\s\\S]*?```", "");
        text = text.replaceAll("`([^`]*)`", "$1");
        // Trim and collapse whitespace
        text = text.trim();
        text = text.replaceAll("\\n\\s*\\n", "\\n");
        String stopped = text;
        // Filter meta/explanation lines and numbered list items
        String[] metaPhrases = {
                "段解释", "词汇选择", "逻辑构建", "文本可视化", "解释部分", "解释关键词",
                "1 段", "2 段", "3 段", "注：", "建议：", "说明："
        };
        String[] parts = text.split("\\n");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) continue;
            boolean meta = false;
            for (String p : metaPhrases) {
                if (trimmed.contains(p)) {
                    meta = true;
                    break;
                }
            }
            if (meta) continue;
            if (trimmed.matches("^\\d+[\\.、].*")) continue;
            if (sb.length() > 0) sb.append("\n");
            sb.append(trimmed);
        }
        // Remove repeated paragraphs/sentences globally
        parts = sb.toString().split("\\n");
        sb = new StringBuilder();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) continue;
            if (seen.contains(trimmed)) continue;
            seen.add(trimmed);
            if (sb.length() > 0) sb.append("\n");
            sb.append(trimmed);
        }
        String result = sb.toString().trim();
        // Fallback to the stop-truncated text if meta-filtering removed everything
        if (result.isEmpty() && !stopped.isEmpty()) {
            result = stopped;
            if (result.length() > 200) {
                result = result.substring(0, 200) + "…";
            }
        }
        // Limit length
        if (result.length() > 200) {
            result = result.substring(0, 200) + "…";
        }
        return result;
    }

    private int modelSizeTier(String modelId) {
        String text = (modelId == null ? "" : modelId).toLowerCase(Locale.US);
        try {
            java.util.regex.Pattern p = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*b");
            java.util.regex.Matcher m = p.matcher(text);
            if (m.find()) {
                float size = Float.parseFloat(m.group(1));
                if (size <= 1.0f) return 1;
                if (size <= 3.0f) return 2;
                return 3;
            }
        } catch (Exception ignored) {
        }
        if (text.contains("lfm") || text.contains("phi-mini") || text.contains("tiny")) return 1;
        if (text.contains("phi") || text.contains("gemma-2b")) return 2;
        return 2;
    }

    private String buildSystemPrompt(int maxTokens, String modelId) {
        StringBuilder sb = new StringBuilder();
        if (IS_EN) {
            sb.append("You are AstroDice, an astrological dice interpreter. ");
            if (maxTokens <= 64) {
                sb.append("Give only one concise sentence interpreting the dice. ");
            } else if (maxTokens <= 128) {
                sb.append("Write one plain-text paragraph (2-3 sentences, ~60 words) interpreting the dice. End with one Do and one Don't. ");
            } else {
                sb.append("Write one plain-text paragraph interpreting the dice. 2-3 sentences, ~80 words. End with one Do and one Don't. ");
            }
            sb.append("Do not use markdown, code blocks, lists, bullets, special tokens, or meta instructions. ");
            sb.append("Do not explain the rules, apologize, repeat sentences, or show your reasoning. ");
            sb.append("Reply in English only.");
        } else {
            sb.append("你是占星骰子解读者。 ");
            if (maxTokens <= 64) {
                sb.append("只写一句话给出结论。 ");
            } else if (maxTokens <= 128) {
                sb.append("根据骰面写一段中文解读（2-3 句，约 60 字），最后给一句宜/忌建议。 ");
            } else {
                sb.append("根据骰面写一段中文解读（50-80 字），先概括再细节，最后给一句宜/忌建议。 ");
            }
            sb.append("不要使用 markdown、代码块、列表、序号、<|think|> 等特殊标记，也不要输出任何元说明或提纲。 ");
            sb.append("不要解释规则、不要道歉、不要重复句子、不要展示思考过程。 ");
            sb.append("请用中文回复。");
        }
        return sb.toString();
    }

    private String systemPrompt() {
        return buildSystemPrompt(getAiMaxTokens(), modelManager.getCurrentModelId());
    }

    private String buildChatPrompt(String system, String user) {
        String template = detectTemplate(modelManager.getCurrentModelId());
        if ("llama3".equals(template)) {
            return "<|begin_of_text|><|start_header_id|>system<|end_header_id|>\n\n" + system + "<|eot_id|>"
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
        return "<|im_start|>system\n" + system + "<|im_end|>\n"
                + "<|im_start|>user\n" + user + "<|im_end|>\n"
                + "<|im_start|>assistant\n";
    }

    private String detectTemplate(String modelId) {
        String text = (modelId == null ? "" : modelId).toLowerCase(Locale.US);
        if (text.contains("lfm") || text.contains("liquid")) return "lfm";
        if (text.contains("phi")) return "phi3";
        if (text.contains("gemma")) return "gemma";
        if (text.contains("qwen") || text.contains("chatglm") || text.contains("baichuan")) return "qwen2";
        return "llama3";
    }

    private void handleAiResult(long seq, String historyId, String result) {
        if (seq != rollSeq) return;
        result = cleanAiOutput(result);
        if (result == null || result.isEmpty()) {
            if (historyId.equals(currentHistoryId)) {
                tvAiResult.setText(t("AI 解读生成失败", "AI interpretation failed"));
                btnAiRetry.setVisibility(View.VISIBLE);
            }
            return;
        }
        historyStore.updateAi(historyId, result);
        String title = formatTitle(currentPlanet, currentSign, currentHouse);
        chatStore.addMessage(historyId, title, "assistant", result);
        if (historyId.equals(currentHistoryId)) {
            btnAiRetry.setVisibility(View.GONE);
            tvAiResult.setText("✦AI " + result);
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
        chatTitle.setText(t("AI 对话", "AI Chat"));
        chatMessages.removeAllViews();
        TextView hint = new TextView(this);
        hint.setText(t("请先掷骰子", "Please roll the dice first"));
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
            hint.setText(t("请先在 AI 配置中启用 AI 解读", "Please enable AI in settings"));
            hint.setTextColor(0x88FFFFFF);
            hint.setTextSize(14);
            hint.setGravity(Gravity.CENTER);
            chatMessages.addView(hint);
            etChatInput.setEnabled(false);
            btnChatSend.setEnabled(false);
            return;
        }
        chatTitle.setText(t("AI 对话", "AI Chat"));
        String title = formatTitle(currentPlanet, currentSign, currentHouse);
        String diceContext;
        try {
            diceContext = rulesEngine.buildAiPrompt(currentPlanet, currentSign, currentHouse, currentQuestion);
        } catch (Exception e) {
            toast(t("构建对话上下文失败：", "Failed to build chat context: ") + e.getMessage());
            return;
        }
        String systemContent = systemPrompt() + "\n\n" + diceContext;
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
            toast(t("请先掷骰子", "Please roll the dice first"));
            return;
        }
        String text = etChatInput.getText().toString().trim();
        if (text.isEmpty()) return;
        etChatInput.setText("");
        String title = formatTitle(currentPlanet, currentSign, currentHouse);
        addChatMessageView("user", text);
        chatStore.addMessage(currentHistoryId, title, "user", text);
        chatScroll.post(() -> chatScroll.fullScroll(ScrollView.FOCUS_DOWN));
        sendChatMessage(title);
    }

    private TextView addChatMessageView(String role, String content) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(6), 0, dp(6));

        TextView bubble = new TextView(this);
        bubble.setText(content);
        bubble.setTextSize(14);
        if ("user".equals(role)) {
            bubble.setTextColor(0xFFFFFFFF);
            bubble.setBackgroundResource(R.drawable.chat_bubble_user);
        } else {
            bubble.setTextColor(0xFFE8E8E8);
            bubble.setBackgroundResource(R.drawable.chat_bubble_ai);
        }
        bubble.setPadding(dp(12), dp(10), dp(12), dp(10));
        bubble.setTextIsSelectable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        if ("user".equals(role)) {
            lp.gravity = Gravity.END;
            lp.leftMargin = dp(40);
        } else {
            lp.gravity = Gravity.START;
            lp.rightMargin = dp(40);
        }
        bubble.setLayoutParams(lp);
        row.addView(bubble);
        chatMessages.addView(row);
        return bubble;
    }

    private void sendChatMessage(String title) {
        final TextView pendingBubble = addChatMessageView("assistant", t("正在生成…", "Generating..."));
        chatScroll.post(() -> chatScroll.fullScroll(ScrollView.FOCUS_DOWN));

        if (isRemoteMode()) {
            String url = getApiUrl();
            String key = getApiKey();
            String model = getApiModel();
            if (url.isEmpty() || model.isEmpty()) {
                pendingBubble.setText(IS_EN ? "(Remote API not configured)" : "（外接 API 未配置）");
                return;
            }
            OpenAiClient.chatCompletion(url, key, model, chatStore.messages(currentHistoryId), getAiMaxTokens(), 0.7f,
                    new OpenAiClient.Callback() {
                        @Override
                        public void onResult(String text) {
                            text = cleanAiOutput(text);
                            pendingBubble.setText(text);
                            chatStore.addMessage(currentHistoryId, title, "assistant", text);
                            chatScroll.post(() -> chatScroll.fullScroll(ScrollView.FOCUS_DOWN));
                            renderHistory();
                        }

                        @Override
                        public void onError(String error) {
                            String err = IS_EN ? "(AI reply failed: " + error + ")" : "（AI 回复失败：" + error + "）";
                            pendingBubble.setText(err);
                            chatScroll.post(() -> chatScroll.fullScroll(ScrollView.FOCUS_DOWN));
                            renderHistory();
                        }
                    });
            return;
        }

        final String prompt = chatStore.toPrompt(currentHistoryId, systemPrompt(), detectTemplate(modelManager.getCurrentModelId()));
        logLocalModelEvent(t("开始 AI 对话回复", "Start AI chat reply"));
        localAiClient.generate(prompt, getAiMaxTokens(), new LocalAiClient.Callback() {
            @Override
            public void onResult(String text) {
                logLocalModelEvent(t("AI 对话回复完成", "AI chat reply completed"));
                text = cleanAiOutput(text);
                pendingBubble.setText(text);
                chatStore.addMessage(currentHistoryId, title, "assistant", text);
                chatScroll.post(() -> chatScroll.fullScroll(ScrollView.FOCUS_DOWN));
                renderHistory();
            }

            @Override
            public void onError(String error) {
                logLocalModelEvent(t("AI 对话回复失败：", "AI chat reply failed: ") + desensitizeError(error));
                String err = IS_EN ? "(AI reply failed: " + error + ")" : "（AI 回复失败：" + error + "）";
                pendingBubble.setText(err);
                chatScroll.post(() -> chatScroll.fullScroll(ScrollView.FOCUS_DOWN));
                renderHistory();
            }
        }, percent -> {
            String label = t("正在生成", "Generating");
            pendingBubble.setText(label + " " + percent + "%");
            if (percent % 25 == 0) {
                logLocalModelEvent(t("对话生成进度", "Chat generation progress") + " " + percent + "%");
            }
        });
    }

    // ---------- AI 设置 ----------

    private SharedPreferences sp() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private boolean aiEnabled() {
        return sp().getBoolean("ai_enabled", true);
    }

    private boolean isRemoteMode() {
        return "remote".equals(sp().getString("ai_mode", "local"));
    }

    private String getApiUrl() {
        return sp().getString("ai_api_url", "").trim();
    }

    private String getApiKey() {
        return sp().getString("ai_api_key", "").trim();
    }

    private String getApiModel() {
        return sp().getString("ai_model", "").trim();
    }

    private int getAiMaxTokens() {
        String saved = sp().getString("ai_output_length", null);
        if ("fast".equals(saved)) return 64;
        if ("balanced".equals(saved)) return 128;
        if ("quality".equals(saved)) return 256;
        if ("max".equals(saved)) return 512;
        return getRecommendedOutputLength();
    }

    private int getRecommendedOutputLength() {
        DeviceProfiler.Profile p = DeviceProfiler.profile(this);
        long gb = p.totalRamBytes / (1024L * 1024L * 1024L);
        if (gb >= 8 || "HIGH".equals(p.tier)) return 256;
        if (gb >= 4 || "MID".equals(p.tier)) return 128;
        return 64;
    }

    private String getRecommendedOutputLengthLabel() {
        int len = getRecommendedOutputLength();
        if (len <= 64) return t("快速", "Fast");
        if (len <= 128) return t("均衡", "Balanced");
        if (len <= 256) return t("质量", "Quality");
        return t("超长", "Max");
    }

    private String labelForLength(String length) {
        if ("fast".equals(length)) return t("快速", "Fast");
        if ("balanced".equals(length)) return t("均衡", "Balanced");
        if ("quality".equals(length)) return t("质量", "Quality");
        return t("超长", "Max");
    }

    private void setupAiConfigPanel() {
        tvTabMain.setOnClickListener(v -> selectTab(0));
        tvTabAiConfig.setOnClickListener(v -> selectTab(1));

        cbAiEnabled.setChecked(sp().getBoolean("ai_enabled", true));
        String mode = sp().getString("ai_mode", "local");
        rbAiLocal.setChecked("local".equals(mode));
        rbAiRemote.setChecked("remote".equals(mode));
        etAiApiUrl.setText(sp().getString("ai_api_url", ""));
        etAiApiKey.setText(sp().getString("ai_api_key", ""));
        etAiModel.setText(sp().getString("ai_model", ""));

        int recommend = getRecommendedOutputLength();
        tvOutputLengthRecommend.setText(t("模型推荐：", "Model recommends: ") + getRecommendedOutputLengthLabel()
                + " (" + recommend + " tokens)");
        String savedLen = sp().getString("ai_output_length", null);
        if (savedLen == null) {
            savedLen = recommend == 64 ? "fast" : recommend == 128 ? "balanced" : recommend == 256 ? "quality" : "max";
        }
        rbLenFast.setChecked("fast".equals(savedLen));
        rbLenBalanced.setChecked("balanced".equals(savedLen));
        rbLenQuality.setChecked("quality".equals(savedLen));
        rbLenMax.setChecked("max".equals(savedLen));

        rgAiOutputLength.setOnCheckedChangeListener((group, checkedId) -> {
            String length = rbLenFast.isChecked() ? "fast" :
                    rbLenBalanced.isChecked() ? "balanced" :
                            rbLenQuality.isChecked() ? "quality" : "max";
            sp().edit().putString("ai_output_length", length).apply();
            int tokens = getAiMaxTokens();
            tvOutputLengthRecommend.setText(t("当前选择：", "Current selection: ") + labelForLength(length)
                    + " (" + tokens + " tokens)");
        });

        btnAiSave.setOnClickListener(v -> saveAiSettings());
        btnAiTest.setOnClickListener(v -> testAiConnection());
        btnGetDeviceInfo.setOnClickListener(v -> getDeviceInfo());
        btnSearchModels.setOnClickListener(v -> searchModels());
        btnLoadModel.setOnClickListener(v -> loadCurrentModel());
        btnClearModelLog.setOnClickListener(v -> clearLocalModelLog());

        rgAiMode.setOnCheckedChangeListener((group, checkedId) -> updateAiModePanels());
        setupLogScroll();
        updateAiModePanels();
        refreshInstalledModels();
        refreshLocalModelStatus();

        if (IS_EN) {
            cbAiEnabled.setText("Enable AI interpretation");
            rbAiLocal.setText("Local model");
            rbAiRemote.setText("Remote API");
            etAiApiUrl.setHint("API base URL, e.g. https://api.openai.com/v1");
            etAiApiKey.setHint("API Key");
            etAiModel.setHint("Model name");
            btnAiTest.setText("Test");
            btnAiSave.setText("Save");
            btnGetDeviceInfo.setText("Get device info");
            btnSearchModels.setText("Search models");
            btnLoadModel.setText("Load current model");
            btnClearModelLog.setText("Clear");
            rbLenFast.setText("Fast 64");
            rbLenBalanced.setText("Balanced 128");
            rbLenQuality.setText("Quality 256");
            rbLenMax.setText("Max 512");
        }
    }

    private void setupLogScroll() {
        svLocalModelLog.setOnTouchListener(new View.OnTouchListener() {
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
                        boolean atTop = !svLocalModelLog.canScrollVertically(-1);
                        boolean atBottom = !svLocalModelLog.canScrollVertically(1);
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
    }

    private void clearLocalModelLog() {
        localModelLog.setLength(0);
        tvLocalModelLog.setText(t("暂无日志", "No logs yet"));
    }

    private void selectTab(int tab) {
        selectedTab = tab;
        mainScroll.setVisibility(tab == 0 ? View.VISIBLE : View.GONE);
        aiConfigScroll.setVisibility(tab == 1 ? View.VISIBLE : View.GONE);
        tvTabMain.setTextColor(tab == 0 ? ACCENT : 0x88FFFFFF);
        tvTabMain.setTypeface(null, tab == 0 ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        tvTabAiConfig.setTextColor(tab == 1 ? ACCENT : 0x88FFFFFF);
        tvTabAiConfig.setTypeface(null, tab == 1 ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
    }

    private void saveAiSettings() {
        String length = rbLenFast.isChecked() ? "fast" :
                rbLenBalanced.isChecked() ? "balanced" :
                        rbLenQuality.isChecked() ? "quality" : "max";
        sp().edit()
                .putBoolean("ai_enabled", cbAiEnabled.isChecked())
                .putString("ai_mode", rbAiRemote.isChecked() ? "remote" : "local")
                .putString("ai_api_url", etAiApiUrl.getText().toString().trim())
                .putString("ai_api_key", etAiApiKey.getText().toString().trim())
                .putString("ai_model", etAiModel.getText().toString().trim())
                .putString("ai_output_length", length)
                .apply();
        if (rbAiLocal.isChecked() && modelManager.getCurrentModelId() == null) {
            modelManager.setCurrentModelId(BuildConfig.DEFAULT_MODEL.replace(".gguf", ""));
        }
        updateAiModePanels();
        updateAiModelLabel();
        refreshInstalledModels();
        refreshLocalModelStatus();
        tvAiConfigStatus.setText(t("已保存", "Saved"));
    }

    private void testAiConnection() {
        String url = etAiApiUrl.getText().toString().trim();
        String key = etAiApiKey.getText().toString().trim();
        String model = etAiModel.getText().toString().trim();
        if (url.isEmpty() || model.isEmpty()) {
            tvAiConfigStatus.setText(t("请填写 API 地址和模型名称", "Please enter API URL and model"));
            return;
        }
        tvAiConfigStatus.setText(t("正在测试连接…", "Testing connection…"));
        try {
            JSONArray messages = new JSONArray();
            messages.put(new JSONObject().put("role", "system").put("content", "You are a helpful assistant."));
            messages.put(new JSONObject().put("role", "user").put("content", "Hi"));
            OpenAiClient.chatCompletion(url, key, model, messages, 5, 0.7f, new OpenAiClient.Callback() {
                @Override
                public void onResult(String text) {
                    tvAiConfigStatus.setText(t("连接成功：", "Connected: ") + text.trim());
                }

                @Override
                public void onError(String error) {
                    tvAiConfigStatus.setText(t("连接失败：", "Failed: ") + error);
                }
            });
        } catch (Exception e) {
            tvAiConfigStatus.setText(t("连接失败：", "Failed: ") + e.getMessage());
        }
    }

    private void updateAiModePanels() {
        boolean local = rbAiLocal.isChecked();
        aiLocalPanel.setVisibility(local ? View.VISIBLE : View.GONE);
        aiRemotePanel.setVisibility(local ? View.GONE : View.VISIBLE);
    }

    private void refreshLocalModelStatus() {
        String currentId = modelManager.getCurrentModelId();
        if (currentId == null) currentId = BuildConfig.DEFAULT_MODEL.replace(".gguf", "");
        File f = modelManager.getModelFile(currentId);
        boolean exists = f != null && f.exists();
        String status = t("当前模型：", "Current model: ") + currentId;
        if (exists) {
            status += " (" + DeviceProfiler.formatSize(f.length()) + ")";
        } else {
            status += " " + t("未下载", "not downloaded");
        }
        if (localAiClient.isModelReady()) {
            status += " / " + t("已加载", "loaded");
        } else if (localAiClient.isPreparing()) {
            status += " / " + t("准备中", "preparing");
        } else {
            status += " / " + t("未加载", "not loaded");
        }
        tvLocalModelStatus.setText(status);
    }

    private void refreshInstalledModels() {
        llInstalledModels.removeAllViews();
        final String currentId = modelManager.getCurrentModelId();
        java.util.List<ModelManager.InstalledModel> list = modelManager.getInstalledModels();
        if (list.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(t("暂无已安装模型", "No installed models"));
            empty.setTextColor(0x88FFFFFF);
            empty.setTextSize(13);
            llInstalledModels.addView(empty);
            return;
        }
        for (final ModelManager.InstalledModel m : list) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, dp(8), 0, dp(8));

            TextView tv = new TextView(this);
            String label = m.name + " (" + DeviceProfiler.formatSize(m.sizeBytes) + ")";
            if (m.id.equals(currentId)) label += " ✓";
            tv.setText(label);
            tv.setTextColor(0xDDFFFFFF);
            tv.setTextSize(13);
            row.addView(tv);

            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);

            if (!m.id.equals(currentId)) {
                Button btnSwitch = smallButton(t("切换", "Switch"));
                btnSwitch.setOnClickListener(v -> {
                    modelManager.setCurrentModelId(m.id);
                    localAiClient.unload();
                    refreshInstalledModels();
                    refreshLocalModelStatus();
                    updateAiModelLabel();
                    toast(t("已切换模型，请重新加载", "Switched model, please reload"));
                });
                btns.addView(btnSwitch);
            }
            Button btnDel = smallButton(t("删除", "Delete"));
            btnDel.setOnClickListener(v -> {
                if (m.id.equals(currentId)) localAiClient.unload();
                modelManager.deleteModel(m.id);
                refreshInstalledModels();
                refreshLocalModelStatus();
                updateAiModelLabel();
            });
            btns.addView(btnDel);
            row.addView(btns);

            View div = new View(this);
            div.setBackgroundColor(0x22FFFFFF);
            row.addView(div, new LinearLayout.LayoutParams(-1, dp(1)));

            llInstalledModels.addView(row);
        }
    }

    private Button smallButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(0xFFFFFFFF);
        b.setBackgroundResource(R.drawable.btn_bg);
        b.setTextSize(11);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(32));
        lp.rightMargin = dp(6);
        b.setLayoutParams(lp);
        return b;
    }

    private void getDeviceInfo() {
        tvDeviceInfo.setText(t("正在探测…", "Profiling…"));
        new Thread(() -> {
            DeviceProfiler.Profile p = DeviceProfiler.profile(MainActivity.this);
            final String info = formatDeviceInfo(p);
            handler.post(() -> tvDeviceInfo.setText(info));
        }).start();
    }

    private void searchModels() {
        tvSearchStatus.setText(t("正在获取设备信息…", "Profiling device…"));
        final DeviceProfiler.Profile profile = DeviceProfiler.profile(this);
        handler.post(() -> tvDeviceInfo.setText(formatDeviceInfo(profile)));

        final java.util.List<String> base = buildDefaultKeywords(profile);
        tvSearchStatus.setText(t("正在探测最佳搜索源…", "Probing best search source…"));
        logLocalModelEvent(t("正在探测最佳搜索源…", "Probing best search source…"));
        java.util.List<String> candidates = java.util.Arrays.asList(ModelHubSearch.MODELSCOPE, ModelHubSearch.HF_MIRROR, ModelHubSearch.HF);
        SourceSelector.selectBestSource(candidates, new SourceSelector.Callback() {
            @Override
            public void onResult(String source, int latencyMs) {
                logLocalModelEvent(t("已选择搜索源：", "Selected source: ") + sourceName(source) + " (" + latencyMs + "ms)");
                doSearch(base, source);
            }

            @Override
            public void onError(String error) {
                logLocalModelEvent(t("探测搜索源失败：", "Source probe failed: ") + desensitizeError(error));
                tvSearchStatus.setText(t("当前网络无法访问模型仓库，请检查网络或稍后再试", "Cannot reach model hubs. Please check network and retry."));
            }
        });
    }

    private String formatDeviceInfo(DeviceProfiler.Profile p) {
        StringBuilder sb = new StringBuilder();
        sb.append(t("总内存：", "Total RAM: ")).append(DeviceProfiler.formatSize(p.totalRamBytes)).append("\n");
        sb.append(t("可用内存：", "Available RAM: ")).append(DeviceProfiler.formatSize(p.availRamBytes)).append("\n");
        sb.append(t("CPU 核心：", "CPU cores: ")).append(p.cpuCores).append("\n");
        sb.append(t("CPU 最高频：", "Max CPU freq: ")).append(p.maxFreqKhz / 1000).append(" MHz\n");
        sb.append(t("ABI：", "ABI: ")).append(p.abi).append("\n");
        sb.append(t("性能等级：", "Performance tier: ")).append(p.tier);
        return sb.toString();
    }

    private java.util.List<String> buildDefaultKeywords(DeviceProfiler.Profile profile) {
        java.util.List<String> list = new java.util.ArrayList<>();
        long totalGb = profile.totalRamBytes / (1024L * 1024L * 1024L);
        boolean high = totalGb >= 8 || "HIGH".equals(profile.tier);
        if (IS_EN) {
            if (high) {
                list.add("llama-3.2-3b-instruct q4_k_m gguf");
                list.add("qwen3-1.7b-instruct q4_k_m gguf");
            } else {
                list.add("llama-3.2-1b-instruct q4_k_m gguf");
                list.add("qwen3-1.7b-instruct q4_k_m gguf");
            }
            list.add("phi-4-mini-instruct q4_k_m gguf");
            list.add("gemma-2-2b-it q4_k_m gguf");
        } else {
            if (high) {
                list.add("qwen2.5-3b-instruct q4_k_m gguf");
                list.add("qwen3-1.7b-instruct q4_k_m gguf");
            } else {
                list.add("qwen2.5-1.5b-instruct q4_k_m gguf");
                list.add("qwen3-1.7b-instruct q4_k_m gguf");
            }
            list.add("phi-4-mini-instruct q4_k_m gguf");
            list.add("qwen2.5-0.5b-instruct q4_k_m gguf");
        }
        return list;
    }

    private java.util.List<String> defaultKeywords() {
        return buildDefaultKeywords(DeviceProfiler.profile(this));
    }

    private java.util.List<String> sanitizeKeywords(java.util.List<String> raw) {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        for (String s : raw) {
            if (s == null) continue;
            String kw = s.trim().replaceAll("[^a-zA-Z0-9._\\-\\s]", " ").replaceAll("\\s+", " ").trim();
            if (kw.length() < 3 || kw.length() > 60) continue;
            if (kw.matches("^[0-9\\s]+$")) continue;
            if (containsChinese(kw)) continue;
            set.add(kw);
        }
        return new java.util.ArrayList<>(set);
    }

    private boolean containsChinese(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            if (Character.UnicodeBlock.of(s.charAt(i)) == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS) return true;
        }
        return false;
    }

    private void doSearch(java.util.List<String> keywords, String preferredSource) {
        java.util.List<String> clean = sanitizeKeywords(keywords);
        if (clean.isEmpty()) clean = defaultKeywords();
        String joined = TextUtils.join(", ", clean);
        tvSearchStatus.setText(t("正在用 ", "Searching with ") + sourceName(preferredSource) + t(" 搜索：", ": ") + joined);
        llSearchResults.removeAllViews();
        ModelHubSearch.search(clean, preferredSource, new ModelHubSearch.Callback() {
            @Override
            public void onResult(java.util.List<ModelHubSearch.ModelInfo> models, String sourceUsed) {
                renderSearchResults(models, sourceUsed);
                tvSearchStatus.setText(t("搜索完成（" + sourceName(sourceUsed) + "），找到 ", "Search complete (" + sourceName(sourceUsed) + "), found ") + models.size() + t(" 个模型", " models"));
            }
            @Override
            public void onError(String error) {
                tvSearchStatus.setText(t("搜索失败：", "Search failed: ") + error);
            }
        });
    }

    private String sourceName(String url) {
        return ModelHubSearch.sourceName(url);
    }

    private void renderSearchResults(java.util.List<ModelHubSearch.ModelInfo> models, String sourceUsed) {
        llSearchResults.removeAllViews();
        if (sourceUsed != null && !sourceUsed.isEmpty()) {
            TextView src = new TextView(this);
            src.setText(t("来源：", "Source: ") + sourceName(sourceUsed));
            src.setTextColor(0x77FFFFFF);
            src.setTextSize(12);
            llSearchResults.addView(src);
        }
        if (models.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(t("未找到模型，请检查网络后重试", "No models found. Check network and retry"));
            empty.setTextColor(0x88FFFFFF);
            empty.setTextSize(13);
            llSearchResults.addView(empty);
            return;
        }
        java.util.Set<String> installedIds = new java.util.HashSet<>();
        for (ModelManager.InstalledModel im : modelManager.getInstalledModels()) installedIds.add(im.id);
        for (final ModelHubSearch.ModelInfo info : models) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackgroundResource(R.drawable.card_bg);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
            rowLp.bottomMargin = dp(8);
            row.setLayoutParams(rowLp);

            TextView tvName = new TextView(this);
            tvName.setText(info.name);
            tvName.setTextColor(ACCENT);
            tvName.setTextSize(13);
            tvName.setTypeface(null, android.graphics.Typeface.BOLD);
            row.addView(tvName);

            TextView tvMeta = new TextView(this);
            String sizeLabel = info.sizeBytes > 0 ? DeviceProfiler.formatSize(info.sizeBytes) : t("未知大小", "Unknown size");
            tvMeta.setText(sizeLabel + " · " + ("zh".equals(info.language) ? "中文" : "EN") + " · " + info.template);
            tvMeta.setTextColor(0xBBFFFFFF);
            tvMeta.setTextSize(11);
            tvMeta.setPadding(0, dp(2), 0, dp(6));
            row.addView(tvMeta);

            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);

            final TextView tvProgress = new TextView(this);
            tvProgress.setTextColor(0x99FFFFFF);
            tvProgress.setTextSize(11);
            tvProgress.setVisibility(View.GONE);

            if (installedIds.contains(info.id)) {
                Button btnSwitch = smallButton(t("已安装·切换", "Installed·Switch"));
                btnSwitch.setOnClickListener(v -> {
                    modelManager.setCurrentModelId(info.id);
                    localAiClient.unload();
                    refreshInstalledModels();
                    refreshLocalModelStatus();
                    updateAiModelLabel();
                    toast(t("已切换模型", "Switched model"));
                });
                btns.addView(btnSwitch);
            } else {
                Button btnDownload = smallButton(t("下载", "Download"));
                btnDownload.setOnClickListener(v -> {
                    btnDownload.setEnabled(false);
                    tvProgress.setVisibility(View.VISIBLE);
                    tvProgress.setText("0%");
                    File tmp = modelManager.getTempFile(info.id);
                    File out = modelManager.getModelFile(info.id);
                    ModelDownloader.download(info.downloadUrl, tmp, out, info.sizeBytes, new ModelDownloader.ProgressCallback() {
                        @Override
                        public void onProgress(long downloaded, long total, int percent) {
                            tvProgress.setText(percent + "% (" + DeviceProfiler.formatSize(downloaded) + "/" + DeviceProfiler.formatSize(total) + ")");
                        }
                        @Override
                        public void onComplete(File file) {
                            btnDownload.setEnabled(true);
                            btnDownload.setText(t("已下载", "Downloaded"));
                            tvProgress.setText(t("下载完成", "Download complete"));
                            refreshInstalledModels();
                            refreshLocalModelStatus();
                        }
                        @Override
                        public void onError(String error) {
                            btnDownload.setEnabled(true);
                            tvProgress.setText(t("下载失败：", "Download failed: ") + error);
                        }
                    });
                });
                btns.addView(btnDownload);
                btns.addView(tvProgress);
            }
            row.addView(btns);

            llSearchResults.addView(row);
        }
    }

    private void loadCurrentModel() {
        tvLocalModelStatus.setText(t("正在加载当前模型…", "Loading current model…"));
        logLocalModelEvent(t("正在加载模型…", "Loading model…"));
        localAiClient.ensureModel(new LocalAiClient.Callback() {
            @Override
            public void onResult(String text) {
                refreshLocalModelStatus();
                logLocalModelEvent(t("模型加载成功", "Model loaded"));
                toast(t("模型加载成功", "Model loaded"));
                updateAiModelLabel();
            }
            @Override
            public void onError(String error) {
                refreshLocalModelStatus();
                logLocalModelEvent(t("模型加载失败：", "Failed to load model: ") + desensitizeError(error));
                toast(t("模型加载失败：", "Failed to load model: ") + error);
            }
        });
    }

    private void logLocalModelEvent(String event) {
        if (tvLocalModelLog == null) return;
        String time = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(new java.util.Date());
        localModelLog.append("[").append(time).append("] ").append(event).append("\n");
        trimLocalModelLog();
        final String text = localModelLog.length() == 0 ? t("暂无日志", "No logs yet") : localModelLog.toString();
        tvLocalModelLog.setText(text);
        tvLocalModelLog.post(() -> {
            View parent = (View) tvLocalModelLog.getParent();
            if (parent instanceof ScrollView) {
                ((ScrollView) parent).fullScroll(ScrollView.FOCUS_DOWN);
            }
        });
    }

    private void trimLocalModelLog() {
        String[] lines = localModelLog.toString().split("\n");
        if (lines.length <= MAX_LOCAL_MODEL_LOG_LINES) return;
        int start = lines.length - MAX_LOCAL_MODEL_LOG_LINES;
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < lines.length; i++) {
            if (sb.length() > 0) sb.append("\n");
            sb.append(lines[i]);
        }
        localModelLog.setLength(0);
        localModelLog.append(sb);
    }

    private String desensitizeError(String error) {
        if (error == null) return "";
        String e = error;
        int idx = e.lastIndexOf('/');
        if (idx >= 0) e = e.substring(idx + 1);
        idx = e.lastIndexOf('\\');
        if (idx >= 0) e = e.substring(idx + 1);
        if (e.length() > 120) e = e.substring(0, 120) + "…";
        return e;
    }

    private void updateAiModelLabel() {
        if (isRemoteMode()) {
            String model = getApiModel();
            tvAiModel.setText(t("外接 API：", "Remote API: ") + (model.isEmpty() ? t("未配置", "Not configured") : model));
        } else {
            String id = modelManager.getCurrentModelId();
            if (id == null) id = BuildConfig.DEFAULT_MODEL.replace(".gguf", "");
            tvAiModel.setText(t("本地 AI 模型：", "Local AI: ") + id);
        }
    }

    private JSONArray buildRemoteMessages(String system, String user) {
        JSONArray messages = new JSONArray();
        try {
            messages.put(new JSONObject().put("role", "system").put("content", system));
            messages.put(new JSONObject().put("role", "user").put("content", user));
        } catch (Exception ignored) {
        }
        return messages;
    }

    private void applyChatOpen() {
        chatBody.setVisibility(chatOpen ? View.VISIBLE : View.GONE);
        chatArrow.setText(chatOpen ? "▾" : "▸");
        ViewGroup.LayoutParams lp = chatPanel.getLayoutParams();
        if (lp != null) {
            lp.height = chatOpen && chatExpandedHeight > 0 ? chatExpandedHeight : ViewGroup.LayoutParams.WRAP_CONTENT;
            chatPanel.setLayoutParams(lp);
        }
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
                empty.setText(showFavoritesOnly ? t("还没有收藏", "No favorites yet") : t("还没有记录", "No records yet"));
                empty.setTextColor(0x88FFFFFF);
                historyList.addView(empty);
                return;
            }
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null) continue;
                if (it.optBoolean("fav", false) != showFavoritesOnly) continue;

                final String itemId = it.optString("id");
                final JSONObject openIt = it;
                String q = it.optString("question");
                String title = formatTitle(it.optString("planet"), it.optString("sign"), it.optString("house"));

                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackgroundResource(R.drawable.card_bg);
                card.setPadding(dp(14), dp(12), dp(14), dp(12));
                LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
                cardLp.bottomMargin = dp(10);
                card.setLayoutParams(cardLp);
                card.setOnClickListener(v -> openHistory(openIt));
                card.setOnLongClickListener(v -> {
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle(t("删除记录", "Delete Record"))
                            .setMessage(t("确定要删除这条记录吗？", "Are you sure you want to delete this record?"))
                            .setPositiveButton(t("确定", "OK"), (d, which) -> {
                                historyStore.delete(itemId);
                                chatStore.delete(itemId);
                                renderHistory();
                                toast(t("已删除该记录", "Record deleted"));
                            })
                            .setNegativeButton(t("取消", "Cancel"), null)
                            .show();
                    return true;
                });

                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);

                TextView tvTitle = new TextView(this);
                tvTitle.setText(title + (it.optString("ai").isEmpty() ? "" : "   ✦AI"));
                tvTitle.setTextColor(ACCENT);
                tvTitle.setTextSize(14);
                tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
                tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
                row.addView(tvTitle);

                TextView chatMark = new TextView(this);
                chatMark.setText(chatStore.hasSession(itemId) ? "💬" : "");
                chatMark.setTextColor(ACCENT);
                chatMark.setTextSize(15);
                chatMark.setPadding(dp(4), 0, dp(8), 0);
                chatMark.setOnClickListener(v -> openHistory(it));
                row.addView(chatMark);

                TextView star = new TextView(this);
                boolean fav = it.optBoolean("fav", false);
                star.setText(fav ? "★" : "☆");
                star.setTextColor(fav ? ACCENT : 0x88FFFFFF);
                star.setTextSize(18);
                star.setOnClickListener(v -> {
                    historyStore.toggleFavorite(itemId);
                    renderHistory();
                });
                row.addView(star);

                card.addView(row);

                TextView tvTime = new TextView(this);
                tvTime.setText(it.optString("time"));
                tvTime.setTextColor(0x88FFFFFF);
                tvTime.setTextSize(11);
                tvTime.setPadding(0, dp(2), 0, 0);
                card.addView(tvTime);

                if (!q.isEmpty()) {
                    TextView tvQ = new TextView(this);
                    tvQ.setText(t("问：", "Q: ") + q);
                    tvQ.setTextColor(0xBBFFFFFF);
                    tvQ.setTextSize(12);
                    tvQ.setPadding(0, dp(4), 0, 0);
                    card.addView(tvQ);
                }

                historyList.addView(card);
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
        String title = formatTitle(planet, sign, houseNum);
        if (planet.isEmpty() || sign.isEmpty() || houseNum.isEmpty()) {
            tvResultTitle.setText(title);
            tvResultBody.setText(t("该记录缺少骰子明细，无法还原解读。", "This record is missing dice details and cannot be restored."));
            resultCard.setVisibility(View.VISIBLE);
            scrollToResult();
            return;
        }
        rollSeq++;
        try {
            dicePlanet.setText(planet);
            diceSign.setText(sign);
            diceHouse.setText(houseNum);
            dicePlanetGlyph.setText(PLANET_GLYPHS[Math.max(0, indexOf(RulesEngine.PLANETS, planet))]);
            diceSignGlyph.setText(SIGN_GLYPHS[Math.max(0, indexOf(RulesEngine.SIGNS, sign))]);
            diceHouseGlyph.setText(HOUSE_GLYPHS[Math.max(0, Integer.parseInt(houseNum) - 1)]);
        } catch (Exception ignored) {
        }
        String head;
        String combo;
        try {
            head = rulesEngine.buildHead(planet, sign, houseNum, question);
            combo = rulesEngine.ruleCombo(planet, sign, houseNum);
        } catch (Exception e) {
            tvResultTitle.setText(title);
            tvResultBody.setText(t("规则文件解析失败：", "Failed to parse rules: ") + e.getMessage()
                    + "\n" + t("请重新安装 App 或检查 assets/rules.json。", "Please reinstall the app or check assets/rules.json."));
            resultCard.setVisibility(View.VISIBLE);
            scrollToResult();
            return;
        }
        tvResultTitle.setText(title);
        String historyId = it.optString("id");
        cacheCurrentResult(historyId, head, combo, planet, sign, houseNum, question);
        tvResultBody.setText(head + combo);
        resultCard.setVisibility(View.VISIBLE);
        String ai = it.optString("ai");
        if (!ai.isEmpty()) {
            tvAiResult.setVisibility(View.VISIBLE);
            tvAiResult.setText("✦AI " + ai);
        } else {
            tvAiResult.setVisibility(View.GONE);
        }
        boolean aiMissing = ai.isEmpty();
        btnAiRetry.setVisibility(aiMissing && aiEnabled() ? View.VISIBLE : View.GONE);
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
        toast(removed > 0 ? t("已清空非收藏历史", "Non-favorite history cleared") : t("没有可清空的非收藏历史", "No non-favorite history to clear"));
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
                ? t("当前使用：自定义规则", "Using custom rules") : t("当前使用：内置规则", "Using built-in rules"));
    }

    private void saveCustomRules() {
        webCustomRules.evaluateJavascript("JSON.parse(getRules())", value -> {
            if (value == null || value.isEmpty() || "null".equals(value)) {
                toast(t("规则内容为空", "Rules are empty"));
                return;
            }
            String error = rulesEngine.setCustomRules(value);
            if (error == null) {
                refreshAstrologerStatus();
                clearCurrentResult();
                renderHistory();
                toast(t("自定义规则已保存并生效", "Custom rules saved"));
            } else {
                toast(t("规则保存失败：", "Failed to save rules: ") + error);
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
            toast(t("未找到文件选择器", "No file picker found"));
        }
    }

    private void exportCustomRules() {
        if (!rulesEngine.hasCustomRules()) {
            toast(t("没有自定义规则可导出", "No custom rules to export"));
            return;
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, "astro_dice_custom_rules.json");
        try {
            startActivityForResult(intent, REQUEST_EXPORT_RULES);
        } catch (Exception e) {
            toast(t("无法打开导出界面", "Cannot open export dialog"));
        }
    }

    private void resetCustomRules() {
        new AlertDialog.Builder(this)
                .setTitle(t("恢复内置规则", "Restore Built-in Rules"))
                .setMessage(t("确定要清除自定义规则并恢复内置规则吗？", "Clear custom rules and restore built-in rules?"))
                .setPositiveButton(t("确定", "OK"), (d, which) -> {
                    rulesEngine.clearCustomRules();
                    refreshAstrologerStatus();
                    loadRulesIntoEditor();
                    clearCurrentResult();
                    toast(t("已恢复内置规则", "Built-in rules restored"));
                })
                .setNegativeButton(t("取消", "Cancel"), null)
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
                toast(t("没有收藏可导出", "No favorites to export"));
                return;
            }
            showExportSelectionDialog(favs);
        } catch (Exception e) {
            toast(t("导出失败：", "Export failed: ") + e.getMessage());
        }
    }

    private void showExportSelectionDialog(JSONArray favs) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        container.setPadding(pad, pad, pad, pad);

        TextView label = new TextView(this);
        label.setText(t("文件名", "File name"));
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
                .setTitle(t("选择要导出的收藏", "Select favorites to export"))
                .setView(scroll)
                .setPositiveButton(t("导出", "Export"), (d, which) -> {
                    if (selected.isEmpty()) {
                        toast(t("未选择任何收藏", "No favorites selected"));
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
                .setNegativeButton(t("取消", "Cancel"), null)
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
                        toast(t("收藏已导出", "Favorites exported"));
                        openDocxForEdit(uri);
                    });
                } catch (Exception e) {
                    handler.post(() -> toast(t("导出失败：", "Export failed: ") + e.getMessage()));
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
                        toast(t("自定义规则已导入并生效", "Custom rules imported"));
                    } else {
                        toast(t("规则导入失败：", "Failed to import rules: ") + msg);
                    }
                });
            }).start();
        } else if (requestCode == REQUEST_EXPORT_RULES) {
            new Thread(() -> {
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    rulesEngine.exportCustomRules(out);
                    handler.post(() -> toast(t("自定义规则已导出", "Custom rules exported")));
                } catch (Exception e) {
                    handler.post(() -> toast(t("规则导出失败：", "Failed to export rules: ") + e.getMessage()));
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
            toast(t("未找到可编辑 Word 的应用", "No Word editor app found"));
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
        return -1;
    }

    private String t(String zh, String en) {
        return IS_EN ? en : zh;
    }

    private String formatTitle(String planet, String sign, String houseNum) {
        if (IS_EN) {
            return planet + " · " + sign + " · House " + houseNum;
        }
        return planet + " · " + sign + " · 第" + houseNum + "宫";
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
