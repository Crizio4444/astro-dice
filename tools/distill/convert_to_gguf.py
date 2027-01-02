#!/usr/bin/env python3
"""把微调后的 Qwen3-1.7B-Instruct + LoRA 合并并转换为 GGUF。

需要：
    - 合并后的 PyTorch 模型（HF 格式）
    - llama.cpp 源码中的 convert_hf_to_gguf.py
    - llama.cpp 编译出的 llama-quantize（可选，用于量化）

用法示例：
    python convert_to_gguf.py \
        --model ./astrodice-qwen3-1.7b-lora/merged \
        --out-file astrodice-qwen3-1.7b-q4_k_m.gguf \
        --quant Q4_K_M
"""

import argparse
import os
import subprocess
import sys


def run(cmd: list[str], cwd: str | None = None) -> None:
    print("$ " + " ".join(cmd))
    subprocess.check_call(cmd, cwd=cwd)


def main():
    parser = argparse.ArgumentParser(description="合并 LoRA 并转换为 GGUF")
    parser.add_argument("--model", required=True,
                        help="合并后的 HF 模型目录（基座 + LoRA）")
    parser.add_argument("--llama-cpp", default="../../libllama/src/main/cpp/llama.cpp",
                        help="llama.cpp 源码目录")
    parser.add_argument("--out-file", default="astrodice-qwen3-1.7b-q4_k_m.gguf",
                        help="输出 GGUF 文件名")
    parser.add_argument("--quant", default="Q4_K_M",
                        help="量化级别，例如 Q4_K_M、Q5_K_M、Q8_0；不量化则填 none")
    args = parser.parse_args()

    model_dir = os.path.abspath(args.model)
    llama_cpp = os.path.abspath(args.llama_cpp)
    out_file = os.path.abspath(args.out_file)

    convert_script = os.path.join(llama_cpp, "convert_hf_to_gguf.py")
    if not os.path.exists(convert_script):
        print(f"找不到 convert_hf_to_gguf.py：{convert_script}", file=sys.stderr)
        print("请确保 llama.cpp 子模块已初始化或路径正确。", file=sys.stderr)
        sys.exit(1)

    os.makedirs(os.path.dirname(out_file) or ".", exist_ok=True)

    # 第一步：转成 FP16 GGUF
    fp16_file = out_file.replace(".gguf", "-f16.gguf")
    run([
        sys.executable, convert_script,
        model_dir,
        "--outfile", fp16_file,
        "--outtype", "f16",
    ])

    # 第二步：量化（可选）
    if args.quant.lower() == "none":
        os.replace(fp16_file, out_file)
    else:
        quantize_bin = os.path.join(llama_cpp, "build", "bin", "llama-quantize")
        if not os.path.exists(quantize_bin):
            # Windows 可执行文件后缀
            quantize_bin = quantize_bin + ".exe"
        if not os.path.exists(quantize_bin):
            print(f"找不到 llama-quantize：{quantize_bin}", file=sys.stderr)
            print("请先编译 llama.cpp 或手动量化。", file=sys.stderr)
            sys.exit(1)
        run([quantize_bin, fp16_file, out_file, args.quant])
        os.remove(fp16_file)

    print(f"GGUF 已生成：{out_file}")


if __name__ == "__main__":
    main()
