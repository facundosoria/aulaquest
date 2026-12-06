package com.utn.tpi.roadmap.common.web;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pruebas unitarias del catálogo de errores RFC 7807/9457 (#214).
 */
class ErrorCatalogTest {

    /** Claves que solo van a logs o a eventos de Kafka, nunca a una respuesta HTTP. */
    private static final Set<String> NOT_HTTP_KEYS = Set.of(
            "node.challenge-ambiguous", "node.id-hint-mismatch", "node.id-hint-unknown");

    @Test
    void resolvesNodeNotFoundWithNodeIdParam() {
        UUID nodeId = UUID.randomUUID();
        ErrorCatalog.ResolvedError resolved = ErrorCatalog.resolve("node.not-found", new Object[]{nodeId});

        assertThat(resolved.code()).isEqualTo("ROADMAP_NODE_NOT_FOUND");
        assertThat(resolved.params()).containsEntry("nodeId", nodeId);
    }

    @Test
    void resolvesNodeDuplicateNameWithNameParam() {
        ErrorCatalog.ResolvedError resolved = ErrorCatalog.resolve("node.duplicate-name", new Object[]{"Intro"});

        assertThat(resolved.code()).isEqualTo("ROADMAP_NODE_DUPLICATE_NAME");
        assertThat(resolved.params()).containsEntry("name", "Intro");
    }

    @Test
    void resolvesRoadmapNotFoundWithCourseCohortId() {
        UUID courseCohortId = UUID.randomUUID();
        ErrorCatalog.ResolvedError resolved = ErrorCatalog.resolve("roadmap.not-found", new Object[]{courseCohortId});

        assertThat(resolved.code()).isEqualTo("ROADMAP_NOT_FOUND");
        assertThat(resolved.params()).containsEntry("courseCohortId", courseCohortId);
    }

    @Test
    void resolvesDependencyRejectionAsBadGateway() {
        ErrorCatalog.ResolvedError resolved = ErrorCatalog.resolve("inventory.access-rejected", new Object[0]);

        assertThat(resolved.code()).isEqualTo("BAD_GATEWAY");
        assertThat(resolved.params()).containsEntry("dependency", "accounting");
    }

    @Test
    void resolvesServiceUnavailableWithDependencyAndResource() {
        ErrorCatalog.ResolvedError resolved = ErrorCatalog.resolve("courses.catalog-unavailable", new Object[0]);

        assertThat(resolved.code()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(resolved.params()).containsEntry("dependency", "courses");
        assertThat(resolved.params()).containsEntry("resource", "catalog");
    }

    @Test
    void resolvesTechnicalTokenUnavailableAsUsersDependency() {
        ErrorCatalog.ResolvedError resolved =
                ErrorCatalog.resolve("courses.ownership-token-unavailable", new Object[0]);

        assertThat(resolved.code()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(resolved.params()).containsEntry("dependency", "users");
        assertThat(resolved.params()).containsEntry("resource", "technical-token");
    }

    @Test
    void resolvesRankingUnavailable() {
        assertThat(ErrorCatalog.resolve("ranking.unavailable", new Object[0]).code())
                .isEqualTo("ROADMAP_RANKING_UNAVAILABLE");
    }

    @Test
    void resolvesRankingQueryInvalidWithTheOffendingParameterAndValue() {
        ErrorCatalog.ResolvedError resolved =
                ErrorCatalog.resolve("ranking.query-invalid", new Object[]{"sort", "basura"});

        assertThat(resolved.code()).isEqualTo("ROADMAP_RANKING_QUERY_INVALID");
        assertThat(resolved.params()).containsEntry("parameter", "sort").containsEntry("value", "basura");
    }

    @Test
    void resolvesUnknownHistorySortWithTheRejectedProperty() {
        ErrorCatalog.ResolvedError resolved = ErrorCatalog.resolve("xp-history.sort-unknown", "foo");

        assertThat(resolved.code()).isEqualTo("XP_HISTORY_SORT_UNKNOWN");
        assertThat(resolved.params()).containsExactlyEntriesOf(Map.of("order", "foo"));
    }

    @Test
    void resolvesInvalidHistoryRangeWithBothBounds() {
        ErrorCatalog.ResolvedError resolved = ErrorCatalog.resolve("xp-history.range-invalid",
                "2026-10-01T00:00:00Z", "2026-09-01T00:00:00Z");

        assertThat(resolved.code()).isEqualTo("XP_HISTORY_RANGE_INVALID");
        assertThat(resolved.params()).containsEntry("from", "2026-10-01T00:00:00Z")
                .containsEntry("to", "2026-09-01T00:00:00Z");
    }

    @Test
    void unknownKeyFallsBackToInternalError() {
        ErrorCatalog.ResolvedError resolved = ErrorCatalog.resolve("custom.unknown-error", new Object[]{"val1"});

        assertThat(resolved.code()).isEqualTo("INTERNAL_ERROR");
        assertThat(resolved.params()).isEmpty();
    }

    @Test
    void resolvesChallengeNotFoundInRoadmapWithChallengeId() {
        UUID challengeId = UUID.randomUUID();
        ErrorCatalog.ResolvedError resolved =
                ErrorCatalog.resolve("challenge.not-found-in-roadmap", new Object[]{challengeId});

        assertThat(resolved.code()).isEqualTo("ROADMAP_CHALLENGE_NOT_FOUND_IN_ROADMAP");
        assertThat(resolved.params()).containsEntry("challengeId", challengeId);
    }

    @Test
    void resolvesSectionPrerequisiteContainmentWithBothSections() {
        UUID zoneId = UUID.randomUUID();
        UUID parentId = UUID.randomUUID();
        ErrorCatalog.ResolvedError resolved =
                ErrorCatalog.resolve("section.prerequisite-containment", new Object[]{zoneId, parentId});

        assertThat(resolved.code()).isEqualTo("ROADMAP_SECTION_PREREQUISITE_CONTAINMENT");
        assertThat(resolved.params()).containsEntry("sectionId", zoneId).containsEntry("prerequisiteId", parentId);
    }

    @Test
    void resolvesCourseManagedSectionVisibilityConflict() {
        assertThat(ErrorCatalog.resolve("section.visibility-from-courses").code())
                .isEqualTo("ROADMAP_SECTION_VISIBILITY_FROM_COURSES");
    }

    @Test
    void everyMessageKeyIsInTheCatalog() throws IOException {
        Properties messages = new Properties();
        try (InputStream in = new ClassPathResource("messages.properties").getInputStream()) {
            messages.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        List<String> missing = messages.stringPropertyNames().stream()
                .filter(key -> key.startsWith("error."))
                .map(key -> key.substring("error.".length()))
                .filter(key -> !key.startsWith("event.") && !NOT_HTTP_KEYS.contains(key))
                .filter(key -> "INTERNAL_ERROR".equals(ErrorCatalog.resolve(key).code()))
                .sorted()
                .toList();

        assertThat(missing).as("claves de messages.properties sin entrada en ErrorCatalog").isEmpty();
    }
}
