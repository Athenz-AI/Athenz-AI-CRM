package ai.athenz.crm.agents;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import tools.jackson.databind.ObjectMapper;

// One persistent, length-framed local subprocess per audio model.
final class AudioWorker {
    private final String script;
    AudioWorker(String script){this.script=script;}

    private Process worker;
    private BufferedReader output;

    synchronized String exchange(byte[] payload) throws Exception {
        if(worker==null||!worker.isAlive()) {
            var builder=new ProcessBuilder(".local/speech-venv/bin/python","-I",script);
            builder.environment().clear();
            builder.environment().put("PATH","/usr/bin:/bin");
            builder.redirectError(ProcessBuilder.Redirect.DISCARD);
            worker=builder.start();
            output=worker.inputReader(StandardCharsets.UTF_8);
        }
        var process=worker;
        var timeout=CompletableFuture.runAsync(process::destroyForcibly,
            CompletableFuture.delayedExecutor(15,TimeUnit.SECONDS));
        try {
            var input=new DataOutputStream(process.getOutputStream());
            input.writeInt(payload.length);
            input.write(payload);
            input.flush();
            String line=output.readLine();
            if(line==null)throw new EOFException();
            return new ObjectMapper().readValue(line,String.class);
        } catch(Exception e) {
            process.destroyForcibly();
            throw e;
        } finally {
            timeout.cancel(false);
        }
    }

    synchronized void close(){ if(worker!=null)worker.destroyForcibly(); }
}
