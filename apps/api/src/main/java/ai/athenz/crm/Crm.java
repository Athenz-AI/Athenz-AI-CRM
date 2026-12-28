package ai.athenz.crm;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class Crm {
    public static void main(String[] args) {
        if (args.length == 1 && args[0].equals("--migrate")) {
            ReleaseSettings.migrate();
            return;
        }
        var app = new SpringApplication(Crm.class);
        app.addInitializers(context -> ReleaseSettings.validate(context.getEnvironment()));
        app.run(args);
    }
}
