package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLaunchValidator;
import ar.edu.utn.frc.tup.p4.services.impl.TtlBoostPolicy;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins the draft support of US-8394 T02 on real PostgreSQL: V14 applied over rows
 * written at V13 and the three paged queries behind the draft listing.
 */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DisplayName("Auction drafts: V14 over existing rows and paged queries on PostgreSQL")
class AuctionDraftPostgresTest {

    private static final String PRE_COURSE = "pg-pre-v14";
    private static final String COURSE = "pg-draft-paging";
    private static final UUID PRE_OPEN_ID = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    private static final UUID PRE_DRAFT_ID = UUID.fromString("a0000000-0000-0000-0000-000000000002");
    private static final UUID SCHEDULED_NEAR = UUID.fromString("b0000000-0000-0000-0000-000000000001");
    private static final UUID SCHEDULED_FAR = UUID.fromString("b0000000-0000-0000-0000-000000000002");
    private static final UUID DRAFT_UPDATED_LAST = UUID.fromString("b0000000-0000-0000-0000-000000000003");
    private static final UUID DRAFT_UPDATED_EARLIER = UUID.fromString("b0000000-0000-0000-0000-000000000004");
    private static final UUID TIE_LOW_ID = UUID.fromString("b0000000-0000-0000-0000-000000000005");
    private static final UUID TIE_HIGH_ID = UUID.fromString("b0000000-0000-0000-0000-000000000006");
    private static final String DAY = "2026-01-01T";

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private AuctionRepository auctions;
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * Last version that can still hold rows written before organizations: V31 adds
     * {@code organization_id NOT NULL} without a backfill, because volumes start empty.
     */
    private static final String LAST_VERSION_BEFORE_ORGANIZATIONS = "30";

    /** {@code status}, {@code mode} and {@code duration_minutes} of the V13 rows, read at V30. */
    private static Map<String, Object> preOpenBeforeOrganizations;
    private static Map<String, Object> preDraftBeforeOrganizations;

    /**
     * Migrates an isolated database to V13, writes pre-existing rows, applies V14 to
     * V30 and records them. The rows are then removed, since V31 cannot run over
     * them, and the application applies the remaining migrations and validates the schema.
     * @param registry test properties
     */
    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        POSTGRES.start();
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").target(MigrationVersion.fromVersion("13")).load().migrate();
        JdbcTemplate preV14 = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        preV14.update("""
                insert into auctions (id, course_id, created_by, snapshot_frozen, mode, status, starts_at, ends_at,
                    final_phase_minutes, base_amount, item_template_id, item_type, item_name, item_charges,
                    created_at, updated_at, version)
                values (?, ?, 'prof-1', false, 'VISIBLE', 'OPEN', now() - interval '1 hour',
                    now() + interval '1 hour', 5, 10, 'shield', 'SHIELD', 'Shield', 2, now(), now(), 0)
                """, PRE_OPEN_ID, PRE_COURSE);
        preV14.update("""
                insert into auctions (id, course_id, created_by, snapshot_frozen, mode, status, item_template_id,
                    item_type, item_name, item_charges, created_at, updated_at, version)
                values (?, ?, 'prof-1', false, 'BLIND', 'DRAFT', 'shield', 'SHIELD', 'Shield', 2, now(), now(), 0)
                """, PRE_DRAFT_ID, PRE_COURSE);
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion(LAST_VERSION_BEFORE_ORGANIZATIONS)).load().migrate();
        String select = "select status, mode, duration_minutes from auctions where id = ?";
        preOpenBeforeOrganizations = preV14.queryForMap(select, PRE_OPEN_ID);
        preDraftBeforeOrganizations = preV14.queryForMap(select, PRE_DRAFT_ID);
        preV14.update("delete from auctions where course_id = ?", PRE_COURSE);
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
    }

    @Test
    void v14_should_keepRowsWrittenAtV13_withoutDuration_and_withMode() {
        assertThat(jdbc.queryForList(
                "select version from flyway_schema_history where success order by installed_rank", String.class))
                .endsWith("14", "15", "16", "17", "18", "19", "21", "22", "23", "26", "27", "28", "29", "30",
                        "31", "32", "33", "34", "35", "36", "37", "38", "39", "40", "41", "42", "43", "44", "45", "46", "47",
                        "48", "49", "50", "51", "52", "53", "54", "55", "56", "57", "58", "59", "60", "61");

        assertThat(preOpenBeforeOrganizations).containsEntry("status", "OPEN").containsEntry("mode", "VISIBLE")
                .containsEntry("duration_minutes", null);
        assertThat(preDraftBeforeOrganizations).containsEntry("status", "DRAFT").containsEntry("mode", "BLIND")
                .containsEntry("duration_minutes", null);
        assertThat(jdbc.queryForObject("""
                select is_nullable from information_schema.columns
                where table_schema = 'public' and table_name = 'auctions' and column_name = 'mode'
                """, String.class)).isEqualTo("NO");
    }

    @Test
    void entity_should_loadAuctionsWithoutDuration_onTheCurrentSchema() {
        jdbc.update("""
                insert into auctions (id, organization_id, course_id, created_by, snapshot_frozen, mode, status,
                    starts_at, ends_at, final_phase_minutes, base_amount, item_template_id, item_type, item_name,
                    item_charges, created_at, updated_at, version)
                values (?, ?, ?, 'prof-1', false, 'VISIBLE', 'OPEN', now() - interval '1 hour',
                    now() + interval '1 hour', 5, 10, 'shield', 'SHIELD', 'Shield', 2, now(), now(), 0)
                """, PRE_OPEN_ID, TestOrganizations.ORG_A, PRE_COURSE);
        jdbc.update("""
                insert into auctions (id, organization_id, course_id, created_by, snapshot_frozen, mode, status,
                    item_template_id, item_type, item_name, item_charges, created_at, updated_at, version)
                values (?, ?, ?, 'prof-1', false, 'BLIND', 'DRAFT', 'shield', 'SHIELD', 'Shield', 2, now(), now(), 0)
                """, PRE_DRAFT_ID, TestOrganizations.ORG_A, PRE_COURSE);

        AuctionEntity loadedOpen = auctions.findById(PRE_OPEN_ID).orElseThrow();
        AuctionEntity loadedDraft = auctions.findById(PRE_DRAFT_ID).orElseThrow();
        assertThat(loadedOpen.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(loadedOpen.getMode()).isEqualTo(AuctionMode.VISIBLE);
        assertThat(loadedOpen.getDurationMinutes()).isNull();
        assertThat(loadedDraft.getStatus()).isEqualTo(AuctionStatus.DRAFT);
        assertThat(loadedDraft.getMode()).isEqualTo(AuctionMode.BLIND);
        assertThat(loadedDraft.getDurationMinutes()).isNull();
    }

    @Test
    void save_should_acceptBoostLotFromTemplate_and_draftWithoutItem_onTheMigratedSchema() throws Exception {
        BaseTemplateRepository templates = mock(BaseTemplateRepository.class);
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("xp-boost")).thenReturn(Optional.of(
                BaseTemplateEntity.builder().templateId("xp-boost").itemType(ItemType.BOOST_XP).name("XP boost")
                        .defaultMultiplier(new BigDecimal("1.50")).defaultBoostMode(BoostMode.TTL)
                        .defaultDurationMinutes(120).defaultUsableInExams(true).build()));
        AuctionItemSnapshot boost = new AuctionLaunchValidator(templates, new TtlBoostPolicy(true))
                .resolve(new ObjectMapper().readTree("{\"template_id\":\"xp-boost\"}"));

        AuctionEntity withBoost = auctions.saveAndFlush(draftOf("pg-boost-template", boost));
        AuctionEntity withoutItem = auctions.saveAndFlush(draftOf("pg-empty-draft", null));

        assertThat(jdbc.queryForObject("select item_type from auctions where id = ?", String.class,
                withBoost.getId())).isEqualTo("BOOST_XP");
        // A boost lot now freezes its scope and exam eligibility like a shield (boost-challenge-scope T03).
        assertThat(jdbc.queryForObject("select item_applicable_challenges from auctions where id = ?",
                String.class, withBoost.getId())).isEqualTo("ALL");
        assertThat(jdbc.queryForObject("select item_usable_in_exams from auctions where id = ?", Boolean.class,
                withBoost.getId())).isTrue();
        assertThat(jdbc.queryForObject("select item_usable_in_exams from auctions where id = ?", Boolean.class,
                withoutItem.getId())).isNull();
    }

    private static AuctionEntity draftOf(String course, AuctionItemSnapshot item) {
        AuctionEntity draft = new AuctionEntity();
        draft.setOrganizationId(TestOrganizations.ORG_A);
        draft.setCourseId(course);
        draft.setCreatedBy("prof-1");
        draft.setMode(AuctionMode.BLIND);
        draft.setStatus(AuctionStatus.DRAFT);
        draft.setItemSnapshot(item);
        return draft;
    }

    @Test
    void pageBySchedule_should_putScheduledFirst_thenLatestUpdate_thenId() {
        seedCourse();
        List<AuctionStatus> both = List.of(AuctionStatus.DRAFT, AuctionStatus.SCHEDULED);

        Page<AuctionEntity> first = auctions.pageBeforeOpeningBySchedule(TestOrganizations.ORG_A, COURSE, both, PageRequest.of(0, 4));
        Page<AuctionEntity> second = auctions.pageBeforeOpeningBySchedule(TestOrganizations.ORG_A, COURSE, both, PageRequest.of(1, 4));

        assertThat(first.getTotalElements()).isEqualTo(6);
        assertThat(ids(first)).containsExactly(SCHEDULED_NEAR, SCHEDULED_FAR, DRAFT_UPDATED_LAST,
                DRAFT_UPDATED_EARLIER);
        assertThat(ids(second)).containsExactly(TIE_LOW_ID, TIE_HIGH_ID);
    }

    @Test
    void pageByUpdate_should_sortByLatestUpdate_then_id() {
        seedCourse();
        List<AuctionStatus> both = List.of(AuctionStatus.DRAFT, AuctionStatus.SCHEDULED);

        Page<AuctionEntity> page = auctions.pageBeforeOpeningByUpdate(TestOrganizations.ORG_A, COURSE, both, PageRequest.of(0, 10));

        assertThat(page.getTotalElements()).isEqualTo(6);
        assertThat(ids(page)).containsExactly(SCHEDULED_NEAR, DRAFT_UPDATED_LAST, DRAFT_UPDATED_EARLIER,
                TIE_LOW_ID, TIE_HIGH_ID, SCHEDULED_FAR);
    }

    @Test
    void pageByCreation_should_sortByLatestCreation_then_id() {
        seedCourse();
        List<AuctionStatus> both = List.of(AuctionStatus.DRAFT, AuctionStatus.SCHEDULED);

        Page<AuctionEntity> page = auctions.pageBeforeOpeningByCreation(TestOrganizations.ORG_A, COURSE, both, PageRequest.of(0, 10));

        assertThat(page.getTotalElements()).isEqualTo(6);
        assertThat(ids(page)).containsExactly(TIE_LOW_ID, TIE_HIGH_ID, SCHEDULED_FAR, DRAFT_UPDATED_LAST,
                SCHEDULED_NEAR, DRAFT_UPDATED_EARLIER);
    }

    @Test
    void pagedQueries_should_filterByStatus_and_ignoreOpenCancelledAndOtherCourses() {
        seedCourse();

        List<AuctionStatus> drafts = List.of(AuctionStatus.DRAFT);
        List<AuctionStatus> scheduled = List.of(AuctionStatus.SCHEDULED);

        assertThat(ids(auctions.pageBeforeOpeningBySchedule(TestOrganizations.ORG_A, COURSE, drafts, PageRequest.of(0, 10))))
                .containsExactly(DRAFT_UPDATED_LAST, DRAFT_UPDATED_EARLIER, TIE_LOW_ID, TIE_HIGH_ID);
        assertThat(ids(auctions.pageBeforeOpeningByUpdate(TestOrganizations.ORG_A, COURSE, scheduled, PageRequest.of(0, 10))))
                .containsExactly(SCHEDULED_NEAR, SCHEDULED_FAR);
        assertThat(ids(auctions.pageBeforeOpeningByCreation(TestOrganizations.ORG_A, COURSE, scheduled, PageRequest.of(0, 10))))
                .containsExactly(SCHEDULED_FAR, SCHEDULED_NEAR);
        assertThat(auctions.pageBeforeOpeningByUpdate(TestOrganizations.ORG_A, "pg-empty-course", List.of(AuctionStatus.DRAFT,
                AuctionStatus.SCHEDULED), PageRequest.of(0, 10)).getTotalElements()).isZero();
    }

    /**
     * Writes six pre-opening rows with fixed timestamps plus one row each of OPEN, CANCELLED
     * and another course, which no listing may return.
     */
    private void seedCourse() {
        insert(SCHEDULED_NEAR, COURSE, "SCHEDULED", "2026-02-01T10:00:00", "09:00", "18:00");
        insert(SCHEDULED_FAR, COURSE, "SCHEDULED", "2026-03-01T10:00:00", "11:00", "14:00");
        insert(DRAFT_UPDATED_LAST, COURSE, "DRAFT", null, "10:00", "17:00");
        insert(DRAFT_UPDATED_EARLIER, COURSE, "DRAFT", null, "08:00", "16:00");
        insert(TIE_HIGH_ID, COURSE, "DRAFT", null, "12:00", "15:00");
        insert(TIE_LOW_ID, COURSE, "DRAFT", null, "12:00", "15:00");
        insert(UUID.randomUUID(), COURSE, "CANCELLED", null, "13:00", "19:00");
        insert(UUID.randomUUID(), "pg-other-course", "DRAFT", null, "13:00", "19:00");
        jdbc.update("""
                insert into auctions (id, organization_id, course_id, created_by, snapshot_frozen, mode, status,
                    starts_at, ends_at, item_template_id, item_type, item_name, item_charges, created_at,
                    updated_at, version)
                values (?, '%s', ?, 'prof-1', false, 'VISIBLE', 'OPEN', now() - interval '1 hour',
                    now() + interval '1 hour', 'shield', 'SHIELD', 'Shield', 2, ?, ?, 0)
                """.formatted(TestOrganizations.ORG_A), UUID.randomUUID(), COURSE,
                LocalDateTime.parse(DAY + "13:00:00"),
                LocalDateTime.parse(DAY + "19:00:00"));
    }

    private void insert(UUID id, String course, String status, String scheduledStart, String created,
            String updated) {
        jdbc.update("""
                insert into auctions (id, organization_id, course_id, created_by, snapshot_frozen, mode, status,
                    scheduled_start_at, item_template_id, item_type, item_name, item_charges, created_at,
                    updated_at, version)
                values (?, '%s', ?, 'prof-1', false, 'BLIND', ?, ?, 'shield', 'SHIELD', 'Shield', 2, ?, ?, 0)
                """.formatted(TestOrganizations.ORG_A), id, course, status, scheduledStart == null ? null : LocalDateTime.parse(scheduledStart),
                LocalDateTime.parse(DAY + created + ":00"), LocalDateTime.parse(DAY + updated + ":00"));
    }

    private static List<UUID> ids(Page<AuctionEntity> page) {
        return page.getContent().stream().map(AuctionEntity::getId).toList();
    }
}
