package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * HU91 (#10479): enciende el programador de tareas para el barrido que pide las sugerencias al Tema 07.
 * Va aparte de los otros barridos porque cada uno se apaga por su cuenta: sin el Tema 07 se puede
 * apagar este sin dejar de vencer correcciones ni de publicar eventos.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.correction.suggestion.sweep-enabled", havingValue = "true")
public class CorrectionSuggestionConfig {
}
