import json
import os
import random
from collections import Counter
import re

# =============================================
# 설정
# =============================================
INPUT_FILE  = "step2_reasoning_data_claude.jsonl"
TRAIN_FILE  = "train_final.jsonl"
TEST_FILE   = "test_final.jsonl"
RATIO       = 0.8

MARKDOWN_REPLACEMENTS = [
    ("**[분석]**",      "[분석]"),
    ("**[근거]**",      "[근거]"),
    ("**[판단]**",      "[판단]"),
    ("**[수정 제안]**", "[수정 제안]"),
    ("## [분석]",       "[분석]"),
    ("## [근거]",       "[근거]"),
    ("## [판단]",       "[판단]"),
    ("## [수정 제안]",  "[수정 제안]"),
    ("# 부동산",        ""),
    ("---\n",           ""),
]

REQUIRED_TAGS      = ["[분석]", "[근거]", "[판단]", "[수정 제안]"]
JUDGMENT_KEYWORDS  = ["부당", "주의", "유효"]
ENDING_MARKERS     = (
    "다.", "요.", "합니다.", "없습니다.", "됩니다.",
    "바랍니다.", "않습니다.", "입니다.", "겠습니다.",
    "드립니다.", "주세요.", "습니다.", "니다."
)


# =============================================
# 마크다운 정리
# =============================================
def clean_output(output: str) -> str:
    lines = output.split('\n')

    # 첫 줄이 # 제목이면 제거
    while lines and re.match(r'^#+\s', lines[0].strip()):
        lines.pop(0)

    output = '\n'.join(lines)

    # ** 볼드 제거
    output = re.sub(r'\*\*(.+?)\*\*', r'\1', output)

    # 기존 MARKDOWN_REPLACEMENTS
    for old, new in MARKDOWN_REPLACEMENTS:
        output = output.replace(old, new)

    # 연속 빈 줄 제거
    while "\n\n\n" in output:
        output = output.replace("\n\n\n", "\n\n")

    return output.strip()


# =============================================
# 품질 검증
# =============================================
JUDGMENT_KEYWORDS  = ["부당(무효 가능성 높음)", "부당(무효 가능성 있음)", "주의", "유효"]

def is_valid(output: str) -> bool:
    if not output or len(output) < 50:
        return False
    if not all(tag in output for tag in REQUIRED_TAGS):
        return False
    if not output.rstrip().endswith(ENDING_MARKERS):
        return False
    if not any(kw in output for kw in JUDGMENT_KEYWORDS):  # ← 정확한 표현으로 체크
        return False
    return True

# =============================================
# 데이터 로드
# =============================================
def load_contract_data(filepath: str) -> list:
    data    = []
    skipped = 0

    if not os.path.exists(filepath):
        print(f"파일 없음: {filepath}")
        return data

    with open(filepath, "r", encoding="utf-8") as f:
        for line in f:
            item   = json.loads(line.strip())
            output = clean_output(item.get("output", ""))

            if not is_valid(output):
                skipped += 1
                continue

            data.append({
                "instruction": item["instruction"],
                "input":       item["input"],
                "output":      output,
                "source":      "contract"
            })

    if skipped > 0:
        print(f"  품질 미달 제거: {skipped}건")

    return data


# =============================================
# train / test 분리 & 저장
# =============================================
def split_and_save(all_data: list):
    random.seed(42)
    random.shuffle(all_data)

    split_idx  = int(len(all_data) * RATIO)
    train_data = all_data[:split_idx]
    test_data  = all_data[split_idx:]

    for path, dataset in [(TRAIN_FILE, train_data), (TEST_FILE, test_data)]:
        with open(path, "w", encoding="utf-8") as f:
            for item in dataset:
                f.write(json.dumps(item, ensure_ascii=False) + "\n")

    print(f"\n저장 완료")
    print(f"  train_final.jsonl : {len(train_data)}건")
    print(f"  test_final.jsonl  : {len(test_data)}건")


# =============================================
# 메인 실행
# =============================================
def build_dataset():
    print(f"데이터 로드 중: {INPUT_FILE}")
    contract_data = load_contract_data(INPUT_FILE)
    print(f"contract 데이터: {len(contract_data)}건")

    if not contract_data:
        print("데이터 없음 → 종료")
        return

    # 판단 유형 분포 확인
    judgments = []
    for item in contract_data:
        output = item["output"]
        if "부당(무효 가능성 높음)" in output:
            judgments.append("부당(무효 가능성 높음)")
        elif "부당(무효 가능성 있음)" in output:
            judgments.append("부당(무효 가능성 있음)")
        elif "주의" in output:
            judgments.append("주의")
        elif "유효" in output:
            judgments.append("유효")
        else:
            judgments.append("기타")

    print("\n판단 유형 분포:")
    for judgment, count in Counter(judgments).most_common():
        pct = count / len(contract_data) * 100
        print(f"  {judgment:20s}: {count}건 ({pct:.1f}%)")

    split_and_save(contract_data)


if __name__ == "__main__":
    build_dataset()