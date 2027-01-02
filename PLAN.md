# AstroDice 内置专用本地模型实施计划

## 上下文

用户要求 AstroDice Android App：
1. **完全离线**：不再依赖远程 API，所有 AI 解读与对话由本地模型完成。
2. **蒸馏一个专用小模型**：以学生模型 Qwen3-1.7B-Instruct 为基座，针对占星骰子解读任务做领域蒸馏。
3. **移除 AI 配置页**：打开 App 即自动加载内置模型，无需用户手动配置。
4. **同时维护中文版 `app/` 与英文版 `app-en/`**。

## 关于 Qwen4 的说明

用户曾考虑改用“最新的 qwen4”。经检索，目前公开可获取的 **Qwen4 系列只有 35B-A3B MoE**（如 `unsloth/Qwen4-35B-A3B-GGUF`），**没有 1.7B 级别的小模型**，无法在手机上本地运行。因此本计划仍采用 **Qwen3-1.7B-Instruct Q4_K_M** 作为内置模型，这也是当前社区验证过的、能在中端手机上跑的中文小模型。

## 方案概述

- **内置模型**：`qwen3-1.7b-instruct-q4_k_m.gguf`（约 1.1 GB，Apache 2.0）。
- **中文版与英文版共用同一模型文件**：因为 Qwen3-1.7B-Instruct 同时支持中英文指令，只需 system prompt 与规则文件区分语言即可。
- **移除 AI 配置页**：删除顶部“占星 / AI 配置”切换栏及所有配置 UI；启动时自动 `prepareLocalModel()`。
- **自动加载**：`LocalAiClient.ensureModel()` 在首次需要时把 `assets/models/*.gguf` 释放到 `files/models/` 并加载。
- **蒸馏脚本**：在 `tools/distill/` 提供完整脚本，但由于本机无 GPU 且未安装 torch，真正的 LoRA 训练需在 GPU 机器或 Colab 上执行。

## 关键变更

### 1. MainActivity.java（已完成草案）

- 删除 AI 配置页相关字段、控件与 `setupAiConfigPanel()`。
- 删除远程 API 相关代码：`isRemoteMode()`、`getApiUrl()`、`getApiKey()`、`getApiModel()`、`buildRemoteMessages()` 等。
- 简化 `updateAiModelLabel()`，仅显示当前本地模型 ID。
- 新增 `prepareLocalModel()`，在 `onCreate()` 中自动调用。
- `getAiMaxTokens()` 默认值改为 128。
- 在 `buildChatPrompt()` / `detectTemplate()` 中新增 **Qwen3** 分支（使用 `<|im_start|>system/.../user/.../assistant` 模板）。

### 2. 布局与资源

- `app/src/main/res/layout/activity_main.xml`：已移除 AI 配置页 ScrollView 与顶部 Tab 栏。
- 清理 `strings.xml`：删除 `tab_main`、`tab_ai_config`、`ai_config_title` 等已废弃条目。
- 英文版 `app-en/src/main/res/values-en/strings.xml` 同步清理。

### 3. 模型文件与构建配置

- 下载 `qwen3-1.7b-instruct-q4_k_m.gguf` 到：
  - `app/src/main/assets/models/`
  - `app-en/src/main/assets/models/`（复用同一文件，可硬链接节省磁盘）
- 删除旧模型 `lfm2.5-230m-q4_0.gguf`。
- 更新 `app/build.gradle` 与 `app-en/build.gradle`：
  - `DEFAULT_MODEL` 改为 `"qwen3-1.7b-instruct-q4_k_m.gguf"`
  - `versionName` 保持 `0.2`

### 4. 蒸馏脚本 `tools/distill/`

- `generate_synthetic_data.py`：基于 `rules.json` 批量生成（骰面，问题，参考解读）训练样本。
- `train_lora.py`：使用 transformers + peft 在 Qwen3-1.7B-Instruct 上做 LoRA 微调。
- `convert_to_gguf.py`：将微调后的模型转换为 GGUF（调用 llama.cpp 的 `convert_hf_to_gguf.py`）。
- `README.md`：环境准备、训练命令、Colab 一键运行说明。

> 说明：当前环境没有 GPU、`nvidia-smi` 不存在、`torch` 未安装，因此无法在本机执行训练。脚本写好后可交给用户在 GPU 环境运行。

## 构建与验证

### 构建命令

```bash
export JAVA_HOME=/c/Users/Criz/jdk17/jdk-17
export PATH=$JAVA_HOME/bin:$PATH
./gradlew --no-daemon :app:assembleDebug
./gradlew --no-daemon :app-en:assembleDebug
```

### 验证项

1. 中文版与英文版 APK 均能在无网络环境下安装并启动。
2. 启动后自动加载内置模型，状态文本显示“本地模型已就绪”。
3. 掷骰子后自动生成 AI 解读；若模型失败保留本地规则综合。
4. AI 对话窗口可正常进行多轮问答。
5. 历史记录、收藏、导出功能正常。
6. 两个 APK 可同时安装（`com.astrodice.app` 与 `com.astrodice.app.en`）。

## 风险与假设

1. **APK 体积**：单个 APK 约 1.1 GB，安装包较大，需要用户设备有足够存储。
2. **首次启动耗时**：需从 assets 释放模型到文件系统，首次启动可能耗时数秒到数十秒。
3. **推理速度**：纯 CPU 推理，1.7B 模型在 G100 级别 CPU 上生成速度较慢，但可接受。
4. **模型来源**：从 `PatnaikAshish/Qwen3-1.7B-Instruct-Q4_K_M-GGUF`（hf-mirror 镜像）下载，Apache 2.0 许可。
5. **蒸馏训练不在本机执行**：仅交付脚本，真正训练需 GPU/Colab。

## 实施顺序

1. 审批本计划。
2. 等待模型下载完成，确认文件完整性。
3. 完成 MainActivity 清理与 Qwen3 模板适配（已做草案，待下载后构建验证）。
4. 创建 `tools/distill/` 脚本。
5. 构建中文版与英文版 APK。
6. 复制 APK 到桌面。
7. 提交并推送。
