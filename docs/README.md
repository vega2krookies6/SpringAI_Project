# 실습 소스 가이드

강의 장(chapter)별 소스 패키지와 실행 순서를 정리한 문서입니다.
패키지는 `src/main/java/dev/first/myspringai` 아래에 장 번호 순서로 있습니다.

## 1. 장별 문서

| 순서 | 패키지 | 강의 슬라이드 | 주제 | 문서 |
|---|---|---|---|---|
| 1 | `chap01_chatclient` | S01 Spring AI 시작 | ChatClient 첫 호출 · 스트리밍 | [chap01_chatclient.md](chap01_chatclient.md) |
| 2 | `chap02_chatmodel` | S02 ChatModel 심화 (S5·S6) | ChatModel 직접 호출 | [chap02_chatmodel.md](chap02_chatmodel.md) |
| 3 | `chap02_chatmodel_advanced` | S02 ChatModel 심화 (S9~S20) | 구조화 응답 · 대화 기억 · 스트리밍 | [chap02_chatmodel_advanced.md](chap02_chatmodel_advanced.md) |
| 4 | `chap03_prompts` | S03 Prompt Engineering | 프롬프트 품질 · Template · Few-shot · CoT · 인젝션 방어 | [chap03_prompts.md](chap03_prompts.md) |
| 5 | `chap04_rag_basic` | S04 RAG 개념과 Vector Store 기초 | 임베딩 유사도 · 청킹 · 미니 RAG (콘솔 데모) | [chap04_rag_basic.md](chap04_rag_basic.md) |
| 6 | `chap05_rag_pipeline` | S05 RAG 파이프라인 구축 | pgvector 적재 · 검색 검증 · QuestionAnswerAdvisor | [chap05_rag_pipeline.md](chap05_rag_pipeline.md) |
| 7 | `chap06_rag_evaluation` | S06 RAG 품질 개선 – 튜닝과 평가 | 청크·검색 파라미터 튜닝 · 평가 세트 · Before/After 리포트 | [chap06_rag_evaluation.md](chap06_rag_evaluation.md) |
| 8 | `chap07_rag_expert` | S07 RAG 응용 – 추천/판단 시스템 | 구조화 판정 × RAG · 근거 검증 · HITL 라우팅 | [chap07_rag_expert.md](chap07_rag_expert.md) |
| 9 | `chap08_tool_mcp` | S08 Tool Calling과 MCP | @Tool 날씨·주문 조회 · 권한 검증 · MCP 클라이언트 연결 | [chap08_tool_mcp.md](chap08_tool_mcp.md) |
| 10 | `chap09_multimodal` | S09 멀티모달 – 이미지·음성 | 이미지 생성 · Vision 구조화 추출 · STT · TTS | [chap09_multimodal.md](chap09_multimodal.md) |

각 문서에서 슬라이드 번호(예: S10)는 해당 장 슬라이드의 페이지 번호입니다.
소스 코드 주석에도 같은 번호가 적혀 있어 슬라이드와 코드를 맞춰 볼 수 있습니다.

## 2. 실행 전 준비

1. **Java 17 이상**, Spring Boot 4.0.x, Spring AI 2.0.3
2. **OpenAI API Key를 환경 변수로 등록** — 코드나 `application.yml`에 직접 쓰지 않습니다.
   ```powershell
   # Windows (PowerShell) — 현재 창에만 적용
   $env:OPENAI_API_KEY="sk-..."
   ```
   IntelliJ는 Run Configuration > Environment variables에 등록합니다. 등록 후 IDE를 재시작해야 반영됩니다.
3. **Docker Desktop 실행 (chap05부터)** — 앱을 실행하면 루트의 `docker-compose.yml`로 pgvector 컨테이너가 자동으로 뜹니다.
   Docker가 꺼져 있으면 앱이 시작되지 않습니다. DB 없이 chap01~04만 실행하려면 `git checkout chap04-done`
4. **빌드 후 실행**
   ```powershell
   .\mvnw.cmd clean compile
   .\mvnw.cmd spring-boot:run
   ```
5. 앱이 뜨면 각 장 문서의 테스트 URL을 브라우저나 curl로 호출합니다. (기본 포트 8080)

## 3. 공통 주의 사항

- **API 호출에는 비용이 듭니다.** 특히 여러 번 호출하는 실습(예: chap03 `/api/s03/lab/prompt-versions`, chap06 `/api/eval/run`)과 chap09의 이미지 생성 · Vision은 문서의 안내를 먼저 확인하세요.
- **콘솔 실습은 실행 인자를 줄 때만 동작합니다.** 인자 없이 앱을 띄우면 REST API만 열립니다.
  - `chap01_chatclient`의 `AiRunner` → `--airunner`
  - `chap04_rag_basic`의 데모 → `--demo=similarity` / `chunking` / `minirag`
- **MCP(chap08 Part 2)는 기본값이 꺼져 있습니다.** 환경 변수 `MCP_ENABLED=true`와 Node.js가 있어야 켜집니다.
- **실행이 끝나도 앱은 계속 떠 있습니다.** 다시 실행하기 전에 `Ctrl+C`로 종료하세요. 그렇지 않으면 `Port 8080 was already in use` 오류가 납니다.
- **클래스 이름을 바꾼 뒤에는 `clean`을 하세요.** 옛 `.class` 파일이 남아 Bean이 중복 등록될 수 있습니다.
