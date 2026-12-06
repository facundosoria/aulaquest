package com.utn.tpi.roadmap.services.dashboard;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** Configuración de muestra mínima de los dashboards agregados.
 * @param minSample mínimo de matrículas para publicar estadísticas derivadas
 */
@ConfigurationProperties(prefix = "app.dashboards")
@Validated
public record DashboardProperties(@DefaultValue("5") @Min(1) int minSample) { }
