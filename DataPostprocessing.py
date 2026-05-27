import json
import re
import os
from collections import OrderedDict

INPUT_FILE  = "step2_reasoning_data_claude.jsonl"
OUTPUT_FILE = "step2_reasoning_data_clean_claude.jsonl"

# =============================================
# 교정 사전 (OrderedDict — 긴 패턴 우선)
# =============================================
CORRECTION_MAP = OrderedDict([
    ("dân법",       "민법"),
    ("dân",         "민"),
    ("bestimm된",   "특정된"),
    ("bestimm",     "특정"),
    ("공화",         "공정화"),
    ("공正",         "공정"),
    ("法令",         "법령"),
    ("相關",         "상관"),
    ("欠缺",         "결여"),
    ("进一步",       "추가적으로"),
    ("또는或",       "또는"),
    ("或",           "또는"),
    ("임차人的",     "임차인의"),
    ("임차人",       "임차인"),
    ("공平",         "공평"),
    ("총칙総則",     "총칙"),
    ("総則",         "총칙"),
    ("dän",          "민"),
    ("नह",           ""),
])

# 4개 섹션 태그
REQUIRED_SECTIONS = ["[분석]", "[근거]", "[판단]", "[수정 제안]"]

# [판단] 키워드 (태그 직후 100자 내에 반드시 존재해야 함)
JUDGMENT_KEYWORDS = ["부당", "주의", "유효"]

# 비부동산 데이터 식별 키워드 (이 중 하나라도 있으면 제거)
NON_REAL_ESTATE_KEYWORDS = [
    "분석 불가",
    "판단 불가",
    "검토 불가",
    "범위 외",
    "건설기계",
    "자동차 근저당",
    "임대차 계약이 아니",
    "임대차 계약서가 아닌",
    "부동산 임대차 계약 분석 요청이 아니",
]

# 허용 문자 패턴
# [수정] # * 「」 추가 — 마크다운 헤더·볼드 제거 후 잔여문자 방지용으로 유지하되
#         볼드·헤더는 아래 전처리에서 내용 보존하며 제거함
ALLOWED_PATTERN = re.compile(
    r"[^가-힣0-9\s.,·\[\]\(\)\{\}%:\"\'\/①-⑩○◎□㎡甲乙\-\—\–「」]"
)


# =============================================
# 전처리 A: 마크다운 정규화  ← 신규
#   - "# 제목 라인" 제거
#   - "## [분석]" → "[분석]" (섹션 태그 보존)
#   - "**볼드 텍스트**" → "볼드 텍스트" (내용 보존)
# =============================================
def normalize_markdown(text: str) -> str:
    # 1) ## [분석] / ## [근거] 등 섹션 헤더 → 태그만 보존
    text = re.sub(r"^#{1,3}\s*(\[(?:분석|근거|판단|수정 제안|수정제안)\])", r"\1", text, flags=re.MULTILINE)

    # 2) 나머지 # 제목 라인 제거 (내용 없는 장식 헤더)
    text = re.sub(r"^#{1,3}\s+.+$", "", text, flags=re.MULTILINE)

    # 3) **볼드** → 내용 보존 (** 제거)
    text = re.sub(r"\*\*(.+?)\*\*", r"\1", text)

    # 4) *이탤릭* → 내용 보존
    text = re.sub(r"\*(.+?)\*", r"\1", text)

    return text


# =============================================
# 전처리 B: 교정 사전 적용
# =============================================
def apply_correction_map(text: str) -> str:
    for wrong, right in CORRECTION_MAP.items():
        text = text.replace(wrong, right)
    return text


# =============================================
# 전처리 C: 대시 통일
# =============================================
def normalize_dashes(text: str) -> str:
    return text.replace("—", "-").replace("–", "-")


# =============================================
# 품질 검증 1: 비부동산 데이터 필터  ← 신규
# =============================================
def is_non_real_estate(text: str) -> bool:
    return any(kw in text for kw in NON_REAL_ESTATE_KEYWORDS)


# =============================================
# 품질 검증 2: 섹션 태그 존재 여부
# =============================================
def has_required_sections(text: str, min_count: int = 2) -> bool:
    found = sum(1 for sec in REQUIRED_SECTIONS if sec in text)
    return found >= min_count


# =============================================
# 품질 검증 3: [판단] 키워드 검증  ← 신규
#   [판단] 태그 직후 100자 내에 부당/주의/유효 존재 확인
# =============================================
def has_valid_judgment(text: str) -> bool:
    if "[판단]" not in text:
        return False
    idx = text.index("[판단]")
    snippet = text[idx: idx + 100]
    return any(kw in snippet for kw in JUDGMENT_KEYWORDS)


# =============================================
# 메인 정제 함수
# =============================================
def clean_reasoning_expert(text: str) -> str:
    if not text:
        return ""

    # Step 1: 마크다운 정규화 (## 헤더, ** 볼드 처리)  ← 신규 (기존 코드 누락)
    text = normalize_markdown(text)

    # Step 2: 교정 사전 적용
    text = apply_correction_map(text)

    # Step 3: 대시 통일
    text = normalize_dashes(text)

    # Step 4: "1. [분석]" 형태 → "[분석]" (기존 유지)
    text = re.sub(r"^\d+\.\s*", "", text, flags=re.MULTILINE)
    text = re.sub(r"\n\d+\.\s*", "\n", text)

    # Step 5: O일/O년 → 0일/0년
    text = re.sub(r"O(?=[일년월회])", "0", text)

    # Step 6: 허용 문자 외 제거
    text = ALLOWED_PATTERN.sub("", text)

    # Step 7: 중복 표현 제거
    for word in ["추가적으로", "적으로", "따라서", "그러나", "또한"]:
        text = re.sub(rf"({re.escape(word)}){{2,}}", word, text)

    # Step 8: 공백·줄바꿈 정리
    text = re.sub(r" +",       " ",  text)
    text = re.sub(r"\n\s*\n",  "\n", text)

    return text.strip()


# =============================================
# 파이프라인 실행
# =============================================
def run_cleaning_v3():
    if not os.path.exists(INPUT_FILE):
        print(f"파일을 찾을 수 없습니다: {INPUT_FILE}")
        return

    count_total          = 0
    count_saved          = 0
    count_too_short      = 0
    count_no_section     = 0
    count_no_judgment    = 0   # 신규
    count_non_real_estate = 0  # 신규
    count_error          = 0

    with open(INPUT_FILE,  "r", encoding="utf-8") as f_in, \
         open(OUTPUT_FILE, "w", encoding="utf-8") as f_out:

        for line in f_in:
            count_total += 1
            try:
                data = json.loads(line)
                original_output = data.get("output", "")
                clean_output = clean_reasoning_expert(original_output)

                # 필터 1: 30자 미만
                if len(clean_output) < 30:
                    count_too_short += 1
                    continue

                # 필터 2: 비부동산 데이터 제거  ← 신규
                if is_non_real_estate(clean_output):
                    count_non_real_estate += 1
                    continue

                # 필터 3: 섹션 태그 품질
                if not has_required_sections(clean_output):
                    count_no_section += 1
                    continue

                # 필터 4: [판단] 키워드 검증  ← 신규
                if not has_valid_judgment(clean_output):
                    count_no_judgment += 1
                    continue

                data["output"] = clean_output
                data["input"]  = data.get("input", "").replace("․", ".")

                json.dump(data, f_out, ensure_ascii=False)
                f_out.write("\n")
                count_saved += 1

            except Exception as e:
                print(f"오류 발생 (건너뜀): {e}")
                count_error += 1
                continue

    # 결과 리포트
    removed_total = count_total - count_saved
    print(f"\n정제 완료 리포트 (v3)")
    print(f"{'─' * 40}")
    print(f"  총 입력              : {count_total:>6}건")
    print(f"  저장 (고품질)        : {count_saved:>6}건")
    print(f"  ── 제거 합계         : {removed_total:>6}건")
    print(f"     너무 짧음         : {count_too_short:>6}건")
    print(f"     비부동산 데이터   : {count_non_real_estate:>6}건  ← 신규")
    print(f"     섹션 태그 부족    : {count_no_section:>6}건")
    print(f"     판단 키워드 없음  : {count_no_judgment:>6}건  ← 신규")
    print(f"     오류 건너뜀       : {count_error:>6}건")
    print(f"{'─' * 40}")
    print(f"  최종 품질률          : {count_saved / count_total * 100:.1f}%")
    print(f"\n저장 완료: {OUTPUT_FILE}")


if __name__ == "__main__":
    run_cleaning_v3()