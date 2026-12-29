package ai.athenz.crm.agents;

import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

@Component
class SpeechRecognizer {
    private final AudioWorker worker=new AudioWorker("scripts/live-speech.py");
    String recognize(byte[] pcm) throws Exception {return worker.exchange(pcm);}
    @PreDestroy void close(){worker.close();}
}
