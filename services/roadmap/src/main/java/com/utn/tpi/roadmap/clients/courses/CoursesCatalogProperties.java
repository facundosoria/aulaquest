package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.ClientMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * @param baseUrl URL del Gateway; nunca se le pega directo a Courses
 * @param ownershipPath path de pertenencia docente de un usuario en una cohorte
 * @param cacheTtl expiración de la caché de pertenencia
 * @param failureTtl tiempo sin reintentar la pertenencia tras una falla; default 30s
 * @param maxCacheSize tope de entradas en caché
 * @param ownershipTokenAudience servicio destino del token técnico; default {@code course-service}
 * @param ownershipTokenScope scope del token técnico; default {@code course.teaching-membership.read}
 * @param cohortPath ruta M2M de lectura de una cohorte
 * @param cohortTokenScope scope del token técnico; default {@code course.enrollment.read}
 * @param visibilityFallbackPath path M2M del listado de secciones usado cuando el detalle de la
 *        cohorte no está expuesto al token técnico (por ejemplo, una cohorte DRAFT)
 * @param visibilityFallbackTokenScope scope del token técnico del fallback; default {@code course.sections.read}
 * @param aiPolicyPath path de la cohorte que informa {@code ai_enabled} (#332)
 * @param aiPolicyCacheTtl frescura de la política de IA en caché; default 60s
 * @param aiPolicyFailureTtl tiempo sin reintentar la política de IA tras una falla; default 30s
 * @param aiPolicyMaxCacheSize tope de cohortes en la caché de política de IA
 * @param mode {@code http} o {@code stub} (T-03.5)
 * @param timeout espera máxima de conexión y de lectura de ownership y política de IA; default 2s
 */
@Validated
@ConfigurationProperties(prefix = "app.clients.courses")
@SuppressWarnings("PMD.CommentSize")
public record CoursesCatalogProperties(
        @NotBlank String baseUrl,
        String ownershipPath,
        @NotNull Duration cacheTtl,
        @NotNull @DefaultValue("30s") Duration failureTtl,
        @Positive int maxCacheSize,
        String ownershipTokenAudience,
        String ownershipTokenScope,
        String cohortPath,
        String cohortTokenScope,
        String visibilityFallbackPath,
        String visibilityFallbackTokenScope,
        String aiPolicyPath,
        Duration aiPolicyCacheTtl,
        @NotNull @DefaultValue("30s") Duration aiPolicyFailureTtl,
        @Positive int aiPolicyMaxCacheSize,
        @NotNull ClientMode mode,
        @NotNull @DefaultValue("2s") Duration timeout) {

    /** Path M2M de pertenencia docente confirmado para HU-47. */
    public static final String DEFAULT_OWNERSHIP_PATH =
            "/api/course/course-cohorts/{courseCohortId}/teaching-memberships/{userId}";

    /** Audience del token técnico propio para llamar a Courses. */
    public static final String DEFAULT_OWNERSHIP_TOKEN_AUDIENCE = "course-service";

    /** Scope M2M de solo lectura de pertenencia docente en Course. */
    public static final String DEFAULT_OWNERSHIP_TOKEN_SCOPE = "course.teaching-membership.read";

    /** Ruta M2M para validar que Courses tiene una cohorte en la organización pedida. */
    public static final String DEFAULT_COHORT_PATH = "/api/course/course-cohorts/{courseCohortId}";

    /** Path de la cohorte que informa la política de IA (#332). */
    public static final String DEFAULT_AI_POLICY_PATH = "/api/course/course-cohorts/{courseCohortId}";

    /** Scope que Courses acepta para leer la cohorte; Roadmap ya lo tiene en el registro. */
    public static final String DEFAULT_COHORT_TOKEN_SCOPE = "course.enrollment.read";

    /**
     * Listado de secciones usado para confirmar una cohorte cuando el detalle no está
     * expuesto al token técnico. Courses sí lo publica para cohortes DRAFT.
     */
    public static final String DEFAULT_VISIBILITY_FALLBACK_PATH =
            "/api/course/course-cohorts/{courseCohortId}/sections";

    /** Scope M2M del listado de secciones; Roadmap ya lo usa para sincronizar unidades. */
    public static final String DEFAULT_VISIBILITY_FALLBACK_TOKEN_SCOPE = "course.sections.read";

    /** Frescura por defecto de la política de IA. */
    public static final Duration DEFAULT_AI_POLICY_CACHE_TTL = Duration.ofSeconds(60);

    /** Tope por defecto de cohortes en la caché de política de IA. */
    public static final int DEFAULT_AI_POLICY_MAX_CACHE_SIZE = 500;

    /**
     * Valida y establece valores por defecto para las properties de ownership.
     */
    public CoursesCatalogProperties {
        if (ownershipPath == null || ownershipPath.isBlank()) {
            ownershipPath = DEFAULT_OWNERSHIP_PATH;
        }
        if (ownershipTokenAudience == null || ownershipTokenAudience.isBlank()) {
            ownershipTokenAudience = DEFAULT_OWNERSHIP_TOKEN_AUDIENCE;
        }
        if (ownershipTokenScope == null || ownershipTokenScope.isBlank()) {
            ownershipTokenScope = DEFAULT_OWNERSHIP_TOKEN_SCOPE;
        }
        if (cohortPath == null || cohortPath.isBlank()) {
            cohortPath = DEFAULT_COHORT_PATH;
        }
        if (aiPolicyPath == null || aiPolicyPath.isBlank()) {
            aiPolicyPath = DEFAULT_AI_POLICY_PATH;
        }
        if (cohortTokenScope == null || cohortTokenScope.isBlank()) {
            cohortTokenScope = DEFAULT_COHORT_TOKEN_SCOPE;
        }
        if (visibilityFallbackPath == null || visibilityFallbackPath.isBlank()) {
            visibilityFallbackPath = DEFAULT_VISIBILITY_FALLBACK_PATH;
        }
        if (visibilityFallbackTokenScope == null || visibilityFallbackTokenScope.isBlank()) {
            visibilityFallbackTokenScope = DEFAULT_VISIBILITY_FALLBACK_TOKEN_SCOPE;
        }
        if (aiPolicyCacheTtl == null) {
            aiPolicyCacheTtl = DEFAULT_AI_POLICY_CACHE_TTL;
        }
        if (aiPolicyMaxCacheSize <= 0) {
            aiPolicyMaxCacheSize = DEFAULT_AI_POLICY_MAX_CACHE_SIZE;
        }
        if (timeout != null && (timeout.isZero() || timeout.isNegative())) {
            throw new IllegalArgumentException("app.clients.courses.timeout debe ser mayor a 0");
        }
    }
}
