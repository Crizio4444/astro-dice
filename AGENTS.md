# AGENTS.md — 占星骰子 AstroDice

本指南记录中英文安卓应用共用的开发与维护约定。

## 项目概况

- **安卓 App**（`app/`，Java、单 Activity `MainActivity.java`）：掷行星·星座·宫位三颗骰子，按「一条河」流水十二境体系生成解读；掷骰后本地规则解读先显示，再由内置本地模型（llama.cpp + Qwen/Qwen2.5-0.5B-Instruct-GGUF Q4_K_M）生成 AI 综合段自动追加（失败则保留本地结果）。另有独立英文版模块 `app-en/`，共用同一份 Java 代码与模型文件，仅界面语言与 system prompt 不同。

## 关键命令

```bash
./gradlew assembleDebug    # 打 debug APK → app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease  # 打签名 release 包（需要 astrodice.keystore + local.properties 口令）
```

- 构建需要 JDK 17 与 Android SDK（compileSdk 35、buildTools 34.0.0、AGP 8.5.2、Gradle 8.7 wrapper），首次构建需联网下载依赖。
- **本仓库没有测试、没有 lint 配置**。App 启动时会校验规则（缺条目 / dignity 含未知星座 / overrides 键格式错），不合法会 toast 具体原因并回退内置简版规则，而不是崩溃。

## 安卓规则文件

中文版读取 `app/src/main/assets/rules.json`，英文版读取 `app-en/src/main/assets/rules_en.json`。两版共用 Java 解读引擎。

- `rules.json` 顶层键：`version`（当前 5）、`planets`（12）、`signs`（12）、`houses`（键是字符串 `"1"`~`"12"`）、`dignity`、`dignityNotes`、`aspectNotes`、`template`（带 `{planet}` 等占位符）、`overrides`。
- overrides 键格式：`行星|星座|N宫`，如 `"月亮|巨蟹座|4宫"`。
- 行星集合固定为 12 个：太阳 月亮 水星 金星 火星 木星 土星 天王星 海王星 冥王星 莉莉丝 普里阿普斯（含莉莉丝/普里阿普斯，不是南北交点；两者在 dignity 表中为空对象）。
- 相位按天然对应（白羊↔1宫……双鱼↔12宫）取 `(宫位 - 星座序) mod 12`，0°合/30°邻/60°六合/90°刑/120°拱/150°梅花/180°冲。

## 配置与构建

- `local.properties`（gitignored）只注入 release 签名口令（`keystore.store.password` / `keystore.key.alias` / `keystore.key.password`），keystore 文件 `astrodice.keystore` 在仓库根、已 gitignore，缺它时只能打 debug 包。
- AI 已完全离线：内置模型文件由 `BuildConfig.DEFAULT_MODEL` 指定，首次运行时会从 `assets/models/` 释放到 `files/models/` 并加载。App 内不再提供远程 API 配置入口。
- 本地模型失败时 App 只输出本地规则综合，其余功能不受影响——不要破坏这条回退路径。

## 代码风格与架构

- App 是纯 Java 17、**无 AndroidX**（`android.useAndroidX=false`）、无第三方依赖，只用 `android.app.Activity` + 原生 widget 和 `org.json`。网络用 `HttpURLConnection` 手写，线程用 `Handler`/`Runnable`，不要引入 OkHttp/Room 之类。
- UI 全部在 `res/layout/activity_main.xml`（一个 378 行的 ScrollView 大布局）+ `res/drawable/` 几个 shape XML；主题见 `res/values/themes.xml`，整体黑白主题。字符串基本硬编码在 Java/布局里，`strings.xml` 没什么内容。
- 解读引擎：启动时 `loadRules()` 校验 rules.json 并预建查表缓存（planetMap/signMap/houseMap、12×12 庙旺矩阵、12×12 相位矩阵），之后掷骰全流程查表取数，不要在热路径上重新解析 JSON。
- 掷骰随机性分两层：滚动动画的换面用普通 `Random`（纯视觉），**最终结果在动画停定那一刻用 `SecureRandom` 一次性抽 1~1728 再拆成三颗骰**——不要在点击瞬间预抽。动画减速节奏：间隔 70ms 起逐帧 +9ms 至 160ms 封顶。
- AI 请求参数：system prompt 按中英文分别构建，不再要求输出“宜/忌”；`max_tokens` 默认 256（`ai_output_length` 默认 `quality`），最终展示上限按 token 预算动态计算（中文约 token×2，英文约 token×1.2，最高 1200 字）；调用 `LocalAiClient` 经 llama.cpp JNI 在本地生成。Qwen3 若输出 `<|think|>` 思考块会在 Java 层剥离，而不是列为停止序列。
- 本地模型运行参数（质量优先，适配 8 核 / 7GB 可用内存）：JNI 层上下文 `n_ctx` 默认 2048 并按 prompt 长度动态取大；推理线程 `min(核心数, 6)`；采样器使用基于时间的随机种子。
- 本地模型文件：`app/src/main/assets/models/` 与 `app-en/src/main/assets/models/` 中的 `.gguf` 由 `BuildConfig.DEFAULT_MODEL` 指定，已加入 `.gitignore` 不进入版本库。
- 历史记录存 SharedPreferences（上限 100 条），AI 综合返回后写回对应条目并标 ✦AI；点历史条目可还原骰面。

## 文档与术语

- 说明文档遵循「内容保密」原则：只写字段结构和用法，**不展开 rules.json 里的具体意象与断语文案**；也别在提交信息或注释里泄露。
- 术语已统一为「流水十二境 / 第N境」（早前叫「十二程」，见 commit 8fcfd02），新内容不要混用旧词。
- 文案语言：界面、文档、提交信息均为简体中文。
- 提交信息风格（参考 `git log`）：单行完整中文句，概括「做了什么 + 为什么/效果」，常含具体细节（字号、色值、参数）。

## 修改清单

- 改解读文案 → 更新对应语言的规则文件，重新打包并启动该版本确认规则通过校验。
- 改掷骰或解读逻辑 → 检查共用 Java 实现对中英文版本的影响。
- 改界面 → `activity_main.xml` + `MainActivity.java` 的 findViewById 段一起改。
