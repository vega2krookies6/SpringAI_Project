package dev.first.myspringai.chap03_prompts.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import dev.first.myspringai.chap03_prompts.dto.TokenUsage;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Component;

/**
 * 모든 실습이 공통으로 쓰는 호출 유틸.
 * 호출마다 토큰 사용량을 로그로 남긴다 — S16의 "시스템 프롬프트 길이 = 고정비"를 수치로 확인하기 위함.
 */
@Component
public class PromptCaller {

    private static final Logger log = LoggerFactory.getLogger(PromptCaller.class);

    private final ChatClient chatClient;

    public PromptCaller(ChatClient.Builder builder) {
        // defaultSystem을 지정하지 않는다 — 시스템 프롬프트의 유무·내용 차이가 이 섹션의 실습 대상이기 때문.
        this.chatClient = builder.build();
    }

    public ChatClient client() {
        return chatClient;
    }

    /** user 채널만 사용 */
    public String user(String userText) {
        return text(chatClient.prompt().user(userText).call().chatResponse());
    }

    /** system + user — S6의 역할 분리 */
    public String systemAndUser(String systemText, String userText) {
        return text(chatClient.prompt().system(systemText)
                .user(userText).call().chatResponse());
    }

    /** 토큰 수(입력 · 출력 · 합계)까지 필요한 경우 */
    public Result userWithTokens(String userText) {
        ChatResponse response = chatClient.prompt().user(userText).call().chatResponse();
        return new Result(text(response), tokens(response));
    }

    public Result systemAndUserWithTokens(String systemText, String userText) {
        ChatResponse response = chatClient.prompt()
                .system(systemText).user(userText).call().chatResponse();
        return new Result(text(response), tokens(response));
    }

    /*
     * ChatReponse는 텍스트 외에 토큰사용량, 정상종료 여부, 메타데이터 등의 정보도 표시
     */
    private String text(ChatResponse response) {
        var usage = response.getMetadata().getUsage();
        log.debug("model={} tokens(prompt/completion/total)={}/{}/{}",
                response.getMetadata().getModel(),
                usage.getPromptTokens(), usage.getCompletionTokens(), usage.getTotalTokens());
        return response.getResult().getOutput().getText();
    }

    /** 응답 메타데이터에서 입력 · 출력 · 합계 토큰 수를 꺼낸다 */
    private TokenUsage tokens(ChatResponse response) {
        var usage = response.getMetadata().getUsage();
        return new TokenUsage(usage.getPromptTokens(), usage.getCompletionTokens(), usage.getTotalTokens());
    }

    /** 응답 텍스트 + 토큰 사용량 */
    public record Result(String answer, TokenUsage tokens) {
    }
}