import json
import time
import os
from groq import Groq

# 상단 설정에 추가
MAX_RATELIMIT_CONSECUTIVE = 3  # 연속 rate limit 횟수 한도

API_KEY       = os.environ.get("GROQ_API_KEY", "YOUR_GROQ_API_KEY")
INPUT_FILE    = "all_step1_cleaned_data.jsonl"
OUTPUT_FILE   = "step2_reasoning_data.jsonl"
FAILED_FILE   = "step2_failed.jsonl"
PROGRESS_FILE = "step2_progress.txt"
MODEL_ID      = "llama-3.3-70b-versatile"
SLEEP_NORMAL  = 5
SLEEP_RATE    = 60
SLEEP_ERROR   = 10
MAX_RETRY     = 3

client = Groq(api_key=API_KEY)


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
# 프롬프트
# =============================================
def get_legal_prompt(clause_text: str) -> str:
    return f"""
너는 대한민국 임대차 법률 전문가이자 공정거래위원회 조사관이야.
온디바이스 AI 학습을 위해 다음 조항을 분석해서 '지능형 답변'을 생성해줘.

[중요] 반드시 한국어로만 답변하고, 영어·중국어·일본어 등 다른 언어를 절대 섞지 마.

[조항 원문]: {clause_text}

[답변 가이드라인]:
1. [분석]: 조항의 핵심 의미 요약
2. [근거]: 관련 법령 (민법, 약관법, 주택임대차보호법 등) 명시
3. [판단]: '부당(무효 가능성 높음)', '유효', '주의' 중 하나로 결론
4. [수정 제안]: 부당할 경우, 공정한 대안 문구 제시

형식을 엄격히 지켜서 '분석 내용만' 출력해.
"""


# =============================================
# API 호출
# =============================================
def call_api_with_retry(clause: str) -> str | None:
    for attempt in range(1, MAX_RETRY + 1):
        try:
            response = client.chat.completions.create(
                model=MODEL_ID,
                messages=[
                    {
                        "role": "system",
                        "content": (
                            "당신은 대한민국 법률 전문가입니다. "
                            "반드시 한국어로만 답변하세요. "
                            "영어, 중국어, 일본어 등 외국어 절대 사용 금지."
                        )
                    },
                    {"role": "user", "content": get_legal_prompt(clause)}
                ]
            )
            return response.choices[0].message.content.strip()

        except Exception as e:
            err_msg = str(e).lower()
            if "rate limit" in err_msg or "429" in err_msg:
                print(f"  rate limit → {SLEEP_RATE}초 대기 ({attempt}/{MAX_RETRY})")
                time.sleep(SLEEP_RATE)
            else:
                print(f"  오류: {e} → {SLEEP_ERROR}초 대기 ({attempt}/{MAX_RETRY})")
                time.sleep(SLEEP_ERROR)
    return None


# =============================================
# 실패 기록
# =============================================
def log_failed(data: dict, reason: str):
    data["_fail_reason"] = reason
    with open(FAILED_FILE, "a", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False)
        f.write("\n")


# =============================================
# Step 1: 실패 건 재처리
# =============================================
def reprocess_failed():
    if not os.path.exists(FAILED_FILE):
        print("실패 파일 없음 → 바로 본 작업 진행")
        return

    with open(FAILED_FILE, "r", encoding="utf-8") as f:
        failed_lines = f.readlines()

    if not failed_lines:
        print("실패 파일 비어있음 → 바로 본 작업 진행")
        os.remove(FAILED_FILE)
        return

    total        = len(failed_lines)
    recovered    = 0
    still_failed = []

    print(f"\n실패 건 재처리 시작: {total}건")

    with open(OUTPUT_FILE, "a", encoding="utf-8") as f_out:
        for i, line in enumerate(failed_lines):
            data = json.loads(line)
            data.pop("_fail_reason", None)
            clause = data.get("input", "").strip()

            if not clause:
                continue

            print(f"  [{i + 1}/{total}] 재처리 중...")
            reasoning = call_api_with_retry(clause)

            if reasoning is None:
                print(f"  재처리 실패 → 다시 보관")
                still_failed.append(line)
                continue

            data["output"] = reasoning
            json.dump(data, f_out, ensure_ascii=False)
            f_out.write("\n")
            f_out.flush()
            recovered += 1
            print(f"  완료 ({recovered}건 복구)")
            time.sleep(SLEEP_NORMAL)

    # 여전히 실패한 건 다시 저장
    with open(FAILED_FILE, "w", encoding="utf-8") as f:
        for line in still_failed:
            f.write(line)

    if not still_failed:
        os.remove(FAILED_FILE)

    print(f"\n재처리 완료")
    print(f"  복구 성공    : {recovered}건")
    print(f"  여전히 실패  : {len(still_failed)}건")


# =============================================
# Step 2: 본 작업 (이어서 진행)
# =============================================
def run_generation():
    if not os.path.exists(INPUT_FILE):
        print(f"입력 파일 없음: {INPUT_FILE}")
        return

    with open(INPUT_FILE, "r", encoding="utf-8") as f:
        lines = f.readlines()
    total = len(lines)

    start_index = load_progress()
    if start_index > 0:
        print(f"\n인덱스 {start_index}부터 재개합니다. (총 {total}건)")

    success             = 0
    failed              = 0
    consecutive_ratelimit = 0  # 연속 rate limit 카운터

    with open(OUTPUT_FILE, "a", encoding="utf-8") as f_out:
        for i in range(start_index, total):
            data   = json.loads(lines[i])
            clause = data.get("input", "").strip()

            if not clause:
                log_failed(data, "input 없음")
                save_progress(i + 1)
                continue

            print(f"[{i + 1}/{total}] 분석 중...")
            reasoning = call_api_with_retry(clause)

            if reasoning is None:
                consecutive_ratelimit += 1
                log_failed(data, "API 최대 재시도 초과")
                failed += 1
                save_progress(i + 1)

                # 연속 rate limit 횟수 초과 시 자동 종료
                if consecutive_ratelimit >= MAX_RATELIMIT_CONSECUTIVE:
                    print(f"\n연속 {MAX_RATELIMIT_CONSECUTIVE}회 rate limit 감지")
                    print(f"오늘 일일 한도 소진으로 판단 → 자동 종료")
                    print(f"내일 재실행하면 {i + 1}번부터 이어서 시작됩니다.")
                    print(f"\n현재까지 성공 : {success}건 / 실패 : {failed}건")
                    return

                continue

            # 성공하면 연속 카운터 초기화
            consecutive_ratelimit = 0

            data["output"] = reasoning
            json.dump(data, f_out, ensure_ascii=False)
            f_out.write("\n")
            f_out.flush()
            save_progress(i + 1)
            success += 1
            print(f"  완료 ({success}건 성공 / {failed}건 실패)")
            time.sleep(SLEEP_NORMAL)

    print(f"\n작업 완료")
    print(f"  성공 : {success}건")
    print(f"  실패 : {failed}건")
    print(f"  출력 : {OUTPUT_FILE}")


# =============================================
# 메인 실행 순서
# =============================================
if __name__ == "__main__":
    reprocess_failed()  # 1. 실패 건 먼저 처리
    run_generation()    # 2. 이어서 본 작업