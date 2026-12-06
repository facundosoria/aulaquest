package com.utn.socialnotifications.notifications.templates.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.model.VariableType;
import com.utn.socialnotifications.support.PostgresIntegrationTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * G02-T02 acceptance against a real PostgreSQL: Flyway migration up/down/up, version history,
 * single approved template per event type, and full round-trip of the domain model.
 * Runs on the shared Testcontainers PostgreSQL of {@link PostgresIntegrationTest}.
 */
class NotificationTemplateRepositoryIntegrationTest extends PostgresIntegrationTest {

    private static final Instant MOMENT = Instant.parse("2026-09-21T15:30:00Z");
    private static final String EVENT = "DESAFIO_RECORDATORIO_24H";
    private static final String TABLE = "notification_templates";

    @Autowired
    private NotificationTemplateRepository repository;

    @Autowired
    private NotificationTemplateJpaRepository jpaRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Flyway flyway;

    @BeforeEach
    void cleanTable() {
        jpaRepository.deleteAll();
    }

    private static NotificationTemplate.Builder draft(final String templateId, final int version) {
        return NotificationTemplate.builder()
                .templateId(templateId)
                .eventType(EVENT)
                .titleTemplate("Tu desafío vence pronto")
                .bodyTemplate("Hola {{nombre_usuario}}, {{titulo_curso}} vence el {{fecha_limite}}")
                .requiredVariables(List.of("nombre_usuario", "fecha_limite"))
                .fallbackValues(Map.of("titulo_curso", "tu curso"))
                .variableTypes(Map.of("fecha_limite", VariableType.DATE))
                .version(version)
                .status(TemplateStatus.BORRADOR)
                .updatedByAdminId("admin-7")
                .updatedAt(MOMENT);
    }

    // ---- migration ----

    @Test
    void migrationV7IsAppliedWithPrimaryKeyAndPartialUniqueIndex() {
        Integer applied = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version = '7' and success", Integer.class);
        assertEquals(1, applied);
        assertTrue(tableExists());
        String indexDef = jdbc.queryForObject(
                "select indexdef from pg_indexes where indexname = 'ux_notification_templates_approved_event'",
                String.class);
        assertTrue(indexDef.contains("UNIQUE"), indexDef);
        assertTrue(indexDef.contains("WHERE"), indexDef);
        Integer pkColumns = jdbc.queryForObject(
                "select count(*) from information_schema.key_column_usage "
                        + "where table_name = ? and constraint_name = 'pk_notification_templates'",
                Integer.class, TABLE);
        assertEquals(2, pkColumns);
    }

    @Test
    void migrationCanBeRolledBackAndReappliedOnEmptyAndPopulatedDatabase() throws IOException {
        // down on empty, up again
        rollbackV7();
        assertFalse(tableExists());
        reapplyV7();
        assertTrue(tableExists());

        // populate, down, up: schema comes back clean
        repository.save(draft("TPL_A", 1).build());
        repository.save(draft("TPL_B", 1).build());
        assertEquals(2, jpaRepository.count());
        rollbackV7();
        assertFalse(tableExists());
        reapplyV7();
        assertTrue(tableExists());
        assertEquals(0, jpaRepository.count());
    }

    // ---- repository ----

    @Test
    void saveAndFindByIdRoundTripsAllFields() {
        NotificationTemplate original = draft("TPL_ROUNDTRIP", 1).build();
        NotificationTemplate saved = repository.save(original);
        Optional<NotificationTemplate> read = repository.findById("TPL_ROUNDTRIP", 1);
        assertTrue(read.isPresent());
        assertEquals(original, saved);
        assertEquals(original, read.get());
        assertEquals(VariableType.DATE, read.get().typeOf("fecha_limite"));
    }

    @Test
    void twoVersionsOfTheSameTemplateCoexistAndAreListedInOrder() {
        NotificationTemplate v1 = repository.save(draft("TPL_VERSIONED", 1).build()).approve("admin-1", MOMENT);
        repository.save(v1);
        NotificationTemplate v2 = v1.createVersion(
                "Título nuevo", "Cuerpo nuevo {{nombre_usuario}}", List.of("nombre_usuario"), Map.of(),
                "admin-2", MOMENT.plusSeconds(60));
        repository.save(v2);

        List<NotificationTemplate> versions = repository.listVersions("TPL_VERSIONED");
        assertEquals(List.of(1, 2), versions.stream().map(NotificationTemplate::getVersion).toList());
        assertEquals(TemplateStatus.APROBADA, versions.get(0).getStatus());
        assertEquals(TemplateStatus.BORRADOR, versions.get(1).getStatus());
        assertEquals("Tu desafío vence pronto", versions.get(0).getTitleTemplate());
        assertEquals("Título nuevo", versions.get(1).getTitleTemplate());
    }

    @Test
    void savingSameVersionAgainUpdatesInsteadOfDuplicating() {
        NotificationTemplate v1 = repository.save(draft("TPL_UPDATE", 1).build());
        repository.save(v1.approve("admin-9", MOMENT.plusSeconds(5)));
        assertEquals(1, repository.listVersions("TPL_UPDATE").size());
        assertEquals(TemplateStatus.APROBADA, repository.findById("TPL_UPDATE", 1).get().getStatus());
        assertEquals("admin-9", repository.findById("TPL_UPDATE", 1).get().getUpdatedByAdminId());
    }

    @Test
    void findApprovedByEventTypeReturnsOnlyTheApprovedVersion() {
        repository.save(draft("TPL_APPROVED", 1).status(TemplateStatus.APROBADA).build());
        repository.save(draft("TPL_APPROVED", 2).build()); // draft of the same event type
        repository.save(draft("TPL_OLD", 1).status(TemplateStatus.DEPRECADA).build());

        Optional<NotificationTemplate> approved = repository.findApprovedByEventType(EVENT);
        assertTrue(approved.isPresent());
        assertEquals("TPL_APPROVED", approved.get().getTemplateId());
        assertEquals(1, approved.get().getVersion());
        assertTrue(repository.findApprovedByEventType("EVENTO_INEXISTENTE").isEmpty());
    }

    @Test
    void findAllApprovedReturnsOnlyTheApprovedRows() {
        repository.save(draft("TPL_APPROVED", 1).status(TemplateStatus.APROBADA).build());
        repository.save(draft("TPL_DRAFT", 1).status(TemplateStatus.BORRADOR).build());
        repository.save(draft("TPL_OLD", 1).status(TemplateStatus.DEPRECADA).build());

        List<NotificationTemplate> approved = repository.findAllApproved();

        assertEquals(1, approved.size());
        assertEquals("TPL_APPROVED", approved.get(0).getTemplateId());
    }

    @Test
    void databaseRejectsASecondApprovedTemplateForTheSameEventType() {
        repository.save(draft("TPL_FIRST", 1).status(TemplateStatus.APROBADA).build());
        NotificationTemplate second = draft("TPL_SECOND", 1).status(TemplateStatus.APROBADA).build();
        assertThrows(DataIntegrityViolationException.class, () -> repository.save(second));
    }

    @Test
    void unknownTemplateHasNoVersions() {
        assertTrue(repository.listVersions("TPL_NOPE").isEmpty());
        assertTrue(repository.findById("TPL_NOPE", 1).isEmpty());
    }

    // ---- helpers ----

    private boolean tableExists() {
        Integer count = jdbc.queryForObject(
                "select count(*) from information_schema.tables where table_name = ?", Integer.class, TABLE);
        return count != null && count > 0;
    }

    private void rollbackV7() throws IOException {
        String script = new ClassPathResource("db/rollback/V7__drop_notification_templates.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        for (String statement : script.split(";")) {
            String sql = statement.lines().filter(line -> !line.trim().startsWith("--")).reduce("", String::concat);
            if (!sql.isBlank()) {
                jdbc.execute(sql);
            }
        }
        jdbc.update("delete from flyway_schema_history where version = '7'");
    }

    // Later versions are already applied, so V7 is pending out of order and a plain migrate() skips it.
    private void reapplyV7() {
        Flyway.configure()
                .configuration(flyway.getConfiguration())
                .outOfOrder(true)
                .load()
                .migrate();
    }
}
