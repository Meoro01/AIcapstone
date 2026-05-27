# check_rag_data.py
import json
from datasets import load_dataset

# real_estate_cases.json 확인
with open("real_estate_cases.json", "r", encoding="utf-8") as f:
    cases = json.load(f)

print(f"real_estate_cases 총 건수: {len(cases)}건")
print(f"\n샘플 키 목록: {list(cases[0].keys())}")
print(f"\n샘플 데이터:")
print(f"  casename : {cases[0].get('casename', '')}")
print(f"  facts    : {str(cases[0].get('facts', ''))[:100]}")
print(f"  ruling   : {str(cases[0].get('ruling', ''))[:100]}")

# LawQA 확인
print(f"\nLawQA 로딩 중...")
lawqa = load_dataset("jihye-moon/LawQA-Ko")
print(f"LawQA 총 건수: {len(lawqa['train'])}건")
print(f"\nLawQA 샘플:")
sample = lawqa['train'][0]
print(f"  question : {sample['question'][:100]}")
print(f"  answer   : {sample['answer'][:100]}")