package com.utn.tpi.roadmap.graph.sync;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Copia de la estructura de Postgres a Neo4j (HT-18, T-18.3, DEC-021).
 *
 * @param batchSize cuántos roadmaps pendientes toma cada pasada del respaldo
 * @param executorQueueCapacity cuántas copias inmediatas esperan en la cola
 */
@Validated
@ConfigurationProperties(prefix = "app.features.graph-sync")
public record GraphSyncProperties(@DefaultValue("20") @Min(1) int batchSize,
                                  @DefaultValue("100") @Min(1) int executorQueueCapacity) {
}
