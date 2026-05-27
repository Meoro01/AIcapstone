import json
import time
import os
import re
import anthropic

# =============================================
# 설정
# =============================================
API_KEY       = os.environ.get("ANTHROPIC_API_KEY", "YOUR_GROQ_API_KEY")
INPUT_FILE    = "all_step1_cleaned_data.jsonl"
OUTPUT_FILE   = "step2_reasoning_data_claude.jsonl"
FAILED_FILE   = "step2_failed_claude.jsonl"
PROGRESS_FILE = "step2_progress_claude.txt"
MODEL_ID      = "claude-haiku-4-5-20251001"
MAX_TOKENS    = 2000
SLEEP_NORMAL  = 0.5
SLEEP_RATE    = 30
SLEEP_ERROR   = 10

client = anthropic.Anthropic(api_key=API_KEY)

# =============================================
# 시스템 프롬프트
# 변경사항:
# 1. 법령 번호 불확실 시 이름만 기재하도록 명시
# 2. 불확실한 판례 번호 인용 금지 명시
# =============================================
SYSTEM_PROMPT = """당신은 부동산 임대차 계약서의 불공정 조항을 분석하는 법률 전문가입니다.
반드시 아래 4가지 항목을 모두 포함하여 답변하세요.
각 항목은 최대 3문장으로 간결하게 작성하세요.

[분석]: (조항의 핵심 내용 + 문제점 + 이유, 3문장 이내)
[근거]: (핵심 법령 1~2개 + 간단한 설명)
[판단]: (유효 / 주의 / 부당(무효 가능성 있음) / 부당(무효 가능성 높음) + 이유 1문장)
[수정 제안]: (구체적 수정안 3문장 이내, 유효한 경우 반드시 '필요하지 않습니다.' 기재)

반드시 한국어로만 답변하고 외국어 절대 사용 금지.
각 항목은 반드시 완전한 문장으로 끝내세요.

중요: 법령 조항 번호가 확실하지 않은 경우
번호 없이 법령 이름만 기재하세요.
예시) '주택임대차보호법에 따르면...' (O)
      '주택임대차보호법 제999조에 따르면...' (확실하지 않으면 X)
불확실한 판례 번호는 절대 인용하지 마세요."""


# =============================================
# 실제 존재하는 법령명 화이트리스트
# =============================================
VALID_LAWS = [
    "주택임대차보호법",
    "민법",
    "약관의 규제에 관한 법률",
    "약관규제법",
    "상가건물 임대차보호법",
    "상가건물임대차보호법",
    "공인중개사법",
    "부동산 거래신고 등에 관한 법률",
    "부동산거래신고법",
    "임대주택법",
    "주택법",
    "건축법",
    "소비자기본법",
    "전세사기피해자 지원 및 주거안정에 관한 특별법",
]


# =============================================
# 잘림 판별
# =============================================
ENDING_MARKERS = (
    "다.", "요.", "합니다.", "없습니다.", "됩니다.",
    "바랍니다.", "않습니다.", "입니다.", "겠습니다.",
    "드립니다.", "주세요.", "습니다.", "니다."
)

def is_truncated(output: str) -> bool:
    """출력이 불완전한지 판별"""
    if not output:
        return True
    if not all(tag in output for tag in ["[분석]", "[근거]", "[판단]", "[수정 제안]"]):
        return True
    return not output.rstrip().endswith(ENDING_MARKERS)


# =============================================
# 법령 번호 환각 감지
# 추가된 기능:
# 법령명 없이 조항 번호만 나오거나
# 화이트리스트에 없는 법령명이 나오면 의심
# =============================================
def has_suspicious_law_reference(output: str) -> bool:
    """의심스러운 법령 번호 패턴 감지"""

    # [근거] 섹션만 추출
    match = re.search(r'\[근거\](.*?)(?=\[판단\]|\Z)', output, re.DOTALL)
    if not match:
        return False

    geunjeo_section = match.group(1).strip()

    # 화이트리스트에 있는 법령명이 하나라도 있는지 확인
    has_valid_law = any(law in geunjeo_section for law in VALID_LAWS)

    # 조항 번호 패턴 추출 (예: 제623조, 제6조의2)
    article_pattern = re.findall(r'제\s*\d+\s*조', geunjeo_section)

    # 조항 번호는 있는데 유효한 법령명이 없으면 의심
    if article_pattern and not has_valid_law:
        return True

    return False


# =============================================
# 판단 키워드 검증
# =============================================
VALID_JUDGMENTS = [
    "유효",
    "주의",
    "부당(무효 가능성 있음)",
    "부당(무효 가능성 높음)",
]

def has_valid_judgment(output: str) -> bool:
    """[판단] 섹션에 유효한 키워드가 있는지 확인"""
    match = re.search(r'\[판단\](.*?)(?=\[수정 제안\]|\Z)', output, re.DOTALL)
    if not match:
        return False
    judgment_section = match.group(1).strip()
    return any(keyword in judgment_section for keyword in VALID_JUDGMENTS)


# =============================================
# 진행률
# =============================================
def load_progress() -> int:
    if os.path.exists(PROGRESS_FILE):
        with open(PROGRESS_FILE, "r") as f:
            try:
                return int(f.read().strip())
            except ValueError:
                return 0
    return 0


def save_progress(index: int):
    with open(PROGRESS_FILE, "w") as f:
        f.write(str(index))


# =============================================
# 실패 기록
# =============================================
def log_failed(data: dict, reason: str = ""):
    data["fail_reason"] = reason
    with open(FAILED_FILE, "a", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False)
        f.write("\n")


# =============================================
# API 호출
# 변경사항:
# 1. 잘림 감지 유지
# 2. 법령 번호 환각 감지 추가
# 3. 판단 키워드 검증 추가
# 4. 실패 사유 로깅 추가
# rate limit만 예외적으로 재시도
# =============================================
def call_api(clause: str) -> str | None:
    try:
        response = client.messages.create(
            model=MODEL_ID,
            max_tokens=MAX_TOKENS,
            system=SYSTEM_PROMPT,
            messages=[
                {"role": "user", "content": f"다음 부동산 계약 조항을 분석해주세요:\n\n{clause}"}
            ]
        )
        result = response.content[0].text.strip()

        # 검증 1: 잘림 감지
        if is_truncated(result):
            print(f"  [검증 실패] 잘림 감지 → 실패 처리")
            return None, "truncated"

        # 검증 2: 판단 키워드 확인
        if not has_valid_judgment(result):
            print(f"  [검증 실패] 유효하지 않은 판단 키워드 → 실패 처리")
            return None, "invalid_judgment"

        # 검증 3: 법령 번호 환각 감지
        if has_suspicious_law_reference(result):
            print(f"  [검증 실패] 의심 법령 번호 감지 → 실패 처리")
            return None, "suspicious_law"

        return result, "success"

    except anthropic.RateLimitError:
        print(f"  rate limit → {SLEEP_RATE}초 대기 후 1회 재시도")
        time.sleep(SLEEP_RATE)
        try:
            response = client.messages.create(
                model=MODEL_ID,
                max_tokens=MAX_TOKENS,
                system=SYSTEM_PROMPT,
                messages=[
                    {"role": "user", "content": f"다음 부동산 계약 조항을 분석해주세요:\n\n{clause}"}
                ]
            )
            result = response.content[0].text.strip()

            if is_truncated(result):
                return None, "truncated_after_retry"
            if not has_valid_judgment(result):
                return None, "invalid_judgment_after_retry"
            if has_suspicious_law_reference(result):
                return None, "suspicious_law_after_retry"

            return result, "success"

        except Exception:
            return None, "error_after_retry"

    except Exception as e:
        if "credit balance is too low" in str(e):
            print("크레딧 부족 → 충전 후 재실행하세요")
        else:
            print(f"  오류: {e}")
        return None, f"error: {str(e)}"


# =============================================
# 메인 실행
# =============================================
def run_generation():
    with open(INPUT_FILE, "r", encoding="utf-8") as f:
        lines = f.readlines()
    total = len(lines)

    start_index = load_progress()
    if start_index > 0:
        print(f"인덱스 {start_index}부터 재개합니다. (총 {total}건)")
    else:
        print(f"처음부터 시작합니다. (총 {total}건)")

    success        = 0
    failed         = 0
    fail_truncated = 0
    fail_judgment  = 0
    fail_law       = 0
    fail_other     = 0

    with open(OUTPUT_FILE, "a", encoding="utf-8") as f_out:
        for i in range(start_index, total):
            data   = json.loads(lines[i])
            clause = data.get("input", "").strip()

            if not clause:
                save_progress(i + 1)
                continue

            print(f"[{i + 1}/{total}] 분석 중...")

            output, reason = call_api(clause)

            if output is None:
                print(f"  실패 사유: {reason} → 실패 파일에 보관")
                log_failed(data, reason)
                failed += 1

                # 실패 사유별 카운트
                if "truncated"        in reason: fail_truncated += 1
                elif "judgment"       in reason: fail_judgment  += 1
                elif "suspicious_law" in reason: fail_law       += 1
                else:                            fail_other     += 1

                save_progress(i + 1)
                continue

            data["output"] = output
            json.dump(data, f_out, ensure_ascii=False)
            f_out.write("\n")
            f_out.flush()

            save_progress(i + 1)
            success += 1
            print(f"  완료 ({success}건 성공 / {failed}건 실패)")
            time.sleep(SLEEP_NORMAL)

    print(f"\n{'='*50}")
    print(f"작업 완료")
    print(f"{'='*50}")
    print(f"  성공           : {success}건")
    print(f"  실패 합계      : {failed}건")
    print(f"  ├ 잘림         : {fail_truncated}건")
    print(f"  ├ 판단 키워드  : {fail_judgment}건")
    print(f"  ├ 의심 법령    : {fail_law}건")
    print(f"  └ 기타 오류    : {fail_other}건")
    print(f"{'='*50}")
    print(f"  출력 파일      : {OUTPUT_FILE}")
    print(f"  실패 파일      : {FAILED_FILE}")


if __name__ == "__main__":
    run_generation()