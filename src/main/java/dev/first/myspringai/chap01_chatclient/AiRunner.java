package dev.first.myspringai.chap01_chatclient;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

/**
 * 슬라이드: docs/ppt/S01_SpringAI_시작.pptx
 * S17·S18 첫 번째 호출 — 애플리케이션 시작 시 ChatClient로 한 번 질문하고 콘솔에 출력
 * S19 ChatClient 체인 — prompt() → user() → call() → content()
 */
@Component
public class AiRunner implements CommandLineRunner {
    private final ChatClient chatClient;

    public AiRunner(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    @Override
    public void run(String... args) throws Exception {
        String answer = chatClient.prompt()
                .user("Spring AI를 한 문장으로 정의해줘")
                .call()
                .content();

        System.out.println(answer);
    }
}