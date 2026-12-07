package dev.first.myspringai.chap02_chatmodel_advanced.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 대화 기억(Chat Memory) 설정
 * 슬라이드: docs/ppt/S02_ChatModel_심화.pptx
 * S13 LLM은 Stateless · S14 Advisor · S15 ChatConfig · S17 윈도우 크기 · S20 요청 흐름
 *
 * LLM API는 Stateless라서 매 요청이 완전히 독립적입니다. 직전 질문조차 기억하지 못합니다.
 * ChatGPT가 대화를 기억하는 것처럼 보이는 것도, 앱이 이전 대화를 매번 다시 보내기 때문입니다.
 * 즉 "대화 이력 관리"는 애플리케이션의 책임이며, Spring AI는 이를 두 가지로 표준화합니다.
 *
 *  1) ChatMemory              : 대화 이력을 저장·조회하는 저장소
 *  2) MessageChatMemoryAdvisor : 요청 전에 이력을 프롬프트에 주입하고, 응답 후에 이번 대화를 저장하는 인터셉터
 *
 * 요청 흐름
 *  클라이언트 → Controller → [Advisor: conversationId로 이력 조회·주입] → LLM
 *            ← 응답      ← [Advisor: 이번 질문·답변을 ChatMemory에 저장] ←
 *
 * Advisor는 Servlet Filter · AOP와 같은 "요청/응답 확장점"으로,
 * 이후 RAG(QuestionAnswerAdvisor), 가드레일(SafeGuardAdvisor)에서도 같은 방식으로 재사용됩니다.
 */
@Configuration
public class ChatConfig {

    /** 대화 윈도우 크기: 최근 몇 개의 메시지를 기억할지 (질문·답변 각각 1개로 계산) */
    private static final int MAX_MESSAGES = 10;

    /**
     * S15 — 대화 이력 저장소.
     * MessageWindowChatMemory는 최근 N개 메시지만 유지하는 슬라이딩 윈도우 방식입니다.
     * 기본 저장소는 In-Memory라 애플리케이션 재시작 시 대화가 소실됩니다.
     * (운영에서는 JDBC 등 영속 저장소를 고려 )
     *
     * S17 — 윈도우 크기의 트레이드오프
     *  - 크게(20개 이상) : 긴 대화도 자연스럽지만, 매 요청 토큰 비용·지연이 늘고 컨텍스트 한도를 넘을 수 있음
     *  - 작게(5~10개)    : 비용이 적고 빠르지만, 오래된 문맥은 잊음
     *  → 10 전후로 시작해 서비스 특성에 맞게 조정합니다.
     *
     * 실습: MAX_MESSAGES를 2로 줄이면 오래된 대화를 잊는 순간을 관찰할 수 있습니다.
     */
    @Bean
    public ChatMemory chatMemory() {
        return MessageWindowChatMemory.builder()
                .maxMessages(MAX_MESSAGES)     // 최근 10개 메시지만 유지 (윈도우 = 토큰 비용)
                .build();
    }

    /**
     * S14·S15 — 대화 기억이 붙은 ChatClient.
     * defaultAdvisors로 MessageChatMemoryAdvisor를 등록하면,
     * 이 ChatClient로 나가는 모든 요청에 대화 이력이 자동으로 주입됩니다.
     *
     * 사용자별 대화 분리
     *  - 요청마다 advisors(a -> a.param(ChatMemory.CONVERSATION_ID, id))로 대화 ID를 넘깁니다.
     *  - 같은 ID면 대화가 이어지고, 다른 ID면 새 대화가 됩니다. (MemoryChatService 참고)
     *
     * Bean 이름과 주입
     *  - 메서드 이름인 "memoryChatClient"가 Bean 이름이 됩니다.
     *  - MemoryChatService는 @Qualifier("memoryChatClient")로 이 Bean을 지정해 주입받습니다.
     *  - ChatClient.Builder는 주입할 때마다 새 인스턴스(prototype)이므로,
     *    여기서 Advisor를 등록해도 builder.build()로 직접 만드는 다른 ChatClient에는 영향이 없습니다.
     *
     * 주의: 현재 컨텍스트의 ChatClient Bean은 이것 하나뿐이라,
     *       @Qualifier 없이 ChatClient 타입으로 주입받으면 이 Bean을 받게 됩니다.
     *       그런 요청은 대화 ID 없이 기본 대화로 이력이 쌓이므로, 기억이 필요 없는 곳에서는
     *       ChatClient.Builder를 주입받아 별도 ChatClient를 만드는 것이 안전합니다. (예: MovieService)
     */
    @Bean
    public ChatClient memoryChatClient(ChatClient.Builder builder, ChatMemory chatMemory) {
        return builder
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();
    }
}
