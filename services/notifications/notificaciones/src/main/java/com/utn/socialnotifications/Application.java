package com.utn.socialnotifications;

import com.utn.socialnotifications.config.StartupConfigurationGuard;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Main class.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
@EnableAsync
public class Application {

    /**
     * Main program.
     *
     * @param args application args
     */
    public static void main(final String[] args) {
        SpringApplication application = new SpringApplication(Application.class);
        application.addListeners(new StartupConfigurationGuard());
        application.run(args);
    }
}
