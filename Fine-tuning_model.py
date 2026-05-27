"""
EXAONE 4.0 1.2B QLoRA Fine-tuning 스크립트
캡스톤디자인 5조 - 부동산 불공정 특약 탐지 에이전트
"""

import json
import torch
from datasets import Dataset
from transformers import (
    AutoTokenizer,
    AutoModelForCausalLM,
    TrainingArguments,
    BitsAndBytesConfig,
    DataCollatorForLanguageModeling,
)
from peft import LoraConfig, get_peft_model, TaskType
from trl import SFTTrainer, SFTConfig

# =============================================
# 설정
# =============================================
MODEL_ID       = "LGAI-EXAONE/EXAONE-4.0-1.2B"
TRAIN_FILE     = "train_final.jsonl"
TEST_FILE      = "test_final.jsonl"
OUTPUT_DIR     = "./exaone-finetuned"
MAX_LENGTH     = 512
NUM_EPOCHS     = 3
BATCH_SIZE     = 2
GRAD_ACCUM     = 8
LEARNING_RATE  = 2e-4
LORA_R         = 16
LORA_ALPHA     = 32
LORA_DROPOUT   = 0.05

# =============================================
# Alpaca 프롬프트 포맷
# =============================================
PROMPT_TEMPLATE = """### Instruction:
{instruction}

### Input:
{input}

### Response:
{output}"""


def format_prompt(example):
    return PROMPT_TEMPLATE.format(
        instruction=example["instruction"],
        input=example["input"],
        output=example["output"]
    )


# =============================================
# 데이터 로드
# =============================================
def load_jsonl(filepath):
    data = []
    with open(filepath, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line:
                data.append(json.loads(line))
    return data


def prepare_dataset(filepath, tokenizer):
    raw = load_jsonl(filepath)
    texts = [format_prompt(d) for d in raw]

    def tokenize(batch):
        tokens = tokenizer(
            batch["text"],
            truncation=True,
            max_length=MAX_LENGTH,
            padding="max_length",
        )
        tokens["labels"] = tokens["input_ids"].copy()
        return tokens

    dataset = Dataset.from_dict({"text": texts})
    dataset = dataset.map(tokenize, batched=True, remove_columns=["text"])
    return dataset


# =============================================
# 메인
# =============================================
def main():
    print("=" * 60)
    print("  EXAONE 4.0 1.2B QLoRA Fine-tuning 시작")
    print("=" * 60)

    print(f"\nGPU: {torch.cuda.get_device_name(0)}")
    print(f"VRAM: {torch.cuda.get_device_properties(0).total_memory / 1024**3:.1f}GB")

    # 4bit 양자화 설정
    bnb_config = BitsAndBytesConfig(
        load_in_4bit=True,
        bnb_4bit_use_double_quant=True,
        bnb_4bit_quant_type="nf4",
        bnb_4bit_compute_dtype=torch.bfloat16,
    )

    # 토크나이저 로드
    print(f"\n모델 로드 중: {MODEL_ID}")
    tokenizer = AutoTokenizer.from_pretrained(
        MODEL_ID,
        trust_remote_code=True
    )
    if tokenizer.pad_token is None:
        tokenizer.pad_token = tokenizer.eos_token

    # 데이터 로드
    print("\n데이터 로드 중...")
    train_dataset = prepare_dataset(TRAIN_FILE, tokenizer)
    test_dataset  = prepare_dataset(TEST_FILE, tokenizer)
    print(f"Train: {len(train_dataset)}건 / Test: {len(test_dataset)}건")

    # 모델 로드 (4bit 양자화)
    model = AutoModelForCausalLM.from_pretrained(
        MODEL_ID,
        quantization_config=bnb_config,
        device_map="auto",
        trust_remote_code=True,
    )
    model.config.use_cache = False

    # LoRA 설정
    lora_config = LoraConfig(
        task_type=TaskType.CAUSAL_LM,
        r=LORA_R,
        lora_alpha=LORA_ALPHA,
        target_modules=["q_proj", "k_proj", "v_proj", "o_proj"],
        lora_dropout=LORA_DROPOUT,
        bias="none",
    )
    model = get_peft_model(model, lora_config)
    model.print_trainable_parameters()

    # 학습 설정
    training_args = TrainingArguments(
        output_dir=OUTPUT_DIR,
        num_train_epochs=NUM_EPOCHS,
        per_device_train_batch_size=BATCH_SIZE,
        per_device_eval_batch_size=BATCH_SIZE,
        gradient_accumulation_steps=GRAD_ACCUM,
        learning_rate=LEARNING_RATE,
        fp16=False,
        bf16=True,
        logging_steps=50,
        eval_strategy="steps",
        eval_steps=200,
        save_strategy="steps",
        save_steps=200,
        save_total_limit=2,
        load_best_model_at_end=True,
        report_to="none",
        warmup_steps=10,
        lr_scheduler_type="cosine",
    )

    # Data Collator
    data_collator = DataCollatorForLanguageModeling(
        tokenizer=tokenizer,
        mlm=False,
    )

    # Trainer
    trainer = SFTTrainer(
        model=model,
        args=training_args,
        train_dataset=train_dataset,
        eval_dataset=test_dataset,
        data_collator=data_collator,
    )

    # 학습 시작
    print("\n학습 시작!")
    trainer.train()

    # 모델 저장
    print(f"\n모델 저장 중: {OUTPUT_DIR}")
    trainer.save_model(OUTPUT_DIR)
    tokenizer.save_pretrained(OUTPUT_DIR)

    print("\n" + "=" * 60)
    print("  파인튜닝 완료!")
    print(f"  저장 경로: {OUTPUT_DIR}")
    print("=" * 60)


if __name__ == "__main__":
    main()