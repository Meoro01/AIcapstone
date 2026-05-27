# check_etc2.py
import json

with open("train_final.jsonl", "r", encoding="utf-8") as f:
    lines = f.readlines()

with open("test_final.jsonl", "r", encoding="utf-8") as f:
    lines += f.readlines()

for line in lines:
    item = json.loads(line)
    output = item["output"]
    if not any(j in output for j in ["부당", "주의", "유효"]):
        print(item["input"][:100])
        print(output[:200])
        print("---")