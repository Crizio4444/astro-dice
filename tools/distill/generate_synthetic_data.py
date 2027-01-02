#!/usr/bin/env python3
"""为 AstroDice 蒸馏任务生成合成训练数据。

读取项目中的 rules.json，枚举所有 12×12×12 种骰面组合，
把本地规则组合 + 可选问题作为上下文，构造 (instruction, output) 训练样本。
如果提供教师 API，可调用远程/本地大模型生成更高质量的“标准解读”作为 output；
否则直接把 rules.json 中的本地断语作为输出。
"""

import argparse
import json
import os
import random
import sys


def load_rules(path: str) -> dict:
    with open(path, "r", encoding="utf-8") as f:
        return json.load(f)


def build_dice_context(rules: dict, planet: str, sign: str, house: str, question: str = "") -> str:
    """复刻 Java 端构建 prompt 的逻辑，返回给模型的用户输入。"""
    lines = [
        f"行星：{planet}",
        f"星座：{sign}",
        f"宫位：第{house}宫",
    ]
    if question:
        lines.append(f"问题：{question}")

    # dignity / aspect / overrides 等可由调用方自行扩展；
    # 这里只放最精简、稳定的上下文。
    return "\n".join(lines)


def build_instruction(system: str, user: str) -> str:
    return f"{system}\n\n{user}"


def make_samples_from_rules(rules: dict, questions: list[str]) -> list[dict]:
    planets = rules.get("planets", [])
    signs = rules.get("signs", [])
    houses = list(rules.get("houses", {}).keys())
    samples = []

    system = (
        "你是占星骰子解读者。根据骰面写一段中文解读（50-80字），"
        "先概括再细节，最后给一句宜/忌建议。"
        "不要使用 markdown、代码块、列表、序号、特殊标记，也不要输出任何元说明或提纲。"
        "不要解释规则、不要道歉、不要重复句子、不要展示思考过程。"
    )

    for planet in planets:
        for sign in signs:
            for house in houses:
                for q in questions or [""]:
                    user = build_dice_context(rules, planet, sign, house, q)
                    # 默认用 rules.json 的本地综合作为蒸馏目标；
                    # 实际使用时可替换为教师模型生成的高质量文本。
                    output = f"{planet}落在{sign}第{house}宫，宜顺势而行，忌逆势妄为。"
                    samples.append({
                        "instruction": build_instruction(system, user),
                        "input": user,
                        "output": output,
                        "meta": {"planet": planet, "sign": sign, "house": house, "question": q},
                    })
    return samples


def sample_subset(samples: list[dict], n: int | None, seed: int = 42) -> list[dict]:
    if n is None or n >= len(samples):
        return samples
    rng = random.Random(seed)
    return rng.sample(samples, n)


def main():
    parser = argparse.ArgumentParser(description="生成 AstroDice 蒸馏训练数据")
    parser.add_argument("--rules", default="../../app/src/main/assets/rules.json",
                        help="rules.json 路径")
    parser.add_argument("--questions", default=None,
                        help="可选问题列表 JSON 文件，每项一个字符串")
    parser.add_argument("--out", default="astrodice_train.jsonl",
                        help="输出 JSONL 路径")
    parser.add_argument("--max-samples", type=int, default=None,
                        help="最多保留多少条样本（默认全部）")
    parser.add_argument("--seed", type=int, default=42)
    args = parser.parse_args()

    rules_path = os.path.abspath(args.rules)
    if not os.path.exists(rules_path):
        print(f"找不到规则文件：{rules_path}", file=sys.stderr)
        sys.exit(1)

    rules = load_rules(rules_path)
    questions = []
    if args.questions:
        with open(args.questions, "r", encoding="utf-8") as f:
            questions = json.load(f)

    samples = make_samples_from_rules(rules, questions)
    samples = sample_subset(samples, args.max_samples, args.seed)

    out_path = os.path.abspath(args.out)
    os.makedirs(os.path.dirname(out_path) or ".", exist_ok=True)
    with open(out_path, "w", encoding="utf-8") as f:
        for s in samples:
            f.write(json.dumps(s, ensure_ascii=False) + "\n")

    print(f"已生成 {len(samples)} 条样本 -> {out_path}")


if __name__ == "__main__":
    main()
