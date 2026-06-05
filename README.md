# LAI 계약서 분석 (Legal AI)

부동산 임대차 계약서를 촬영하면 온디바이스 AI가 각 조항의 불공정 여부를 실시간으로 분석해주는 Android 앱입니다. **인터넷 연결 없이** 기기 내에서 모든 처리가 완료됩니다.

---

## 주요 기능

| 기능 | 설명 |
|---|---|
| 📷 카메라 촬영 | 다중 페이지 촬영 지원, 가이드 오버레이 제공 |
| 🖼️ 갤러리 불러오기 | 갤러리에서 계약서 이미지 선택 |
| 🔍 한국어 OCR | ML Kit Korean OCR로 계약 조항 자동 인식 |
| 🤖 온디바이스 AI 분석 | llama.cpp 기반 GGUF 모델로 각 조항 분석 |
| 📋 조항 검토 | 분석 전 OCR 결과 확인·편집 가능 |
| 🗺️ 이미지 오버레이 | 분석 결과를 원본 이미지 위에 색상으로 표시 |
| ⚖️ RAG 법령 검색 | TF-IDF 기반 관련 법령·판례 자동 첨부 |
| 📤 결과 공유 | 이미지 또는 텍스트 요약으로 공유 |

### 판단 기준

- **⛔ 부당** — 약관규제법·주택임대차보호법 위반 가능성이 있는 조항
- **⚠️ 주의** — 법적 문제는 없으나 임차인에게 불리한 조항  
- **✅ 유효** — 법적으로 문제없고 양측에 공정한 조항

---

## 기술 스택

| 영역 | 기술 |
|---|---|
| 언어 | Kotlin |
| AI 추론 | llama.cpp (NDK/C++17, arm64-v8a) |
| AI 모델 | GGUF Q4 양자화 모델 (`assets/model_q4.gguf`) |
| OCR | Google ML Kit Korean Text Recognition |
| 카메라 | CameraX |
| 법령·판례 DB | 자체 구축 JSON + TF-IDF RAG |
| UI | RecyclerView, ViewPager2, CameraX PreviewView |
| Min SDK | API 26 (Android 8.0) |
| Target SDK | API 35 (Android 15) |

---

## 프로젝트 구조

```
app/src/main/
├── java/com/example/ai/
│   ├── MainActivity.kt         # 메인 화면 (카메라·결과·오버레이 통합)
│   ├── LlamaWrapper.kt         # llama.cpp JNI 래퍼
│   ├── LegalKnowledgeBase.kt   # 법령·판례 TF-IDF 검색 엔진
│   ├── RiskAnalyzer.kt         # AI 응답 파싱 (판단·분석·근거·수정제안)
│   ├── ClausePagerAdapter.kt   # 분석 결과 RecyclerView 어댑터
│   ├── ArticleEditAdapter.kt   # 조항 편집 RecyclerView 어댑터
│   ├── ContractImageView.kt    # 계약서 이미지 + 분석 결과 오버레이 뷰
│   └── CameraGuideView.kt      # 카메라 촬영 가이드 오버레이 뷰
├── cpp/
│   ├── CMakeLists.txt
│   └── llama_wrapper.cpp       # llama.cpp 연동 네이티브 코드
├── assets/
│   ├── model_q4.gguf           # AI 모델 (git에서 제외됨 — 별도 배포)
│   └── knowledge_base.json     # 법령·판례 데이터베이스
└── res/                        # 레이아웃·드로어블·리소스
```

---

## 빌드 방법

### 사전 요건

- Android Studio Hedgehog 이상
- NDK 25+ (CMake 3.22.1)
- `model_q4.gguf` 파일을 `app/src/main/assets/` 에 배치

> **모델 파일**: GGUF Q4 양자화 모델은 용량 문제로 저장소에 포함되지 않습니다. 별도로 제공되는 모델 파일을 `app/src/main/assets/model_q4.gguf` 경로에 복사한 후 빌드하세요.

### 빌드 & 실행

```bash
git clone https://github.com/Meoro01/AIcapstone.git
cd AIcapstone
# model_q4.gguf를 app/src/main/assets/에 복사
./gradlew assembleDebug
```

또는 Android Studio에서 프로젝트를 열고 **Run** 버튼을 누릅니다.

---

## 사용 방법

1. **촬영** — 카메라 버튼으로 계약서를 촬영하거나 갤러리에서 불러옵니다  
   - 여러 페이지는 반복 촬영 후 한 번에 분석 가능  
2. **조항 검토** — OCR 결과를 확인하고 필요시 수정합니다  
3. **분석 시작** — AI가 각 조항을 순차적으로 분석합니다 (최초 실행 시 모델 로딩 필요)  
4. **결과 확인** — 판단 배지(⛔/⚠️/✅)와 분석 내용, 관련 법령·판례를 확인합니다  
5. **이미지 오버레이** — 원본 이미지에서 각 조항 위치를 색상으로 확인합니다  
6. **공유** — 분석 결과를 이미지 또는 텍스트로 공유합니다

---

## 주요 구현 특이사항

### 온디바이스 AI
llama.cpp를 NDK(C++17)로 컴파일하여 arm64-v8a 기기에서 직접 추론합니다. 외부 서버 통신 없이 완전히 오프라인으로 동작하며, 계약서 내용이 기기 밖으로 유출되지 않습니다.

### 2단 컬럼 OCR 처리
부동산 계약서는 표준 조항과 특약사항이 나란히 배치되는 2단 레이아웃을 사용합니다. OCR 블록의 X좌표 분포에서 가장 큰 간격(≥ 전체 폭의 25%)을 감지하면 2단 문서로 판단하여, 왼쪽 컬럼 → 오른쪽 컬럼 순으로 정렬함으로써 조항 혼입 문제를 해결합니다.

### RAG (Retrieval-Augmented Generation)
`knowledge_base.json`에 수록된 법령·판례를 TF-IDF로 검색하여 관련 조문을 AI 프롬프트에 첨부합니다. 이를 통해 근거가 불분명한 판단을 줄이고 분석 품질을 향상시킵니다.

### 세션 복원
앱이 백그라운드에서 종료되더라도 `onPause` 시점에 현재 화면·조항 텍스트·분석 결과를 SharedPreferences에 저장합니다. 앱 재실행 시 모델 로드 완료 후 자동으로 이전 상태를 복원합니다.

---

## 라이선스

본 프로젝트는 학술/교육 목적의 캡스톤 프로젝트입니다.  
llama.cpp: [MIT License](https://github.com/ggerganov/llama.cpp/blob/master/LICENSE)
