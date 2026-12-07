package dev.first.myspringai.chatmodel_chap01;

import dev.first.myspringai.chatmodel_chap01.models.Answer;
import dev.first.myspringai.chatmodel_chap01.models.Question;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 슬라이드: docs/ppt/S02_ChatModel_심화.pptx
 * S5·S6 ChatModel 직접 호출을 REST API로 노출 (실제 호출은 OpenAIService)
 */
@RestController
@RequestMapping("/api")
public class QuestionController {
    private final OpenAIService openAIService;

    public QuestionController(OpenAIService openAIService) {
        this.openAIService = openAIService;
    }

    /**
     * 질문(JSON)을 받아 Answer로 응답
     * 테스트: POST http://localhost:8080/api/ask
     *        Content-Type: application/json
     *        Body: {"question": "Spring AI는 무엇인가요?"}
     */
    @PostMapping("/ask")
    public Answer askQuestion(@RequestBody Question question) {
        return openAIService.getAnswer(question);
    }
}