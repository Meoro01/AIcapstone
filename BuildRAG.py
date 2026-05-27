# BuildRAG.py
import json
import chromadb
from chromadb.utils import embedding_functions
from datasets import load_dataset

# =============================================
# 설정
# =============================================
DB_PATH       = "./chroma_db"
REAL_ESTATE_FILE = "real_estate_cases.json"

# 임대차 관련 키워드
LEASE_KEYWORDS = ["임대차", "임차인", "임차보증금", "전세", "월세", "보증금", "임대인"]
LAWQA_KEYWORDS = ["임대차", "임차인", "전세", "월세", "보증금", "임대인", "전입신고", "확정일자"]

# KR-ELECTRA 임베딩
embedding_fn = embedding_functions.SentenceTransformerEmbeddingFunction(
    model_name="snunlp/KR-ELECTRA-discriminator"
)

# ChromaDB 초기화
client = chromadb.PersistentClient(path=DB_PATH)


# =============================================
# 1. real_estate_cases 저장
# =============================================
def build_real_estate_collection():
    # 기존 컬렉션 삭제 후 재생성
    try:
        client.delete_collection("real_estate")
    except:
        pass

    collection = client.create_collection(
        name="real_estate",
        embedding_function=embedding_fn
    )

    with open(REAL_ESTATE_FILE, "r", encoding="utf-8") as f:
        cases = json.load(f)

    documents = []
    metadatas = []
    ids       = []

    for case in cases:
        facts    = case.get("facts", "")
        ruling   = case.get("ruling", {})
        ruling_text = ruling.get("text", "") if isinstance(ruling, dict) else ""
        casename = case.get("casename", "")
        case_id  = str(case.get("id", ""))

        # 임대차 관련 필터링
        if not any(kw in facts for kw in LEASE_KEYWORDS):
            continue
        if len(facts) < 50:
            continue

        # 저장할 텍스트 (검색용)
        document = f"사건명: {casename}\n사실관계: {facts[:500]}\n판결: {ruling_text[:200]}"

        documents.append(document)
        metadatas.append({
            "casename"    : casename,
            "facts"       : facts[:300],
            "ruling"      : ruling_text[:200],
            "source"      : "real_estate"
        })
        ids.append(f"re_{case_id}")

    # 배치로 저장
    batch_size = 50
    for i in range(0, len(documents), batch_size):
        collection.add(
            documents=documents[i:i+batch_size],
            metadatas=metadatas[i:i+batch_size],
            ids=ids[i:i+batch_size]
        )
        print(f"  real_estate 저장 중: {min(i+batch_size, len(documents))}/{len(documents)}건")

    print(f"✅ real_estate 컬렉션 완료: {len(documents)}건")
    return len(documents)


# =============================================
# 2. LawQA 저장
# =============================================
def build_lawqa_collection():
    try:
        client.delete_collection("lawqa")
    except:
        pass

    collection = client.create_collection(
        name="lawqa",
        embedding_function=embedding_fn
    )

    lawqa = load_dataset("jihye-moon/LawQA-Ko")

    documents = []
    metadatas = []
    ids       = []

    for i, item in enumerate(lawqa["train"]):
        question = item.get("question", "")
        answer   = item.get("answer", "")

        # 임대차 관련 필터링
        if not any(kw in question for kw in LAWQA_KEYWORDS):
            continue
        if len(answer) < 30:
            continue

        document = f"질문: {question}\n답변: {answer[:500]}"

        documents.append(document)
        metadatas.append({
            "question" : question,
            "answer"   : answer[:500],
            "source"   : "lawqa"
        })
        ids.append(f"lq_{i}")

    batch_size = 50
    for i in range(0, len(documents), batch_size):
        collection.add(
            documents=documents[i:i+batch_size],
            metadatas=metadatas[i:i+batch_size],
            ids=ids[i:i+batch_size]
        )
        print(f"  LawQA 저장 중: {min(i+batch_size, len(documents))}/{len(documents)}건")

    print(f"✅ LawQA 컬렉션 완료: {len(documents)}건")
    return len(documents)


# =============================================
# 3. 검색 테스트
# =============================================
def search_test():
    re_collection  = client.get_collection("real_estate", embedding_function=embedding_fn)
    lq_collection  = client.get_collection("lawqa",       embedding_function=embedding_fn)

    query = "임차인은 임대인 동의 없이 전대할 수 없다"
    print(f"\n검색 쿼리: {query}")

    # real_estate 검색
    re_results = re_collection.query(query_texts=[query], n_results=2)
    print(f"\n[real_estate 검색 결과]")
    for i, (doc, meta) in enumerate(zip(
        re_results["documents"][0],
        re_results["metadatas"][0]
    )):
        print(f"  {i+1}. 사건명: {meta['casename']}")
        print(f"     판결: {meta['ruling'][:100]}")

    # LawQA 검색
    lq_results = lq_collection.query(query_texts=[query], n_results=2)
    print(f"\n[LawQA 검색 결과]")
    for i, (doc, meta) in enumerate(zip(
        lq_results["documents"][0],
        lq_results["metadatas"][0]
    )):
        print(f"  {i+1}. Q: {meta['question'][:80]}")
        print(f"     A: {meta['answer'][:100]}")


# =============================================
# 메인
# =============================================
if __name__ == "__main__":
    print("RAG DB 구축 시작\n")

    re_count = build_real_estate_collection()
    lq_count = build_lawqa_collection()

    print(f"\n총 저장 완료")
    print(f"  real_estate : {re_count}건")
    print(f"  LawQA       : {lq_count}건")
    print(f"  DB 경로     : {DB_PATH}")

    print("\n검색 테스트 시작...")
    search_test()