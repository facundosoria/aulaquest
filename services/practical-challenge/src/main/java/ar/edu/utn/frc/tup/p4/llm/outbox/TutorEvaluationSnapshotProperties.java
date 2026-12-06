package ar.edu.utn.frc.tup.p4.llm.outbox;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** @param enabled opt-in after T07 accepts outcome-aware evaluation */
@ConfigurationProperties(prefix = "app.llm.evaluation-snapshot")
public record TutorEvaluationSnapshotProperties(boolean enabled) {
}
