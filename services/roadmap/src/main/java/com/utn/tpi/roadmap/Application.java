package com.utn.tpi.roadmap;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Microservicio Roadmap (Tema 10).
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class Application {

    /**
     * Punto de entrada.
     * @param args argumentos de la aplicación
     */
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
