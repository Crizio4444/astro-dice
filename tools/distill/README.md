# AstroDice 专用小模型蒸馏

本目录提供把通用 Qwen3-1.7B-Instruct 蒸馏成 AstroDice 专用解读模型的脚本。

## 文件说明

| 文件 | 作用 |
|------|------|
| `generate_synthetic_data.py` | 读取 `rules.json`，生成 (instruction, output) 训练样本 |
| `train_lora.py` | 使用 PEFT/LoRA 微调 Qwen3-1.7B-Instruct |
| `convert_to_gguf.py` | 合并 LoRA 并把模型转换为 `.gguf`，供 Android 端使用 |

## 环境要求

- Python 3.10+
- NVIDIA GPU（推荐显存 ≥ 8 GB）或 Google Colab
- 依赖：

```bash
pip install torch transformers peft datasets accelerate bitsandbytes
```

## 快速开始

### 1. 生成训练数据

```bash
cd tools/distill
python generate_synthetic_data.py \
    --rules ../../app/src/main/assets/rules.json \
    --out astrodice_train.jsonl \
    --max-samples 5000
```

默认使用 rules.json 的本地断语作为输出。如果你想要更高质量的教师模型输出，
可以修改脚本调用本地/远程大模型替换 `output` 字段。

### 2. LoRA 微调

```bash
python train_lora.py \
    --data astrodice_train.jsonl \
    --base-model Qwen/Qwen3-1.7B-Instruct \
    --output-dir ./astrodice-qwen3-1.7b-lora \
    --epochs 3 \
    --batch-size 4 \
    --lr 2e-4
```

训练完成后，LoRA 权重保存在 `./astrodice-qwen3-1.7b-lora/final_lora/`。

### 3. 合并并导出 GGUF

先把 LoRA 与基座模型合并为 HF 格式（可用 `peft` 的 `AutoPeftModelForCausalLM.merge_and_unload()`），
然后运行：

```bash
python convert_to_gguf.py \
    --model /path/to/merged_model \
    --llama-cpp ../../libllama/src/main/cpp/llama.cpp \
    --out-file astrodice-qwen3-1.7b-q4_k_m.gguf \
    --quant Q4_K_M
```

### 4. 放入 App

把生成的 `.gguf` 放到：

```
app/src/main/assets/models/
app-en/src/main/assets/models/
```

并更新 `app/build.gradle` 与 `app-en/build.gradle` 中的 `DEFAULT_MODEL`。

## 注意事项

- 当前开发机没有 GPU，也没有安装 `torch`，因此**不能在本机执行训练**。
- 蒸馏脚本需要在有 GPU 的机器或 Colab 上跑。
- 模型权重文件（`.gguf`）已加入 `.gitignore`，不会进入 Git。
