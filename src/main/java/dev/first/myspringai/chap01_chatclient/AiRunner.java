package dev.first.myspringai.chap01_chatclient;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 슬라이드: S01_SpringAI_시작
 * S17·S18 첫 번째 호출 — 애플리케이션 시작 시 ChatClient로 한 번 질문하고 콘솔에 출력
 * S19 ChatClient 체인 — prompt() → user() → call() → content()
 *
 * --airunner 인자가 있을 때만 실행한다.
 * (다른 장 실습으로 앱을 띄울 때마다 LLM이 호출되지 않도록 하기 위함)
 *  - Maven   : .\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--airunner"
 *  - IntelliJ: Run Configuration > Program arguments 에 --airunner
 */
@Component
public class AiRunner implements ApplicationRunner {

    /** 실행 여부를 결정하는 인자 이름 (--airunner) */
    private static final String RUN_OPTION = "airunner";

    private final ChatClient chatClient;

    public AiRunner(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    @Override
    public void run(ApplicationArguments args) {
        // --airunner 인자가 없으면 실행하지 않음
        if (!args.containsOption(RUN_OPTION)) {
            return;
        }

        String answer = chatClient.prompt()
                .user("Spring AI를 한 문장으로 정의해줘")
                .call()
                .content();

        System.out.println(answer);
    }
}
