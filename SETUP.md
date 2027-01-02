# AstroDice 本地 AI 构建说明

## 环境要求

- JDK 17
- Android SDK（compileSdk 35、buildTools 34.0.0）
- Android NDK + CMake（Gradle 会自动从 SDK 下载，或手动在 SDK Manager 中安装）

## 源码依赖

llama.cpp 源码已放在 `libllama/src/main/cpp/llama.cpp/`（通过 Gitee 镜像获取）。
如需更新，可手动替换为官方仓库：

```bash
rm -rf libllama/src/main/cpp/llama.cpp
git clone --depth 1 https://github.com/ggml-org/llama.cpp.git libllama/src/main/cpp/llama.cpp
```

## 模型文件准备

模型文件（.gguf）**不入 Git**，需要手动放到对应目录：

| 版本 | 路径 | 默认文件名 |
|------|------|-----------|
| 中文版 | `app/src/main/assets/models/` | `qwen3-1.7b-instruct-q4_k_m.gguf` |
| 英文版 | `app-en/src/main/assets/models/` | `qwen3-1.7b-instruct-q4_k_m.gguf` |

### 内置模型

- 模型：Qwen3-1.7B-Instruct Q4_K_M（约 1.1 GB）
  - 来源（hf-mirror）：`PatnaikAshish/Qwen3-1.7B-Instruct-Q4_K_M-GGUF`
  - 中文版与英文版共用同一模型文件，通过 system prompt 区分输出语言。

### 更换模型

如需使用其他量化版本或模型，修改对应模块的 `build.gradle`：

```gradle
buildConfigField "String", "DEFAULT_MODEL", "\"your-model-file.gguf\""
```

## 构建命令

```bash
# 中文版 debug
./gradlew :app:assembleDebug

# 英文版 debug
./gradlew :app-en:assembleDebug

# 中文版 release（需要 astrodice.keystore 和 local.properties 口令）
./gradlew :app:assembleRelease

# 英文版 release
./gradlew :app-en:assembleRelease
```

## 英文版 rules.json（重要）

英文版使用 `app-en/src/main/assets/rules_en.json`。

当前 `rules_en.json` 是中文 `rules.json` 的拷贝，**需要翻译成英文** 才能实现：
- 英文版本地规则综合（结果卡片正文）
- 英文版 AI 解读 prompt（否则 AI 会收到中文关键词，可能输出中文）

翻译范围包括：
- `planets` 数组中每个行星的 `core` / `water` / `keywords` / `kw`
- `signs` 数组中每个星座的 `element` / `mode` / `phase` / `style` / `kw`
- `houses` 字典中每个宫位的 `name` / `domain` / `phase` / `kw` / `ruler`
- `dignityNotes` / `aspectNotes` / `template` / `overrides`

建议保留 JSON 结构不变，只替换中文字段值为对应英文占星术语和文案。

## 本地模型运行参数（当前内置 Qwen3）

| 参数 | 当前取值 | 说明 |
|---|---|---|
| 上下文长度 | 默认 2048 tokens，按 `prompt 长度 + maxTokens + 64` 动态取大 | 避免 quality/max 档位爆窗 |
| 推理线程 | `min(核心数, 6)` | 在 8 核 G100 上利用 6 线程，质量优先 |
| 默认生成长度 | 256 tokens | 对应约 2-3 句、最多 300 字的解读 |
| 随机种子 | 基于时间 | 避免固定种子导致固定退化输出 |
| 后处理 | 剥离 `<|think|>` 思考块、去重、截断至 300 字 | 不再把 think 标记当停止序列 |
| 失败回退 | 保留本地规则综合 | 本地模型失败时不影响其余功能 |

## 注意事项

- 仅支持 `arm64-v8a` ABI。
- 首次启动时 App 会把模型从 assets 复制到内部存储，耗时取决于模型大小和设备性能。
- 本地模型失败时，App 会回退到本地规则综合（不再调用远程 API）。
