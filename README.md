# 占星骰子 / AstroDice

一个完全离线的占星骰子安卓 App：掷出三颗骰子（行星 · 星座 · 宫位），按本地规则生成解读，并可选择在本地运行小模型生成 AI 综合段。

- 中文版包名：`com.astrodice.app`
- 英文版包名：`com.astrodice.app.en`

## 当前版本特点

- **完全离线**：内置 llama.cpp，AI 综合段在手机本地生成，不需要 API Key、网络权限或远程服务。
- **中英双版本**：`app` 为中文版，`app-en` 为英文版（`rules_en.json` 仍需自行翻译）。
- **AI 解读默认开启**：掷骰后自动加载本地模型生成 AI 综合段，无需开关设置。
- **AI 对话可收起**：AI 对话窗口标题栏可点击展开/收起，状态自动保存。
- **本地规则编辑器**：「占星师专属功能」提供 JSON 编辑器，可保存/恢复/导入/导出自定义规则。
- **大模型分片打包**：英文版模型超过 Android 单资源 2 GB 上限，自动按分片读取并在运行时合并。
- **APK 命名区分语言**：构建产物自动命名为 `AstroDice-zh-debug-v1.1.apk` / `AstroDice-en-debug-v1.1.apk`。
- **仅支持 arm64-v8a**：本地 AI 推理目前只编译了 arm64 架构。

> 解读内容全部来自 `app/src/main/assets/rules.json`，想换成你自己的解读方法，改这一个文件就行，不用动代码。英文版对应 `app-en/src/main/assets/rules_en.json`（当前是中文拷贝，需要自行翻译）。

## 一、怎么打包成 APK

### 方式一：Android Studio（推荐）

1. 安装 [Android Studio](https://developer.android.com/studio)（近年版本即可）
2. 打开本项目文件夹，等待 Sync（首次会自动下载 Gradle 和依赖，需要联网）
3. 菜单 **Build → Build App Bundle(s) / APK(s) → Build APK(s)**
4. 完成后点 **locate**，得到 APK，传到手机安装即可（手机需允许“安装未知来源应用”）

### 方式二：命令行

```bash
# 中文版
./gradlew :app:assembleDebug
# APK 在 app/build/outputs/apk/debug/AstroDice-zh-debug-v1.1.apk

# 英文版
./gradlew :app-en:assembleDebug
# APK 在 app-en/build/outputs/apk/debug/AstroDice-en-debug-v1.1.apk
```

> 构建需要 JDK 17、Android SDK（compileSdk 35、buildTools 34.0.0）和 8 GB 以上 Gradle 堆内存。首次构建会下载依赖并编译 llama.cpp JNI，请保持联网。

## 二、运行要求

| 项目 | 说明 |
|---|---|
| Android 版本 | 7.0 及以上（minSdk 24） |
| CPU 架构 | 仅 `arm64-v8a` |
| 内存建议 | 中文版 3 GB+，英文版 5 GB+ |
| 存储空间 | 中文版约 1.2 GB，英文版约 2.5 GB（安装后模型会再复制一份到内部存储） |

## 三、模型文件（不入 Git，需自行放置）

App 默认在本地运行 llama.cpp，模型以 `.gguf` 格式放在 assets 里。模型文件较大，已用 `.gitignore` 排除，不会进入仓库。

### 中文版

- 模型：`Qwen3-1.7B-Q4_K_M.gguf`
- 目标路径：`app/src/main/assets/models/qwen3-1.7b-instruct-q4_k_m.gguf`
- 大小：约 1.1 GB
- 下载来源（ModelScope）：[unsloth/Qwen3-1.7B-GGUF](https://www.modelscope.cn/models/unsloth/Qwen3-1.7B-GGUF)

### 英文版

- 模型：`Phi-4-mini-instruct-Q4_K_M.gguf`
- 目标路径：`app-en/src/main/assets/models/phi-4-mini-3.8b-instruct-q4_k_m.gguf`
- 大小：约 2.4 GB
- 下载来源（ModelScope）：[bartowski/microsoft_Phi-4-mini-instruct-GGUF](https://www.modelscope.cn/models/bartowski/microsoft_Phi-4-mini-instruct-GGUF)

> 由于 Android 单个资源文件不能超过 2 GB，英文版模型需要切成 ≤1 GB 的分片再打包：
> ```bash
> cd app-en/src/main/assets/models
> split -b 1073741824 -d -a 1 phi-4-mini-3.8b-instruct-q4_k_m.gguf phi-4-mini-3.8b-instruct-q4_k_m.gguf.part
> rm phi-4-mini-3.8b-instruct-q4_k_m.gguf
> ```
> 运行时会自动把 `*.part0`、`*.part1`、`*.part2` 合并到手机内部存储。

## 四、AI 解读与 AI 对话

- AI 解读默认开启，掷骰后会自动加载本地模型并生成 AI 综合段。
- 首次运行需要等待模型从 assets 复制/合并到手机内部存储（约 1~3 分钟，视模型大小而定）。
- AI 对话窗口标题栏可点击收起/展开，方便在竖屏长页面中腾出空间。
- 完全离线，不再需要 API Key、API 地址或网络权限。

## 五、自定义规则

### 方式一：在 App 内直接编辑（推荐）

1. 展开界面最下方的「占星师专属功能」卡片。
2. 在 JSON 编辑器里修改当前生效的规则（如果已有自定义规则，会加载自定义版本；否则加载内置版本）。
3. 点击 **保存**：App 会先校验结构，通过后才写入本机 `custom_rules.json` 并立即生效。
4. 点击 **恢复内置** 可删除自定义规则，重新使用打包时内置的 `rules.json` / `rules_en.json`。
5. **导入 / 导出** 可以把自定义规则备份成文件，或从文件还原。

> App 启动时会自动校验规则：缺条目、庙旺表星座名写错、`overrides` 键格式错误等都会提示具体原因，并回退到内置简版规则。

### 方式二：改源码中的规则文件

如果你准备重新打包 App，也可以直接改 assets 里的规则文件：

| 版本 | 规则文件路径 |
|---|---|
| 中文版 | `app/src/main/assets/rules.json` |
| 英文版 | `app-en/src/main/assets/rules_en.json` |
| PicoClaw 插件 | `astro-dice/assets/rules.json` |

> 英文版 `rules_en.json` 当前是中文拷贝，需要自行翻译成英文后再打包。

### 规则文件字段说明

| 字段 | 作用 |
|---|---|
| `planets` | 12 个行星各自的关键词 `kw`、核心含义 `core`、水的意象 `water`（这条河的水性）与关键词组 `keywords` |
| `signs` | 12 星座的关键词 `kw`、元素 `element`、模式 `mode`、流水阶段 `phase`（第几境·所属阶段期）、流法意象 `style` |
| `houses` | 12 宫位（键是数字字符串 `"1"`~`"12"`）的关键词 `kw`、名称 `name`、流水阶段 `phase`、归处意象 `domain` |
| `dignity` | 庙旺表：每颗行星的入庙 `domicile`、擢升 `exaltation`、失势 `detriment`、落陷 `fall` 星座 |
| `dignityNotes` | 入庙/擢升/失势/落陷/平五种状态的断语 |
| `aspectNotes` | 星座与宫位按天然对应（白羊↔1宫……）成合0°/邻30°/六合60°/刑90°/拱120°/梅花150°/冲180° 的断语 |
| `template` | 解读模板，占位符在掷骰后自动替换（见下方列表） |
| `overrides` | 针对具体组合的完整解读，优先级最高 |

**template 可用占位符：**
`{question}`（用户的问题）、`{planet}` `{planet_core}` `{planet_water}` `{planet_keywords}` `{planet_kw}`、
`{sign}` `{sign_element}` `{sign_mode}` `{sign_style}` `{sign_phase}` `{sign_kw}`、
`{house}`（数字）`{house_name}` `{house_domain}` `{house_phase}` `{house_kw}`、
`{dignity}`（庙旺行）`{aspect}`（相位行）、`{combo}`（综合句）

**组合规则（默认综合句）：** `「行星」在星座，落于第N宫——` 起句，拼接三相关键词与庙旺/相位断语；
命中 `overrides` 时以 override 文本替代。

**解读体系（当前内置）：一条河**（已定稿，具体内容保密） ——
行星 = 水性、星座 = 流法、宫位 = 归处，三相合成一条河的完整叙事；境数即事情所处的阶段。
具体意象与断语不在文档中公开，全部保存在 `rules.json` / `rules_en.json`（App 运行时读取）。

**overrides 的键格式：** `行星|星座|宫位数字`，例如 `"月亮|巨蟹座|4宫"`。
掷出这个组合时，用 override 文本替代默认综合句。三颗骰子共 12×12×12 = **1728 种组合**，
想写多少写多少，没写的组合会自动走组合规则模板。文件里已放了 10 条示例。

改完源码中的规则文件后，可以用命令行校验结构：

```bash
node astro-dice/scripts/roll.js --check
```

这条命令会检查 `astro-dice/assets/rules.json` 的字段完整性、庙旺表合法性、`overrides` 键格式等。

## 六、PicoClaw 插件

`astro-dice/` 是配套的 [PicoClaw](https://github.com/sipeed/picoclaw) 技能插件（目录名即技能名），同一套「流水十二境」规则：
在 PicoClaw 里对 AI 助手说「掷占星骰子」（或让它运行 `node scripts/roll.js [问题]`）即可掷骰解读。
规则文件与安卓 App 中文版共用一份（`assets/rules.json`），改法相同。

安装（把技能放进 PicoClaw 的 workspace）：

```bash
cp -r astro-dice/. /root/.picoclaw/workspace/skills/astro-dice/
```

## 项目结构

```
app/src/main/
├── assets/rules.json                   ← 中文版解读规则（改这里）
├── assets/models/qwen3-1.7b-instruct-q4_k_m.gguf
├── java/com/astrodice/app/             ← Java 源码（与 app-en 共享）
└── res/                                ← 界面布局、颜色、图标
app-en/src/main/
├── assets/rules_en.json                ← 英文版规则（当前为中文拷贝，需翻译）
├── assets/models/phi-4-mini-3.8b-instruct-q4_k_m.gguf.part*
└── res/values-en/strings.xml           ← 英文界面字符串
libllama/                               ← llama.cpp JNI 桥接模块
astro-dice/                             ← PicoClaw 技能插件（目录名 = 技能名）
├── SKILL.md
├── scripts/roll_dice.sh
├── scripts/roll.js
└── assets/rules.json
```

---

版权所有 © 2026 Criz，基于 [AGPL-3.0 协议](LICENSE) 开源。
