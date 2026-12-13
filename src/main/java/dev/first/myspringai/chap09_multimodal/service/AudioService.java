package dev.first.myspringai.chap09_multimodal.service;

import com.openai.models.audio.AudioResponseFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.audio.transcription.AudioTranscriptionPrompt;
import org.springframework.ai.openai.OpenAiAudioSpeechModel;
import org.springframework.ai.openai.OpenAiAudioTranscriptionModel;
import org.springframework.ai.openai.OpenAiAudioTranscriptionOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

/**
 * STT / TTS
 * 슬라이드: S09_멀티모달_이미지음성 — S8 STT (Whisper) · S9 TTS
 *
 * STT 핵심: language 를 "ko" 로 명시하면 한국어 인식률이 눈에 띄게 개선된다.
 *          텍스트가 되는 순간, 앞에서 배운 RAG·구조화 판정이 모두 적용된다. (S10 콜센터 파이프라인)
 * 모델·음색은 application.properties 의 spring.ai.openai.audio.* 를 따른다.
 */
@Service
public class AudioService {

    private static final Logger log = LoggerFactory.getLogger(AudioService.class);

    /** STT 인식 언어 (ISO-639-1) */
    private static final String LANGUAGE_KO = "ko";

    private final OpenAiAudioTranscriptionModel transcriptionModel;
    private final OpenAiAudioSpeechModel speechModel;
    private final String transcriptionModelName;

    /**
     * @param transcriptionModelName application.properties 의 spring.ai.openai.audio.transcription.model
     *        ※ 호출 옵션을 builder() 로 만들면 모델 기본값(whisper-1)이 채워져 설정 파일 값을 덮어쓰므로 직접 넣는다. (Spring AI 2.0.3)
     */
    public AudioService(OpenAiAudioTranscriptionModel transcriptionModel,
                        OpenAiAudioSpeechModel speechModel,
                        @Value("${spring.ai.openai.audio.transcription.model:whisper-1}") String transcriptionModelName) {
        this.transcriptionModel = transcriptionModel;
        this.speechModel = speechModel;
        this.transcriptionModelName = transcriptionModelName;
    }

    /** STT — 음성을 텍스트로 (S8) */
    public String transcribe(Resource audio) {
        log.info("[STT] transcribe - {}", audio.getFilename());   // 업로드된 원래 파일명

        // ① 호출 옵션 — 이번 요청에만 적용되는 설정
        var options = OpenAiAudioTranscriptionOptions.builder()
                .model(transcriptionModelName)              // whisper-1 (설정 파일 값을 직접 넣음 — 생성자 주석 참고)
                .language(LANGUAGE_KO)   // ★ 한국어 명시 → 정확도 개선 (자동 감지보다 정확)
                .responseFormat(AudioResponseFormat.TEXT)   // 응답을 JSON이 아닌 순수 텍스트로
                .build();

        // ② 음성 + 옵션을 Prompt로 묶어 호출 — ChatModel.call(Prompt)과 같은 모양 (S4 통일된 추상화)
        return transcriptionModel
                .call(new AudioTranscriptionPrompt(audio, options))
                .getResult()     // 결과 1건
                .getOutput();    // 인식된 텍스트
    }

    /** TTS — 텍스트를 음성으로 (MP3 바이트, S9) */
    public byte[] speak(String text) {
        log.info("[TTS] speak - {}자", text.length());   // 글자 수 = 비용 지표 (TTS는 입력 글자 수로 과금)
        // 모델 · 음색 · 형식(mp3)은 application.properties 의 spring.ai.openai.audio.speech.* 를 따른다
        // 반환값은 mp3 파일 내용 그대로의 byte[] → 컨트롤러가 파일 다운로드로 내려준다
        return speechModel.call(text);
    }
}
