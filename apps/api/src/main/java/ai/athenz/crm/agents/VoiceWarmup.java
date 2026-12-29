package ai.athenz.crm.agents;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Use synthetic inputs only, once per local server start. */
@Component
@Profile("local")
@ConditionalOnProperty(name="crm.agents.enabled",havingValue="true")
class VoiceWarmup {
    private final SpeechRecognizer recognizer;
    private final LocalModel model;
    private final LocalVoice voice;

    VoiceWarmup(SpeechRecognizer recognizer,LocalModel model,LocalVoice voice) {
        this.recognizer=recognizer;
        this.model=model;
        this.voice=voice;
    }

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        if(!Files.isRegularFile(Path.of(".local/piper/en_US-ljspeech-medium.onnx.json")))return;
        Thread.startVirtualThread(()->{
            try {
                recognizer.recognize(new byte[8000]);
                voice.synthesize("Hi there.");
                model.reply("Return a JSON draft containing just the word Hello.", Map.of());
            } catch(Exception ignored) {
                // Optional warmup must never block startup. Normal calls retry on demand.
            }
        });
    }
}
