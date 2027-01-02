#!/usr/bin/env python3
"""基于 Qwen3-1.7B-Instruct 做 LoRA 微调，产出 AstroDice 专用模型。

运行环境要求：
    pip install torch transformers peft datasets accelerate bitsandbytes

说明：
    本机没有 GPU 且未安装 torch，因此这个脚本需要在有 NVIDIA GPU 的机器
    或 Google Colab 上执行。
"""

import argparse
import json
import os
import sys


def load_jsonl(path: str) -> list[dict]:
    data = []
    with open(path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            data.append(json.loads(line))
    return data


def format_qwen3_chat(sample: dict) -> str:
    """把样本格式化为 Qwen3 对话格式。"""
    system = (
        "你是占星骰子解读者。根据骰面写一段中文解读（50-80字），"
        "先概括再细节，最后给一句宜/忌建议。"
        "不要使用 markdown、代码块、列表、序号、特殊标记，也不要输出任何元说明或提纲。"
        "不要解释规则、不要道歉、不要重复句子、不要展示思考过程。"
    )
    user = sample.get("input", "")
    output = sample.get("output", "")
    return (
        f"<|im_start|>system\n{system}<|im_end|>\n"
        f"<|im_start|>user\n{user}<|im_end|>\n"
        f"<|im_start|>assistant\n{output}<|im_end|>"
    )


def main():
    parser = argparse.ArgumentParser(description="AstroDice LoRA 蒸馏")
    parser.add_argument("--data", default="astrodice_train.jsonl", help="训练数据 JSONL")
    parser.add_argument("--base-model", default="Qwen/Qwen3-1.7B-Instruct",
                        help="HuggingFace 基座模型名或本地路径")
    parser.add_argument("--output-dir", default="./astrodice-qwen3-1.7b-lora",
                        help="微调输出目录")
    parser.add_argument("--epochs", type=int, default=3)
    parser.add_argument("--batch-size", type=int, default=4)
    parser.add_argument("--lr", type=float, default=2e-4)
    parser.add_argument("--lora-r", type=int, default=16)
    parser.add_argument("--lora-alpha", type=int, default=32)
    parser.add_argument("--max-seq-len", type=int, default=512)
    args = parser.parse_args()

    if not os.path.exists(args.data):
        print(f"找不到训练数据：{args.data}", file=sys.stderr)
        sys.exit(1)

    try:
        import torch
        from datasets import Dataset
        from peft import LoraConfig, get_peft_model, TaskType
        from transformers import (
            AutoModelForCausalLM, AutoTokenizer, TrainingArguments, Trainer,
            DataCollatorForLanguageModeling
        )
    except ImportError as e:
        print(f"缺少依赖：{e}", file=sys.stderr)
        print("请先执行：pip install torch transformers peft datasets accelerate bitsandbytes",
              file=sys.stderr)
        sys.exit(1)

    device = "cuda" if torch.cuda.is_available() else "cpu"
    print(f"使用设备：{device}")

    raw = load_jsonl(args.data)
    dataset = Dataset.from_list([{"text": format_qwen3_chat(s)} for s in raw])

    tokenizer = AutoTokenizer.from_pretrained(args.base_model, trust_remote_code=True)
    model = AutoModelForCausalLM.from_pretrained(
        args.base_model,
        torch_dtype=torch.float16 if device == "cuda" else torch.float32,
        device_map="auto" if device == "cuda" else None,
        trust_remote_code=True,
    )

    lora_config = LoraConfig(
        task_type=TaskType.CAUSAL_LM,
        r=args.lora_r,
        lora_alpha=args.lora_alpha,
        lora_dropout=0.05,
        target_modules=["q_proj", "k_proj", "v_proj", "o_proj", "gate_proj", "up_proj", "down_proj"],
        bias="none",
    )
    model = get_peft_model(model, lora_config)
    model.print_trainable_parameters()

    def tokenize(example):
        return tokenizer(
            example["text"],
            truncation=True,
            max_length=args.max_seq_len,
            padding="max_length",
        )

    tokenized = dataset.map(tokenize, remove_columns=dataset.column_names)

    training_args = TrainingArguments(
        output_dir=args.output_dir,
        num_train_epochs=args.epochs,
        per_device_train_batch_size=args.batch_size,
        learning_rate=args.lr,
        logging_steps=10,
        save_strategy="epoch",
        fp16=device == "cuda",
        optim="adamw_torch",
        report_to=[],
    )

    trainer = Trainer(
        model=model,
        args=training_args,
        train_dataset=tokenized,
        data_collator=DataCollatorForLanguageModeling(tokenizer, mlm=False),
    )

    trainer.train()
    model.save_pretrained(os.path.join(args.output_dir, "final_lora"))
    tokenizer.save_pretrained(os.path.join(args.output_dir, "final_lora"))
    print(f"训练完成，LoRA 权重保存在 {args.output_dir}/final_lora")


if __name__ == "__main__":
    main()
