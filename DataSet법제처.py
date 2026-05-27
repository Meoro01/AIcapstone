import requests
import json
import time
import os

# =============================================
# 설정
# =============================================
API_KEY     = "dandy011226"
OUTPUT_FILE = "real_estate_cases_new.json"

SEARCH_QUERIES = [
    "임대차",
    "보증금반환",
    "임차인",
    "전세보증금",
    "임대차해지",
    "계약갱신",
    "원상복구",
    "묵시적갱신",
    "수선의무",
    "전대금지",
    "임차권등기",
    "대항력",
    "확정일자",
    "차임연체",
    "전세사기",
    "소액임차인",
    "우선변제권",
    "권리금반환",
    "임대차갱신",
    "임차권양도",
    "보증금미반환",
    "주택임대차",
    "임대차분쟁",
    "임차보증금",
]

LEASE_KEYWORDS = ["임대차", "임차인", "보증금", "전세", "월세", "임대인", "임차권"]


# =============================================
# 판례 목록 검색
# =============================================
def search_prec(query, page=1, display=100):
    params = {
        "OC"     : API_KEY,
        "target" : "prec",
        "type"   : "JSON",
        "search" : 1,
        "query"  : query,
        "display": display,
        "page"   : page,
    }
    res = requests.get("http://www.law.go.kr/DRF/lawSearch.do", params=params)
    return res.json()


# =============================================
# 판례 본문 상세 조회
# =============================================
def get_prec_detail(prec_id):
    params = {
        "OC"    : API_KEY,
        "target": "prec",
        "ID"    : prec_id,
        "type"  : "JSON",
    }
    res = requests.get("http://www.law.go.kr/DRF/lawService.do", params=params)
    return res.json()


# =============================================
# 전체 수집
# =============================================
def collect():

    # 기존 데이터 불러오기 (중복 방지)
    if os.path.exists(OUTPUT_FILE):
        with open(OUTPUT_FILE, "r", encoding="utf-8") as f:
            existing = json.load(f)
        results  = existing
        seen_ids = set(str(item.get("id", "")) for item in existing)
        print(f"기존 데이터 {len(existing)}건 로드 완료\n")
    else:
        results  = []
        seen_ids = set()

    new_count = 0

    for query in SEARCH_QUERIES:
        print(f"\n검색 중: {query}")

        # 총 건수 확인
        data  = search_prec(query, page=1, display=1)
        total = int(data.get("PrecSearch", {}).get("totalCnt", 0))
        print(f"  총 {total}건 발견")

        if total == 0:
            continue

        total_pages = min((total // 100) + 1, 5)

        for page in range(1, total_pages + 1):
            data  = search_prec(query, page=page, display=100)
            precs = data.get("PrecSearch", {}).get("prec", [])

            if not isinstance(precs, list):
                precs = [precs]

            if not precs:
                break

            print(f"  페이지 {page}/{total_pages} → {len(precs)}건")

            for prec in precs:
                prec_id = str(prec.get("판례일련번호", ""))

                if not prec_id or prec_id in seen_ids:
                    continue
                seen_ids.add(prec_id)

                try:
                    detail_data = get_prec_detail(prec_id)
                    detail      = detail_data.get("PrecService", {})

                    판시사항 = detail.get("판시사항", "") or ""
                    판결요지 = detail.get("판결요지", "") or ""
                    casename = detail.get("사건명", "") or ""

                    # 임대차 관련 필터링 (사건명 포함)
                    text = 판시사항 + 판결요지 + casename
                    if not any(kw in text for kw in LEASE_KEYWORDS):
                        continue

                    results.append({
                        "id"      : prec_id,
                        "casename": casename,
                        "court"   : detail.get("법원명", ""),
                        "date"    : detail.get("선고일자", ""),
                        "facts"   : 판시사항[:500],
                        "ruling"  : {"text": 판결요지[:300]},
                        "ref_law" : detail.get("참조조문", ""),
                        "source"  : "law_api"
                    })

                    new_count += 1
                    print(f"    ✅ [신규 {new_count}건] {casename}")
                    time.sleep(0.3)

                except Exception as e:
                    print(f"    ❌ 오류: {e}")
                    continue

            time.sleep(0.5)

    # 저장
    with open(OUTPUT_FILE, "w", encoding="utf-8") as f:
        json.dump(results, f, ensure_ascii=False, indent=2)

    print(f"\n{'='*50}")
    print(f"기존 데이터  : {len(results) - new_count}건")
    print(f"신규 추가    : {new_count}건")
    print(f"최종 합계    : {len(results)}건")
    print(f"파일         : {OUTPUT_FILE}")
    print(f"{'='*50}")


if __name__ == "__main__":
    collect()