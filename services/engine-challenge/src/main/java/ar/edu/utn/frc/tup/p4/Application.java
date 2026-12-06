package ar.edu.utn.frc.tup.p4;

import ar.edu.utn.frc.tup.p4.bootstrap.CommonInfrastructureConfiguration;
import ar.edu.utn.frc.tup.p4.bootstrap.EngineComposition;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Import;

/**
 * Main class.
 */
@SpringBootConfiguration(proxyBeanMethods = false)
@EnableAutoConfiguration
@Import({CommonInfrastructureConfiguration.class, EngineComposition.class})
public class Application {

    /**
     * Main program.
     * @param args application args
     */
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
