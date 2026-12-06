package com.utn.socialnotifications.notifications.triggercatalog.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCache;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCacheEntry;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import com.utn.socialnotifications.notifications.triggercatalog.repository.TriggerAuditRepository;
import com.utn.socialnotifications.notifications.triggercatalog.repository.TriggerCatalogRepository;
import com.utn.socialnotifications.notifications.triggercatalog.sync.CacheSynchronizer;
import com.utn.socialnotifications.notifications.triggercatalog.sync.TransactionBoundCacheSynchronizer;
import com.utn.socialnotifications.notifications.triggercatalog.template.TemplateReferenceStatus;
import com.utn.socialnotifications.notifications.triggercatalog.template.TemplateReferenceValidator;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@DataJpaTest
@Import(TriggerCatalogServiceIntegrationTest.IntegrationFixtures.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class TriggerCatalogServiceIntegrationTest {

    private static final String ADMIN_ID = "admin-1";
    private static final String REASON = "Trigger approved by admin";

    @Autowired
    private DataSource dataSource;

    @Autowired
    private TriggerCatalogService service;

    @Autowired
    private TriggerCatalogCache cache;

    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.execute("DELETE FROM trigger_catalog_audit");
        jdbcTemplate.execute("DELETE FROM notification_trigger_catalog");
    }

    @Test
    void createWritesCatalogAndAuditInOneTransactionAndRefreshesCache() {
        service.create("NUEVO_DESAFIO_PUBLICADO", "Nuevo desafio publicado", "TPL_APROBADA", ADMIN_ID, REASON);

        assertEquals(1L, countRows("notification_trigger_catalog"));
        assertEquals(1L, countRows("trigger_catalog_audit"));
        assertEquals("CREATE",
                jdbcTemplate.queryForObject("SELECT action FROM trigger_catalog_audit", String.class));

        assertEquals(1, cache.getEntries().size());
        TriggerCatalogCacheEntry cached = cache.getEntries().get(0);
        assertEquals("NUEVO_DESAFIO_PUBLICADO", cached.triggerId());
        assertEquals("TPL_APROBADA", cached.templateId());
    }

    @Test
    void failedCreateRollsBackCatalogAndAuditTogether() {
        assertThrows(IllegalArgumentException.class,
                () -> service.create("NUEVO_DESAFIO_PUBLICADO", "Nuevo desafio publicado", "TPL_APROBADA", ADMIN_ID, "  "));

        assertEquals(0L, countRows("notification_trigger_catalog"));
        assertEquals(0L, countRows("trigger_catalog_audit"));
    }

    @Test
    void rejectedDeactivationLeavesMandatoryTriggerActiveWithoutAuditOrCacheChange() {
        Timestamp now = Timestamp.from(Instant.now());
        jdbcTemplate.update("INSERT INTO notification_trigger_catalog "
                        + "(id, trigger_id, trigger_name, template_id, status, channel, system_required, "
                        + "updated_by_admin_id, created_at, updated_at, version) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), "VENCIMIENTO_CONSERVACION", "Vencimiento de conservacion", "TPL_APROBADA",
                "ACTIVO", "IN_APP", true, ADMIN_ID, now, now, 0L);

        assertThrows(ApiException.class, () -> service.update(
                "VENCIMIENTO_CONSERVACION", ADMIN_ID, REASON, null, TriggerStatus.INACTIVO));

        assertEquals("ACTIVO", jdbcTemplate.queryForObject(
                "SELECT status FROM notification_trigger_catalog WHERE trigger_id = ?",
                String.class, "VENCIMIENTO_CONSERVACION"));
        assertEquals(0L, countRows("trigger_catalog_audit"));
        assertTrue(cache.getEntries().stream().noneMatch(entry -> "VENCIMIENTO_CONSERVACION".equals(entry.triggerId())),
                "the rejected trigger must not appear in the runtime cache");
    }

    private long countRows(final String table) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
    }

    @TestConfiguration
    static class IntegrationFixtures {

        @Bean
        ObjectMapper jsonMapper() {
            return new ObjectMapper().registerModule(new JavaTimeModule());
        }

        @Bean
        TriggerAuditService auditService(final TriggerAuditRepository auditRepository,
                                         final ObjectMapper jsonMapper) {
            return new TriggerAuditService(auditRepository, jsonMapper);
        }

        @Bean
        TriggerCatalogCache catalogCache() {
            return new TriggerCatalogCache(new SimpleMeterRegistry());
        }

        @Bean
        CacheSynchronizer cacheSynchronizer() {
            return new TransactionBoundCacheSynchronizer();
        }

        @Bean
        TemplateReferenceValidator templateValidator() {
            return templateId -> "TPL_APROBADA".equals(templateId)
                    ? TemplateReferenceStatus.AVAILABLE
                    : TemplateReferenceStatus.NOT_FOUND;
        }

        @Bean
        TriggerCatalogService catalogService(final TriggerCatalogRepository catalogRepository,
                                             final TriggerAuditService auditService,
                                             final TemplateReferenceValidator templateValidator,
                                             final TriggerCatalogCache catalogCache,
                                             final CacheSynchronizer cacheSynchronizer) {
            return new TriggerCatalogService(catalogRepository, auditService, templateValidator,
                    catalogCache, cacheSynchronizer);
        }
    }
}
