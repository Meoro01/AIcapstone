import json
import re
import os
from glob import glob


# =============================================
# 구조 감지
# =============================================
def detect_structure(doc_body: dict) -> tuple[list, str]:
    """
    신형(sections) / 구형(sub_documents) 자동 감지.
    둘 다 없으면 빈 리스트 + 경고 반환.
    """
    if "sections" in doc_body:
        return doc_body["sections"], "sections"
    elif "sub_documents" in doc_body:
        return doc_body["sub_documents"], "sub_documents"
    else:
        return [], "unknown"


# =============================================
# 단일 아이템에서 조항 번호 + 텍스트 + 라벨 추출
# =============================================
def parse_item(item: dict) -> tuple[str | int, str, list]:
    """
    (조항번호, 텍스트, 라벨리스트) 반환.
    텍스트가 없으면 ("", "", []) 반환.
    """
    # 조항 번호
    fmt     = item.get("format", {})
    art_idx = fmt.get("article", item.get("article", "서문"))

    # 텍스트
    content_body = item.get("content", item)
    text = ""

    if "description" in content_body:
        text = content_body["description"]
    elif "contents" in content_body:
        contents = content_body.get("contents", [])
        if contents:
            text = contents[0].get("text", "")

    text = text.strip()

    # 라벨
    labels = content_body.get("content_labels", [])

    return art_idx, text, labels


# =============================================
# 개인정보 / 노이즈 필터
# =============================================
NOISE_KEYWORDS = ["@성명", "@고유번호", "@주소", "성명 :", "주소 :"]
NOISE_PATTERN  = re.compile(r'^[․.\s]+$')

def is_noise(text: str) -> bool:
    if any(kw in text for kw in NOISE_KEYWORDS):
        return True
    if NOISE_PATTERN.match(text):
        return True
    return False


# =============================================
# 파일 1개 처리
# =============================================
def process_file(file_path: str) -> tuple[list, str | None]:
    """
    성공 시 (조항 리스트, None) 반환.
    실패 시 ([], 오류 메시지) 반환.
    """
    try:
        with open(file_path, "r", encoding="utf-8-sig") as f:
            data = json.load(f)

        doc_body = data.get("document", data)
        items, structure_type = detect_structure(doc_body)

        # 보완 2: unknown 구조 경고
        if structure_type == "unknown":
            return [], f"알 수 없는 구조: {file_path}"

        articles: dict[str | int, dict] = {}

        for item in items:
            art_idx, text, labels = parse_item(item)

            if not text:
                continue
            if is_noise(text):
                continue

            key = art_idx if art_idx else "서문"
            if key not in articles:
                articles[key] = {"texts": [], "labels": set()}

            articles[key]["texts"].append(text)
            articles[key]["labels"].update(labels)

        # 조항 병합
        results = []
        for key, content in articles.items():
            full_text = " ".join(content["texts"]).replace("\n", " ").strip()

            # 보완 4: 최소 길이 30자로 상향
            if len(full_text) < 30:
                continue

            results.append({
                "instruction": "다음 부동산 계약 조항의 부당성을 법리적으로 분석하고 판단 결과를 제시하세요.",
                "input": full_text,
                "label_code": sorted(list(content["labels"])),  # 보완 3: 정렬로 결정적 순서 보장
                "output": "PENDING_REASONING_GENERATION",
                "source_file": os.path.basename(file_path),    # 디버깅용 출처 파일명
                "structure_type": structure_type                 # 구조 유형 기록
            })

        return results, None

    except json.JSONDecodeError as e:
        return [], f"JSON 파싱 실패 ({file_path}): {e}"
    except Exception as e:
        return [], f"알 수 없는 오류 ({file_path}): {e}"


# =============================================
# 메인 추출 함수
# =============================================
def extract_universal(input_dir: str, output_file: str):
    json_files = glob(os.path.join(input_dir, "**/*.json"), recursive=True)
    total_files = len(json_files)
    print(f"총 {total_files}개 파일 분석 시작...")

    final_dataset = []
    failed_files  = []

    for idx, file_path in enumerate(json_files, 1):
        # 보완 5: 100개마다 진행 상황 출력
        if idx % 100 == 0 or idx == total_files:
            print(f"  진행: {idx}/{total_files} ({idx/total_files*100:.1f}%) | 누적 조항: {len(final_dataset)}건")

        results, error = process_file(file_path)

        if error:
            failed_files.append(error)
            continue

        final_dataset.extend(results)

    # 저장
    with open(output_file, "w", encoding="utf-8") as f:
        for item in final_dataset:
            json.dump(item, f, ensure_ascii=False)
            f.write("\n")

    # 보완 1: 실패 파일 별도 리포트
    print(f"\n추출 완료 리포트")
    print(f"{'─' * 40}")
    print(f"  처리 파일    : {total_files}건")
    print(f"  성공         : {total_files - len(failed_files)}건")
    print(f"  실패         : {len(failed_files)}건")
    print(f"  추출 조항    : {len(final_dataset)}건")
    print(f"  출력 파일    : {output_file}")

    if failed_files:
        fail_log = "step1_failed_files.txt"
        with open(fail_log, "w", encoding="utf-8") as f:
            f.write("\n".join(failed_files))
        print(f"  실패 로그    : {fail_log}")


# =============================================
# 보완 6: __main__ 가드 추가
# =============================================
if __name__ == "__main__":
    INPUT_DIR   = "data/05_contract/train_label/"
    OUTPUT_FILE = "all_step1_cleaned_data.jsonl"
    extract_universal(INPUT_DIR, OUTPUT_FILE)