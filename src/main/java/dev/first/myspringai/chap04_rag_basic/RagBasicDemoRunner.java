package dev.first.myspringai.chap04_rag_basic;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * --demo 인자가 있을 때만 해당 데모를 실행한다.
 *
 * 인자가 없으면 아무것도 하지 않는다 — 다른 장 실습으로 앱을 띄울 때마다
 * 임베딩 API가 호출(비용 발생)되거나 콘솔에 데모 출력이 섞이지 않도록 하기 위함.
 *
 * 실행 예
 *  - Maven   : .\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--demo=chunking"
 *  - IntelliJ: Run Configuration > Program arguments 에 --demo=minirag
 *
 * 실행 순서 (PPT 흐름과 동일 — 재료를 익힌 뒤 마지막에 조립)
 *  1) similarity : S10·S11 임베딩 유사도      → EmbeddingSimilarityDemo
 *  2) chunking   : S12 청킹 비교             → ChunkingDemo (API 호출 없음)
 *  3) minirag    : S8·S9·S16 미니 RAG        → MiniRagDemo
 *
 * 실행 명령 · 관찰 포인트 · 주의 사항은 docs/chap04_rag_basic.md 참고
 */
@Component
public class RagBasicDemoRunner implements ApplicationRunner {

    private final EmbeddingSimilarityDemo embeddingSimilarityDemo;
    private final ChunkingDemo chunkingDemo;
    private final MiniRagDemo miniRagDemo;

    public RagBasicDemoRunner(EmbeddingSimilarityDemo embeddingSimilarityDemo,
                      ChunkingDemo chunkingDemo,
                      MiniRagDemo miniRagDemo) {
        this.embeddingSimilarityDemo = embeddingSimilarityDemo;
        this.chunkingDemo = chunkingDemo;
        this.miniRagDemo = miniRagDemo;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        List<String> demos = args.getOptionValues("demo");
        if (demos == null || demos.isEmpty()) {
            return;   // --demo 인자가 없으면 실행하지 않음
        }
        String demo = demos.get(0);

        System.out.println();
        switch (demo) {
            case "similarity" -> embeddingSimilarityDemo.run();
            case "chunking"   -> chunkingDemo.run();
            case "minirag"    -> miniRagDemo.run();
            default -> {
                System.out.println("알 수 없는 데모: " + demo);
                System.out.println("사용 가능: similarity | chunking | minirag");
            }
        }
        System.out.println();
    }
}
