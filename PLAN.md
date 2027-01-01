# AstroDice 本地 AI + 英文版实施计划

## 上下文

用户要求 AstroDice Android App 实现：
1. **完全离线 AI 解读/对话**：不再依赖 Moonshot/自定义远程 API，在设备本地运行小模型。
2. **中文版升级**：现有 `app/` 模块引入本地中文模型。
3. **新增英文版 APK**：新建 `app-en/` 模块，全英文 UI + 英文 AI + 英文规则库，独立打包。

## 方案概述

- 引入 **llama.cpp** 作为本地推理引擎，通过 JNI 暴露给 Java 层。
- 中文版打包 **Qwen3-1.7B-Instruct Q4_K_M**（约 1.1 GB，Apache 2.0）。
- 英文版打包 **Phi-4 Mini 3.8B Instruct Q4_K_M**（约 2.5 GB，MIT）。
- 两个 App 共用同一个 llama.cpp JNI 模块，但各自打包不同模型文件。
- 彻底离线，移除远程 API 设置与网络请求代码；本地模型失败时仅回退到本地规则综合，不再调用任何远程服务。
- 仅支持 `arm64-v8a` ABI，降低构建复杂度和 APK 体积。

## 关键变更

### 1. 新增 llama.cpp JNI 模块

路径：`libllama/`

内容：
- `src/main/cpp/llama.cpp`：llama.cpp 源码子模块或拷贝。
- `src/main/cpp/jni-bridge.cpp`：JNI 封装，暴露以下接口：
  - `nativeLoadModel(String modelPath)`
  - `nativeSetPrompt(String systemPrompt, String userPrompt)`
  - `nativeGenerate(int maxTokens, float temperature)` → 返回生成文本
  - `nativeStop()`
  - `nativeUnload()`
- `build.gradle`：NDK + CMake 配置，abiFilters `arm64-v8a`。

### 2. 新增 LocalAiClient

路径：`app/src/main/java/com/astrodice/app/LocalAiClient.java`

职责：
- 首次运行时把 `assets/*.gguf` 复制到 `getFilesDir()`（APK 内模型文件过大时 `assets` 读取效率低，需先释放到文件系统）。
- 管理模型加载/卸载生命周期。
- 实现与现有 `AiClient.Callback` 兼容的同步/异步生成接口，让 `MainActivity` 改动最小化。

### 3. MainActivity 改造

- 在 AI 设置中新增「使用本地模型」开关（默认开启）。
- `requestAi()` 直接调用 `LocalAiClient`。
- 本地模型失败时，显示「AI 解读不可用」提示，并保留本地规则综合作为唯一兜底。
- 加载模型时显示进度提示（模型释放 + 加载可能耗时数秒到数十秒）。

### 4. 模型文件管理

- 中文版：`app/src/main/assets/models/qwen3-1.7b-instruct-q4_k_m.gguf`
- 英文版：`app-en/src/main/assets/models/phi-4-mini-3.8b-instruct-q4_k_m.gguf`
- `.gitattributes` 配置 LFS 或 `.gitignore` 忽略模型文件（模型权重不入 Git）。

### 5. 新增英文版 app-en 模块

- `app-en/build.gradle`：application 插件，applicationId `com.astrodice.app.en`，依赖 `libllama`。
- `app-en/src/main/`：
  - 全英文 `activity_main.xml` 字符串。
  - 英文版 `strings.xml`。
  - 复制并英文化的 `MainActivity.java`（或提取字符串资源后共用同一份 Java，推荐后者减少维护成本）。
  - 英文版 system prompt：`You are an astrological dice interpreter...`
  - 英文版 `rules_en.json`：对应 `rules.json` 的英文翻译，结构一致。

### 6. rules.json 同步

- 中文版：`app/src/main/assets/rules.json`（保持中文）。
- 英文版：`app-en/src/main/assets/rules_en.json`（英文翻译）。
- 校验脚本 `astro-dice/scripts/roll.js --check` 扩展为同时检查两份规则文件结构。

### 7. 顶层 settings.gradle / build.gradle 调整

- `settings.gradle` 增加 `include ':libllama', ':app-en'`。
- 根 `build.gradle` 配置 NDK 版本（建议 NDK 28 或 29）。

## 构建与验证

### 构建命令

```bash
# 中文版 debug
./gradlew :app:assembleDebug

# 英文版 debug
./gradlew :app-en:assembleDebug

# 校验规则
node astro-dice/scripts/roll.js --check
```

### 验证项

1. 中文版 APK 安装后，关闭网络，掷骰子，确认能生成中文 AI 解读。
2. 英文版 APK 安装后，关闭网络，掷骰子，确认能生成英文 AI 解读。
3. 关闭网络后，中文版/英文版均能独立完成 AI 解读；本地模型失败时只显示本地规则综合。
4. 两个 APK 同时安装不冲突（不同 applicationId）。
5. 历史记录、AI 对话、导出功能在英/中文版均正常。

## 假设

1. 用户接受 APK 体积：中文版 ~1.2 GB，英文版 ~2.6 GB。
2. 构建环境将升级为需要 Android NDK + CMake。
3. 模型权重文件（.gguf）不进入 Git，由用户单独准备/下载后放入对应目录。
4. 仅支持 Android 7.0+ 的 64 位设备（minSdk 24，abi arm64-v8a）。
5. 插件 `astro-dice/` 暂不做英文版，本次只改造 App。
6. 英文版规则库 `rules_en.json` 由用户提供翻译，或先由我搭建框架并填充示例条目。

## 回退策略

- 本地模型失败时，App 自动回退到本地规则综合，保证核心功能可用。
- 如果 llama.cpp JNI 构建在 minSdk 24 下遇到不可解决问题，可提升 minSdk 到 26（但会损失部分旧设备）。

## 实施顺序

1. 搭建 `libllama` JNI 模块，验证能加载任意小模型并生成文本。
2. 改造中文版 `app/`，接入 `LocalAiClient`，默认启用本地模型。
3. 创建 `app-en/` 模块，复制/英文化资源和代码，接入 Phi-4 Mini。
4. 同步两份 `rules.json` 结构，扩展校验脚本。
5. 构建、测试、修复，最终分别 assembleDebug/assembleRelease。
