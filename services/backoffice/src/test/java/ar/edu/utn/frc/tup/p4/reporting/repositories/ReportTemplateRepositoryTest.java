package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.entities.ReportTemplate;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the mapping of the saved report templates (US-15): the definition is
 * kept as a JSON document and every query is bound to one organization and owner.
 */
@Tag("integration")
@DataJpaTest
class ReportTemplateRepositoryTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private static final OffsetDateTime LONG_AGO = OffsetDateTime.parse("2020-01-01T00:00:00Z");

    @Autowired
    private ReportTemplateRepository repository;

    @Autowired
    private EntityManager entityManager;

    private static ReportTemplate template(String ownerId, String name, boolean favorite) {
        ReportTemplate template = new ReportTemplate();
        template.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        template.setOwnerId(ownerId);
        template.setName(name);
        template.setCourseId("C-1");
        template.setConfig(OBJECT_MAPPER.createObjectNode().put("marker", name));
        template.setFavorite(favorite);
        return template;
    }

    @Test
    @DisplayName("A saved template gets an id and keeps its JSON definition after a reload")
    void saveAndFlush_template_roundTripsTheJsonDefinition() {
        // GIVEN
        ObjectNode config = OBJECT_MAPPER.createObjectNode();
        config.putArray("metrics").add("APPROVAL_RATE").add("ACTIVE_STUDENTS");
        config.put("from", "2026-09-01");
        ReportTemplate template = template("owner-1", "Weekly", false);
        template.setConfig(config);

        // WHEN
        ReportTemplate saved = repository.saveAndFlush(template);
        entityManager.clear();
        ReportTemplate reloaded = repository.findById(saved.getId()).orElseThrow();

        // THEN
        assertNotNull(saved.getId());
        JsonNode reloadedConfig = reloaded.getConfig();
        assertEquals("APPROVAL_RATE", reloadedConfig.get("metrics").get(0).asText());
        assertEquals("ACTIVE_STUDENTS", reloadedConfig.get("metrics").get(1).asText());
        assertEquals("2026-09-01", reloadedConfig.get("from").asText());
        assertEquals("owner-1", reloaded.getOwnerId());
        assertEquals("C-1", reloaded.getCourseId());
        assertFalse(reloaded.isFavorite());
    }

    @Test
    @DisplayName("A new template is stamped with the same instant for its creation and its last change")
    void saveAndFlush_newTemplate_stampsCreationAndLastChange() {
        // GIVEN
        ReportTemplate template = template("owner-1", "Stamped", false);

        // WHEN
        ReportTemplate saved = repository.saveAndFlush(template);

        // THEN
        assertNotNull(saved.getCreatedAt());
        assertEquals(saved.getCreatedAt(), saved.getUpdatedAt());
    }

    @Test
    @DisplayName("A change moves the last change forward and never touches the creation")
    void saveAndFlush_changedTemplate_movesTheLastChangeAndKeepsTheCreation() {
        // GIVEN: a stored template whose last change is far in the past
        ReportTemplate saved = repository.saveAndFlush(template("owner-1", "Before", false));
        entityManager.clear();
        ReportTemplate stored = repository.findById(saved.getId()).orElseThrow();
        OffsetDateTime created = stored.getCreatedAt();
        stored.setUpdatedAt(LONG_AGO);
        stored.setName("After");

        // WHEN
        repository.saveAndFlush(stored);
        entityManager.clear();
        ReportTemplate reloaded = repository.findById(saved.getId()).orElseThrow();

        // THEN
        assertTrue(reloaded.getUpdatedAt().isAfter(LONG_AGO));
        assertEquals(created, reloaded.getCreatedAt());
    }

    @Test
    @DisplayName("A template of the platform keeps a null course")
    void saveAndFlush_platformTemplate_keepsANullCourse() {
        // GIVEN
        ReportTemplate template = template("owner-1", "Platform", false);
        template.setCourseId(null);

        // WHEN
        ReportTemplate saved = repository.saveAndFlush(template);
        entityManager.clear();

        // THEN
        assertNull(repository.findById(saved.getId()).orElseThrow().getCourseId());
    }

    @Test
    @DisplayName("The list of an owner has only their templates, favorites first and then by name")
    void findByOwnerId_severalOwners_returnsOnlyTheirsFavoritesFirstThenByName() {
        // GIVEN
        repository.saveAndFlush(template("owner-1", "Zeta", false));
        repository.saveAndFlush(template("owner-1", "Alfa", false));
        repository.saveAndFlush(template("owner-1", "Media", true));
        repository.saveAndFlush(template("owner-2", "Ajena", true));

        // WHEN
        List<ReportTemplate> templates = repository.findByOrganizationIdAndOwnerIdOrderByFavoriteDescNameAscIdAsc(
                TestOrganizations.ORGANIZATION_ID, "owner-1");

        // THEN
        assertEquals(List.of("Media", "Alfa", "Zeta"), templates.stream().map(ReportTemplate::getName).toList());
    }

    @Test
    @DisplayName("An owner finds their template by id within the same organization")
    void findByIdAndOrganizationIdAndOwnerId_ownTemplate_isFound() {
        // GIVEN
        ReportTemplate saved = repository.saveAndFlush(template("owner-1", "Mine", false));

        // WHEN
        Optional<ReportTemplate> found = repository.findByIdAndOrganizationIdAndOwnerId(
                saved.getId(), TestOrganizations.ORGANIZATION_ID, "owner-1");

        // THEN
        assertTrue(found.isPresent());
    }

    @Test
    @DisplayName("The template of another owner is not found by id")
    void findByIdAndOrganizationIdAndOwnerId_otherOwner_isNotFound() {
        // GIVEN
        ReportTemplate saved = repository.saveAndFlush(template("owner-1", "Mine", false));

        // WHEN
        Optional<ReportTemplate> found = repository.findByIdAndOrganizationIdAndOwnerId(
                saved.getId(), TestOrganizations.ORGANIZATION_ID, "owner-2");

        // THEN
        assertTrue(found.isEmpty());
    }

    @Test
    @DisplayName("A template in another organization is not found even when the owner matches")
    void findByIdAndOrganizationIdAndOwnerId_foreignOrganization_isNotFound() {
        // GIVEN
        ReportTemplate saved = repository.saveAndFlush(template("owner-1", "Mine", false));
        UUID otherOrganizationId = UUID.fromString("00000000-0000-4000-8000-000000000002");

        // WHEN
        Optional<ReportTemplate> found = repository.findByIdAndOrganizationIdAndOwnerId(
                saved.getId(), otherOrganizationId, "owner-1");

        // THEN
        assertTrue(found.isEmpty());
    }
}
