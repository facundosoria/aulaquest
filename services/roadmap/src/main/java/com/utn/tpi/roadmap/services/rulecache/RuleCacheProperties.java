package com.utn.tpi.roadmap.services.rulecache;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Caché de reglas por roadmap para el gate (HT-18, T-18.4).
 *
 * @param ttl vida máxima de una foto, por si se pierde una invalidación
 * @param maxRoadmaps cuántos roadmaps guarda como mucho
 */
@Validated
@ConfigurationProperties(prefix = "app.features.rule-cache")
public record RuleCacheProperties(@DefaultValue("PT5M") Duration ttl,
                                  @DefaultValue("500") @Min(1) int maxRoadmaps) {
}
