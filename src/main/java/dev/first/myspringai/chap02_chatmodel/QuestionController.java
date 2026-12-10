package dev.first.myspringai.chap02_chatmodel;

import dev.first.myspringai.chap02_chatmodel.models.Answer;
import dev.first.myspringai.chap02_chatmodel.models.Question;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 슬라이드: S02_ChatModel_심화
 * S5·S6 ChatModel 직접 호출을 REST API로 노출 (실제 호출은 QuestionService)
 */
@RestController
@RequestMapping("/api")
public class QuestionController {
    private final QuestionService questionService;

    public QuestionController(QuestionService questionService) {
        this.questionService = questionService;
    }

    /**
     * 질문(JSON)을 받아 Answer(JSON)로 응답 — QuestionService.getAnswer(Question)
     * 테스트: POST http://localhost:8080/api/ask
     *        Content-Type: application/json
     *        Body: {"question": "Spring AI는 무엇인가요?"}
     */
    @PostMapping("/ask")
    public Answer askQuestion(@RequestBody Question question) {
        return questionService.getAnswer(question);
    }

    /**
     * 질문(쿼리 파라미터)을 받아 텍스트로 응답 — QuestionService.getAnswer(String)
     * 콘솔에 ChatModel 구현체 클래스명과 설정된 모델명이 출력된다.
     * 테스트: GET http://localhost:8080/api/ask?question=Spring AI는 무엇인가요?
     */
    @GetMapping("/ask")
    public String askQuestionText(@RequestParam String question) {
        return questionService.getAnswer(question);
    }
}
