# 재난문자 긴급도 자동 분류 시스템 (DL_26_01_TEAM10)

재난문자의 긴급도를 5단계(L0~L4)로 자동 분류하는 온디바이스 하이브리드 AI 시스템.

## 구조

- model_training/ : 모델 학습 코드 (KoELECTRA, 키워드 마스킹, 3-Component Loss, OOD 실험)
- app/ : 안드로이드 앱 (Kotlin) - KoELECTRA(ONNX) + KNN-OOD 온디바이스 실행
- backend/ : 서버 (FastAPI, Hugging Face Spaces) - LLM fallback, 번역, 위키

## 분류 체계

긴급도 5단계: 긴급 아님(L0) / 낮음(L1) / 중간(L2) / 높음(L3) / 매우 높음(L4)

## 핵심 기능

- 온디바이스 BERT 분류 (네트워크 불필요)
- KNN 기반 OOD 탐지 (threshold 0.005)
- OOD 케이스 LLM 정밀 재분류
- 긴급도별 알림 차등
- 한/영 다국어 지원

## 모델

- 기반: KoELECTRA, Test Accuracy 99.27%, Macro F1 98.75%
- OOD: KNN (k=20)
- 온디바이스: ONNX float16 변환
