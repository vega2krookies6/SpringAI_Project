package dev.first.myspringai.chatmodel_chap01;

import dev.first.myspringai.chatmodel_chap01.models.Answer;
import dev.first.myspringai.chatmodel_chap01.models.Question;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 슬라이드: docs/ppt/S02_ChatModel_심화.pptx
 * S5·S6 ChatModel vs ChatClient — ChatModel을 직접 사용하는 방식
 * Prompt를 직접 만들어 call(Prompt)로 호출하고, ChatResponse에서 텍스트를 직접 꺼낸다.
 */
@Service
public class OpenAIService {
    private final ChatModel chatModel;

    @Value("${spring.ai.openai.chat.model:기본값 사용}")
    private String modelName;

    public OpenAIService(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    public Answer getAnswer(Question question) {
        System.out.println("I was called");

        PromptTemplate promptTemplate = new PromptTemplate(question.question());
        Prompt prompt = promptTemplate.create();
        ChatResponse response = chatModel.call(prompt);

        return new Answer(response.getResult().getOutput().getText());
    }

    public String getAnswer(String question) {
        System.out.println("현재 사용하는 ChatModel 구현체: " + chatModel.getClass().getName());
        System.out.println("현재 설정된 OpenAI 모델: " + modelName);

        PromptTemplate promptTemplate = new PromptTemplate(question);
        Prompt prompt = promptTemplate.create();

        ChatResponse response = chatModel.call(prompt);

        return response.getResult().getOutput().getText();
    }
}