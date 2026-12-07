package dev.first.myspringai.chap02_chatmodel_advanced;

import dev.first.myspringai.chap02_chatmodel_advanced.models.Movie;
import dev.first.myspringai.chap02_chatmodel_advanced.models.ReviewAnalysis;
import dev.first.myspringai.chap02_chatmodel_advanced.service.MovieService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * 슬라이드: docs/ppt/S02_ChatModel_심화.pptx
 * S9~S12 구조화 응답 — entity() 매핑과 JSON 실무 함정 (호출 로직은 MovieService)
 */
@RestController
@RequestMapping("/api/movies")
public class MovieController {
    private final MovieService movieService;

    public MovieController(MovieService movieService) {
        this.movieService = movieService;
    }

    /**
     * S10 — entity() 단건 매핑
     * 테스트: GET http://localhost:8080/api/movies/one?title=기생충
     */
    @GetMapping("/one")
    public Movie one(@RequestParam(defaultValue = "기생충") String title) {
        return movieService.findMovie(title);
    }

    /**
     * S11 — List 매핑
     * 테스트: GET http://localhost:8080/api/movies/by-director?director=봉준호&count=3
     */
    @GetMapping("/by-director")
    public List<Movie> byDirector(@RequestParam(defaultValue = "봉준호") String director,
                                  @RequestParam(defaultValue = "3") int count) {
        return movieService.findMoviesByDirector(director, count);
    }

    /**
     * S11 확장(슬라이드 외) — List 매핑 실무형 (개수 검증 · 결과 검증 · 파싱 예외 처리)
     * 테스트: GET http://localhost:8080/api/movies/by-director/advanced?director=봉준호&count=3
     * 오류  : GET http://localhost:8080/api/movies/by-director/advanced?director=봉준호&count=0  → 400
     */
    @GetMapping("/by-director/advanced")
    public List<Movie> byDirectorAdvanced(@RequestParam(defaultValue = "봉준호") String director,
                                          @RequestParam(defaultValue = "3") int count) {
        try {
            return movieService.findMoviesByDirectorAdvanced(director, count);
        } catch (IllegalArgumentException e) {
            // 잘못된 입력값 → 400 Bad Request
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        } catch (IllegalStateException e) {
            // LLM 응답 실패(재시도 후에도 파싱 불가) → 502 Bad Gateway
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, e.getMessage(), e);
        }
    }

    /**
     * S12 함정 — 마크다운 코드펜스로 감싸져 올 수 있음. 여러 번 호출해 관찰하세요.
     * 테스트: GET http://localhost:8080/api/movies/raw-json-trap?title=기생충
     */
    @GetMapping("/raw-json-trap")
    public String rawJsonTrap(@RequestParam(defaultValue = "기생충") String title) {
        return movieService.askRawJsonTrap(title);
    }

    /**
     * S12 대응① — "without markdown tags" 명시 버전
     * 테스트: GET http://localhost:8080/api/movies/raw-json-fixed?title=기생충
     */
    @GetMapping("/raw-json-fixed")
    public String rawJsonFixed(@RequestParam(defaultValue = "기생충") String title) {
        return movieService.askRawJsonFixed(title);
    }

    /**
     * S9 — entity()가 자동 주입하는 포맷 지시문(JSON 스키마) 확인
     * 테스트: GET http://localhost:8080/api/movies/format
     */
    @GetMapping("/format")
    public String format() {
        return movieService.describeFormat();
    }

    /**
     * 슬라이드 외(docs/S04_추가_Jev_타입결정.pdf) — 같은 리뷰를 LLM entity()로 분석
     * 테스트: POST http://localhost:8080/api/movies/review/llm
     *        Content-Type: text/plain
     *        Body: 연출과 배우들의 연기가 훌륭했지만 결말이 조금 아쉬웠다.
     */
    @PostMapping("/review/llm")
    public ReviewAnalysis reviewLlm(@RequestBody String review) {

        return movieService.analyzeReviewWithLlm(review);
    }

}