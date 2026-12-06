package ar.edu.utn.frc.tup.p4.llm.outbox;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** @param notEvaluatedReady verified T07 support for no-evidence results */
@ConfigurationProperties(prefix = "app.llm.evaluation-delivery")
public record TutorEvaluationDeliveryProperties(boolean notEvaluatedReady) {
}
