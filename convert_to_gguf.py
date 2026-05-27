import subprocess
import sys
import os

# ========================================
# 1단계: 기본 모델 다운로드
# ========================================
print("1단계: EXAONE 4.0 1.2B 기본 모델 다운로드 중...")

if not os.path.exists("./exaone-base"):
    from huggingface_hub import snapshot_download
    snapshot_download(
        repo_id="LGAI-EXAONE/EXAONE-4.0-1.2B",
        local_dir="./exaone-base",
        ignore_patterns=["*.msgpack", "*.h5"]
    )
    print("기본 모델 다운로드 완료!")
else:
    print("기본 모델 이미 존재 -> 건너뜀")

# ========================================
# 2단계: 기본 모델 + LoRA 어댑터 merge
# ========================================
print("\n2단계: 기본 모델 + LoRA 어댑터 합치는 중...")

from transformers import AutoModelForCausalLM, AutoTokenizer
from peft import PeftModel
import torch

ADAPTER_PATH = r"C:\Users\dandy\PycharmProjects\CapStoneAI\exaone-finetuned_80"

print("기본 모델 로딩 중...")
base_model = AutoModelForCausalLM.from_pretrained(
    "./exaone-base",
    dtype=torch.float16,
    trust_remote_code=True,
    device_map="cpu"
)

print("LoRA 어댑터 합치는 중...")
model = PeftModel.from_pretrained(base_model, ADAPTER_PATH)
model = model.merge_and_unload()

print("합친 모델 저장 중...")
os.makedirs("./exaone-merged", exist_ok=True)
model.save_pretrained("./exaone-merged")

tokenizer = AutoTokenizer.from_pretrained(
    ADAPTER_PATH,
    trust_remote_code=True
)
tokenizer.save_pretrained("./exaone-merged")
print("merge 완료!")

# ========================================
# 3단계: GGUF 변환
# ========================================
print("\n3단계: GGUF 변환 중...")

subprocess.run([
    sys.executable,
    "llama.cpp/llama.cpp/convert_hf_to_gguf.py",
    "./exaone-merged",
    "--outfile", "./exaone-merged/model_f16.gguf",
    "--outtype", "f16"
], check=True)

print("\n========================================")
print("모든 단계 완료!")
print("변환된 파일: ./exaone-merged/model_f16.gguf")
print("========================================")
