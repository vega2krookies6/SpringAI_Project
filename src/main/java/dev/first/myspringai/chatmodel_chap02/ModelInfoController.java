package dev.first.myspringai.chatmodel_chap01;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 슬라이드: docs/ppt/S02_ChatModel_심화.pptx
 * S5 ChatModel — 모델 계층: 스타터가 자동 구성한 제공자별 구현체(OpenAiChatModel)를 확인
 * (모델명 옵션은 S01_SpringAI_시작 S21 application.yml 참고)
 */
@RestController
@RequestMapping("/api")
public class ModelInfoController {

    private final ChatModel chatModel;

    @Value("${spring.ai.openai.chat.model:기본값 사용}")
    private String modelName;

    public ModelInfoController(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    /**
     * 현재 사용 중인 ChatModel 구현 클래스와 모델명 조회
     * 테스트: GET http://localhost:8080/api/chatmodelinfo
     */
    @GetMapping("/chatmodelinfo")
    public Map<String, String> getModelInfo() {
        if (chatModel instanceof OpenAiChatModel openAiChatModel) {
            modelName = openAiChatModel.getOptions().getModel();
            System.out.println("현재 실제 사용 모델: " + modelName);
        }

        return Map.of(
                "chatModelClass", chatModel.getClass().getName(),
                "modelName", modelName
        );
    }
}