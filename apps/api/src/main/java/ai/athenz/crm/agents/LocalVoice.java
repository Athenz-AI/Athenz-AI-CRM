package ai.athenz.crm.agents;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Base64;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class LocalVoice {
    private final AudioWorker neural=new AudioWorker("scripts/neural-voice.py");
    @jakarta.annotation.PreDestroy void close(){neural.close();}

    private final Semaphore capacity=new Semaphore(1);

    String synthesize(String text) {
        if (!capacity.tryAcquire()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        try {
            if(Files.isRegularFile(java.nio.file.Path.of(".local/piper/en_US-ljspeech-medium.onnx"))) {
                try {
                    var wav=neural.exchange(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    if(wav.startsWith("UklGR") && wav.length()<4300000)return wav;
                } catch(Exception unavailable) {
                    // Keep the call usable if the optional offline voice is unavailable.
                    neural.close();
                }
            }
            var dir=Files.createTempDirectory("studio-speech-");
            var input=dir.resolve("script.txt");
            var output=dir.resolve("speech.wav");
            try {
                Files.writeString(input,text);
                // No client text in the command line, filter graph, filenames or logs.
                var process=new ProcessBuilder("/usr/bin/ffmpeg","-nostdin","-v","error","-f","lavfi",
                    "-i","flite=textfile=script.txt:voice=slt","-t","90","speech.wav")
                    .directory(dir.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
                try {
                    if(!process.waitFor(12,TimeUnit.SECONDS)||process.exitValue()!=0||
                        Files.size(output)<1000||Files.size(output)>3200000) throw new IOException();
                    return Base64.getEncoder().encodeToString(Files.readAllBytes(output));
                } finally {
                    if(process.isAlive()) process.destroyForcibly();
                }
            } finally {
                Files.deleteIfExists(input);
                Files.deleteIfExists(output);
                Files.deleteIfExists(dir);
            }
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        } catch(IOException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        } finally {
            capacity.release();
        }
    }
}
