package dev.first.myspringai.chap08_tool_mcp.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * MCP 클라이언트 실습 API
 * 슬라이드: S08_ToolCalling과MCP — S11 MCP 아키텍처 · S12 Spring AI MCP 클라이언트 연결
 *
 * S11 연결 흐름: ① 서버 연결(stdio) → ② 도구 목록 조회(tools/list) → ③ LLM 에 도구 명세 제공
 *               → ④ 호출 요청(tools/call) → ⑤ 결과를 답변에 반영
 * 핵심: 우리가 작성한 도구 코드는 0줄이다. @Tool 은 코드를 쓰지만 MCP 는 설정(application.properties)을 쓴다.
 *
 * ※ 환경 변수 MCP_ENABLED=true 이고 Node.js(npx) 가 설치되어 있어야 동작한다.
 *   MCP 가 꺼져 있으면 ToolCallbackProvider 빈이 없으므로 ObjectProvider 로 선택 주입한다.
 *   MCP 서버가 접근하는 폴더는 프로젝트 루트의 mcp-docs/ 이다.
 *
 * 테스트 URL
 *  GET http://localhost:8080/api/mcp/ask?q=mcp-docs 폴더에 어떤 파일이 있어?
 *  GET http://localhost:8080/api/mcp/ask?q=회의록에서 다음 배포일을 알려줘
 */
@RestController
@RequestMapping("/api/mcp")
public class McpController {

    private static final Logger log = LoggerFactory.getLogger(McpController.class);

    /*
     * 경로를 모르는 질문("회의록에서 ~")에도 도구를 쓰도록 탐색 순서를 알려 준다.
     * 이 지시가 없으면 LLM 이 도구를 호출하지 않고 "파일 경로를 알려 달라"고 되묻는다. (S14 명세가 모호하면 도구가 호출되지 않는다)
     * 도구 이름은 @modelcontextprotocol/server-filesystem 이 제공하는 이름이다.
     */
    private static final String SYSTEM_PROMPT = """
            너는 사용자의 문서 폴더를 다루는 도우미다.
            파일이나 문서에 관한 질문을 받으면 사용자에게 경로를 묻지 말고 도구로 직접 찾아라.
            1. list_allowed_directories 로 접근 가능한 폴더를 확인한다.
            2. list_directory 로 그 폴더의 파일 목록을 본다.
            3. 질문과 관련된 파일을 read_file 로 읽고, 읽은 내용만 근거로 답한다.
            파일에 없는 내용은 추측하지 말고 없다고 답하라.
            파일을 만들거나 수정·이동하는 도구는 사용하지 마라.""";

    private static final String MODE_MCP = "MCP";
    private static final String MSG_EMPTY_QUESTION = "질문(q)이 비어 있습니다.";
    private static final String MSG_MCP_DISABLED =
            "MCP 도구를 찾을 수 없습니다. 환경 변수 MCP_ENABLED=true 와 Node.js(npx) 설치를 확인하고 앱을 다시 시작하세요.";

    private final ChatClient.Builder builder;
    // spring-ai-starter-mcp-client 가 활성화되면 MCP 서버의 도구를 감싼 ToolCallbackProvider 빈이 등록된다
    private final ObjectProvider<ToolCallbackProvider> mcpToolProvider;

    public McpController(ChatClient.Builder builder,
                         ObjectProvider<ToolCallbackProvider> mcpToolProvider) {
        this.builder = builder;
        this.mcpToolProvider = mcpToolProvider;
    }

    /**
     * MCP 서버(filesystem)의 도구로 답변한다
     *
     * 실행 방법
     *  1) 사전 준비: Node.js 설치 (node -v · npx -v 확인), 프로젝트 루트에 mcp-docs 폴더 존재
     *     ※ MCP 서버는 미리 설치 · 실행할 필요 없음 — 앱 시작 시 Spring AI가 npx로 자동 실행
     *  2) MCP를 켜고 앱 실행
     *     Windows PowerShell : $env:MCP_ENABLED="true"; .\mvnw.cmd spring-boot:run
     *     macOS / Linux      : MCP_ENABLED=true ./mvnw spring-boot:run
     *                          (application.properties 의 [macOS / Linux] 블록으로 전환 필요)
     *     IntelliJ           : Run Configuration > Environment variables 에 MCP_ENABLED=true
     *     (폴더를 바꾸려면 MCP_FS_PATH 도 지정 — 기본값 ./mcp-docs)
     *  3) 요청
     *     GET http://localhost:8080/api/mcp/ask?q=mcp-docs 폴더에 어떤 파일이 있어?   ← list 도구
     *     GET http://localhost:8080/api/mcp/ask?q=회의록에서 다음 배포일을 알려줘     ← read_file 도구
     *  4) 확인: 응답 mode, answer / DEBUG 로그 "[MCP 도구] ..." 로 서버가 알려 준 도구 목록
     *     MCP_ENABLED 없이 실행하면 note 에 "MCP 도구를 찾을 수 없습니다" 안내가 나온다
     */
    @GetMapping("/ask")
    public ResponseEntity<Map<String, Object>> ask(@RequestParam(defaultValue = "") String q) {
        if (q.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", MSG_EMPTY_QUESTION));
        }

        ToolCallbackProvider mcpTools = mcpToolProvider.getIfAvailable();
        if (mcpTools == null) {
            return ResponseEntity.ok(Map.of("question", q, "note", MSG_MCP_DISABLED));
        }

        // S11 ② tools/list — MCP 서버가 알려 준 도구 목록 (런타임 도구 발견)
        for (ToolCallback callback : mcpTools.getToolCallbacks()) {
            log.debug("[MCP 도구] {} - {}", callback.getToolDefinition().name(),
                    callback.getToolDefinition().description());
        }

        ChatClient chatClient = builder.clone()
                .defaultSystem(SYSTEM_PROMPT)
                // Spring AI 2.0: defaultTools() 하나로 @Tool 객체 · ToolCallback · ToolCallbackProvider 를 모두 받는다
                // (defaultToolCallbacks() 는 2.0.0 부터 deprecated, 제거 예정)
                .defaultTools(mcpTools)
                .build();
        String answer = chatClient.prompt().user(q).call().content();
        return ResponseEntity.ok(Map.of("mode", MODE_MCP, "question", q, "answer", String.valueOf(answer)));
    }
}
