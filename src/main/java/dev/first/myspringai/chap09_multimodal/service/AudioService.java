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
        log.info("[STT] transcribe - {}", audio.getFilename());

        var options = OpenAiAudioTranscriptionOptions.builder()
                .model(transcriptionModelName)
                .language(LANGUAGE_KO)   // ★ 한국어 명시 → 정확도 개선
                .responseFormat(AudioResponseFormat.TEXT)
                .build();

        return transcriptionModel
                .call(new AudioTranscriptionPrompt(audio, options))
                .getResult()
                .getOutput();
    }

    /** TTS — 텍스트를 음성으로 (MP3 바이트, S9) */
    public byte[] speak(String text) {
        log.info("[TTS] speak - {}자", text.length());
        return speechModel.call(text);
    }
}
