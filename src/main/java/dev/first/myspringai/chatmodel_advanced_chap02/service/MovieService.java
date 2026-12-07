package dev.first.myspringai.chatmodel_chap02.service;

import dev.first.myspringai.chatmodel_chap02.models.Genre;
import dev.first.myspringai.chatmodel_chap02.models.Movie;
import dev.first.myspringai.chatmodel_chap02.models.ReviewAnalysis;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 슬라이드: docs/ppt/S02_ChatModel_심화.pptx
 * S9 String의 한계 · S10 entity() 단건 매핑 · S11 List 매핑 · S12 JSON 실무 함정
 */
@Service
@Slf4j
public class MovieService {
    private final ChatClient chatClient;

    /**
     * 대화 기억이 없는 전용 ChatClient를 생성합니다.
     * ChatClient Bean(memoryChatClient)을 그대로 주입받으면 영화 질의도 기본 대화 이력에 쌓이므로,
     * 자동 구성된 ChatClient.Builder(주입 시마다 새 인스턴스)로 독립된 ChatClient를 만듭니다.
     */
    public MovieService(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    /**
     * S10 — entity() 한 줄 타입 매핑.
     * record를 넘기면 스키마 지시문 삽입 + JSON 파싱까지 자동입니다.
     */
    public Movie findMovie(String title) {
        return chatClient.prompt()
                .user(u -> u.text("영화 '{title}'의 제목, 개봉연도, 감독을 알려줘")
                        .param("title", title))
                .call()
                .entity(Movie.class);
    }

    /**
     * S11 — 컬렉션 매핑. 제네릭은 Type Erasure 때문에
     * ParameterizedTypeReference로 타입 정보를 보존해 전달합니다.
     * (RestClient에서 이미 쓰던 패턴 그대로)
     */
    public List<Movie> findMoviesByDirector(String director, int count) {
        List<Movie> movies = chatClient.prompt()
                .user(u -> u.text("{director} 감독의 대표작 {count}편을 알려줘")
                        .param("director", director)
                        .param("count", String.valueOf(count)))
                .call()
                .entity(new ParameterizedTypeReference<List<Movie>>() {});

        movies.forEach(m -> System.out.println(m.title() + " (" + m.year() + ")"));

        return movies;
    }

    /** advanced 메서드: 요청 가능한 최대 편수 (토큰 비용·응답 지연 상한) */
    private static final int MAX_COUNT = 20;
    /** advanced 메서드: LLM 호출·파싱 최대 시도 횟수 (최초 1회 + 재시도 1회) */
    private static final int MAX_ATTEMPTS = 2;
    /** advanced 메서드: 최초의 상업 영화 상영(1895년) 이전 연도는 비정상 값으로 간주 */
    private static final int MIN_YEAR = 1895;

    /**
     * S11 확장(슬라이드 외) — findMoviesByDirector()의 실무형 버전.
     *  1) 입력 검증 : count가 1~MAX_COUNT 범위인지 확인
     *  2) 예외 처리 : 호출·파싱 실패 시 재시도 후, 그래도 실패하면 의미 있는 예외로 변환
     *  3) 결과 검증 : 형식은 맞아도 내용이 비정상인 항목(빈 제목, 잘못된 연도)을 제외
     *  4) 개수 검증 : 부족하면 경고 로그, 초과하면 요청한 개수만큼 자름
     *  5) 로깅     : System.out 대신 log 사용
     *
     * @param director 감독 이름
     * @param count    요청 편수 (1~MAX_COUNT)
     * @return 검증을 통과한 영화 목록 (최대 count편)
     * @throws IllegalArgumentException count가 허용 범위를 벗어난 경우
     * @throws IllegalStateException    재시도 후에도 응답을 받지 못하거나 파싱에 실패한 경우
     */
    public List<Movie> findMoviesByDirectorAdvanced(String director, int count) {
        // 1) 입력 검증 — 외부 입력값은 LLM에 보내기 전에 막는다
        if (count < 1 || count > MAX_COUNT) {
            throw new IllegalArgumentException("count는 1~" + MAX_COUNT + " 사이여야 합니다: " + count);
        }

        // 2) 호출 + 파싱 (실패 시 재시도)
        List<Movie> movies = requestMoviesWithRetry(director, count);

        // 3) 결과 검증 — 비정상 항목 제외
        int maxYear = java.time.Year.now().getValue() + 1; // 개봉 예정작 1년까지 허용
        List<Movie> valid = movies.stream()
                .filter(m -> m != null
                        && m.title() != null && !m.title().isBlank()
                        && m.year() >= MIN_YEAR && m.year() <= maxYear)
                .toList();
        if (valid.size() < movies.size()) {
            log.warn("비정상 항목 {}건 제외 (원본 {}건)", movies.size() - valid.size(), movies.size());
        }

        // 4) 개수 검증 — 부족하면 경고, 초과하면 자르기
        if (valid.size() < count) {
            log.warn("요청 {}편, 유효 응답 {}편 — 감독: {}", count, valid.size(), director);
        } else if (valid.size() > count) {
            log.info("요청 {}편보다 많은 {}편 응답 — {}편으로 자름", count, valid.size(), count);
        }
        List<Movie> result = valid.stream().limit(count).toList();

        // 5) 로깅
        result.forEach(m -> log.info("{} ({}) - {}", m.title(), m.year(), m.director()));
        return result;
    }

    /**
     * LLM 호출과 entity() 파싱을 최대 MAX_ATTEMPTS회 시도합니다.
     * entity()는 응답이 스키마에 맞지 않으면 RuntimeException을 던지므로 이를 잡아 재시도합니다.
     * TODO: 인증 오류(401)처럼 재시도해도 소용없는 예외는 구분해서 즉시 실패시키도록 개선
     */
    private List<Movie> requestMoviesWithRetry(String director, int count) {
        RuntimeException lastError = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                List<Movie> movies = chatClient.prompt()
                        .user(u -> u.text("{director} 감독의 대표작 {count}편을 알려줘")
                                .param("director", director)
                                .param("count", String.valueOf(count)))
                        .call()
                        .entity(new ParameterizedTypeReference<List<Movie>>() {});
                if (movies != null) {
                    return movies;
                }
                log.warn("[{}/{}] 응답이 비어 있음 — 감독: {}", attempt, MAX_ATTEMPTS, director);
            } catch (RuntimeException e) {
                lastError = e;
                log.warn("[{}/{}] 호출 또는 파싱 실패 — 감독: {}, 원인: {}",
                        attempt, MAX_ATTEMPTS, director, e.getMessage());
            }
        }
        throw new IllegalStateException(
                "영화 목록을 가져오지 못했습니다 (" + MAX_ATTEMPTS + "회 시도) — 감독: " + director, lastError);
    }

    /**
     * S12 함정 — 문자열로 JSON을 직접 요청하는 방식.
     * 모델이 ```json ... ``` 코드펜스로 감싸 반환하는 경우가 있어
     * 그대로 Jackson 파싱을 시도하면 깨집니다. → 응답 원문을 눈으로 확인하세요.
     * compact(한 줄 압축)
     */
    public String askRawJsonTrap(String title) {
        String raw = chatClient.prompt()
                .user(u -> u.text("영화 '{title}'의 정보를 title, year, director 필드를 가진 JSON으로 알려줘")
                        .param("title", title))
                .call()
                .content();

        log.info("TRAP RAW >>>\n{}", raw);

        return raw;
    }

    /**
     * S12 대응① — 프롬프트에 마크다운 금지를 명시하는 방식.
     * (대응②는 애초에 entity()를 사용하는 것 — findMovie 메서드)
     * pretty-print(사람이 읽기 좋은 여러 줄 형식)
     */
    public String askRawJsonFixed(String title) {
        String raw = chatClient.prompt()
                .user(u -> u.text("""
                            영화 '{title}'의 정보를 title, year, director 필드를 가진 JSON으로 알려줘.
                            Respond in JSON format without markdown tags.
                            """)
                        .param("title", title))
                .call()
                .content();

        log.info("FIXED RAW >>>\n{}", raw);

        return raw;
    }

    /**
     * S9 강의 노트용 — entity()가 프롬프트 뒤에 자동으로 붙이는
     * 포맷 지시문(JSON 스키마)을 문자열로 반환합니다.
     * "마법이 아니라 자동화"임을 보여줄 때 사용하세요.
     */
    public String describeFormat() {
        return new BeanOutputConverter<>(Movie.class).getFormat();
    }

    /**
     * 슬라이드 외(docs/S04_추가_Jev_타입결정.pdf) — S12 대응②와 비교.
     * LLM + entity() — 스키마를 "부탁"하는 방식.
     * 대부분 잘 되지만 enum에 없는 값이 오면 파싱 예외가 날 수 있습니다.
     */
    public ReviewAnalysis analyzeReviewWithLlm(String review) {
        return chatClient.prompt()
                .user(u -> u.text("""
                    다음 영화 리뷰를 분석해줘.
                    sentiment는 0(매우 부정)~4(매우 긍정), confidence는 null로 둬.
                    리뷰: {review}
                    """).param("review", review))
                .call()
                .entity(ReviewAnalysis.class);
    }


}