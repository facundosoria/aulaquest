package ar.edu.utn.frc.tup.p4.challenges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.integration.PracticalFreezePort;
import ar.edu.utn.frc.tup.p4.challenges.model.FreezeAnswer;
import ar.edu.utn.frc.tup.p4.challenges.model.PracticalIdentity;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.challenges.service.PublicationFreezeOrchestrator;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengePublicationRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengePublicationRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalContentReceiptRepository;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * With the publication revision gate enabled, against real PostgreSQL and the real transactional
 * proxies: a draft that is not frozen yet stays a draft and its transaction still commits, and a
 * frozen draft publishes whether its content event arrives before or after the freeze.
 */
@SpringBootTest(classes = {ChallengeWebFixture.class, PublicationRevisionGateScenariosTest.Slice.class},
        properties = "app.challenge.publication-revision.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SuppressWarnings("PMD.CommentSize")
class PublicationRevisionGateScenariosTest {

    private static final PostgresTestDatabase DATABASE =
            PostgresTestDatabase.forClass(PublicationRevisionGateScenariosTest.class);
    private static final UUID OWNER = UUID.fromString("dddddddd-0000-0000-0000-000000000002");
    private static final UUID ORGANIZATION = TestOrganizations.TEST_ORGANIZATION;

    @Autowired ChallengeLifecycle lifecycle;
    @Autowired ContentConfirmation content;
    @Autowired PublicationFreezeOrchestrator freezes;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired ChallengePublicationRevisionRepository journal;
    @Autowired PracticalContentReceiptRepository receipts;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean PracticalFreezePort peer;
    @MockitoBean GatewayPracticalChallengeClient practical;
    @MockitoBean GatewayTheoreticalChallengeClient theoretical;
    @MockitoBean CourseParametersProvider parameters;

    /** The whole challenge capability, so every service runs behind its Spring proxy. */
    @TestConfiguration(proxyBeanMethods = false)
    @Import(ChallengesConfiguration.class)
    static class Slice {
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    @BeforeEach
    void clean() {
        jdbc.execute("TRUNCATE challenge, practical_content_receipt CASCADE");
        PracticalIdentity identity = new PracticalIdentity("a".repeat(40), "b".repeat(40),
                UUID.fromString("eeeeeeee-0000-0000-0000-000000000002"), "c".repeat(64), "d".repeat(64));
        when(peer.freeze(any())).thenAnswer(call -> new FreezeAnswer(FreezeAnswer.Outcome.FROZEN,
                UUID.randomUUID().toString(), "rev-1", identity, List.of()));
    }

    private UUID draft() {
        UUID id = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        challenges.saveAndFlush(ChallengeEntity.builder().id(id).organizationId(ORGANIZATION).authorId(OWNER)
                .createdBy(OWNER).createdAt(now).type(ChallengeType.PRACTICAL).status(ChallengeStatus.DRAFT)
                .currentVersion(1).autoPublish(true).build());
        versions.saveAndFlush(ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(id).versionNumber(1)
                .title("Linked lists").difficulty(ChallengeDifficulty.BASIC).mandatory(true).retries(0)
                .approvalThreshold(60).changedFields(Set.of()).createdBy(OWNER).createdAt(now).build());
        return id;
    }

    private UUID announceContent(UUID id) {
        UUID event = UUID.randomUUID();
        content.record(event, id, ChallengeType.PRACTICAL);
        return event;
    }

    private void freeze(UUID id) {
        PublicationFreezeOrchestrator.Result result = freezes.freeze(id, UUID.randomUUID(), OWNER, ORGANIZATION);
        assertThat(result.status()).isEqualTo(PublicationRevisionStatus.CONFIRMED);
    }

    private ChallengeEntity stored(UUID id) {
        return challenges.findById(id).orElseThrow();
    }

    private String contentReference(UUID id) {
        return versions.findByChallengeIdAndVersionNumber(id, 1).orElseThrow().getContentReference();
    }

    private void assertPublishedWithTheFreeze(UUID id) {
        assertThat(stored(id).getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertThat(journal.findByChallengeIdAndPublishedAtIsNotNull(id))
                .map(ChallengePublicationRevisionEntity::getStatus).contains(PublicationRevisionStatus.CONFIRMED);
        assertThat(contentReference(id)).isEqualTo(id.toString());
        assertThat(receipts.existsById(id)).isTrue();
    }

    @Test
    @DisplayName("a draft with confirmed content but no freeze stays a draft and both publication paths still commit")
    void unfrozenDraftStaysDraftWithoutRollingBackItsTransaction() {
        UUID id = draft();
        announceContent(id);
        LocalDateTime retryAt = LocalDateTime.now().plusMinutes(5).truncatedTo(ChronoUnit.SECONDS);

        assertThat(lifecycle.publishConfirmedDraft(id)).isFalse();
        assertThat(lifecycle.publishDue(id, retryAt)).isFalse();

        ChallengeEntity challenge = stored(id);
        assertThat(challenge.getStatus()).isEqualTo(ChallengeStatus.DRAFT);
        // Written by publishDue's transaction: it committed instead of being silently rolled back.
        assertThat(challenge.getOpeningRetryAt()).isEqualTo(retryAt);
        assertThat(journal.findByChallengeIdAndPublishedAtIsNotNull(id)).isEmpty();
    }

    @Test
    @DisplayName("content announced before the freeze: the draft waits, then the same call publishes it once frozen")
    void contentBeforeFreezePublishesOnceFrozen() {
        UUID id = draft();
        announceContent(id);
        assertThat(lifecycle.publishConfirmedDraft(id)).isFalse();

        freeze(id);

        assertThat(lifecycle.publishConfirmedDraft(id)).isTrue();
        assertPublishedWithTheFreeze(id);
    }

    @Test
    @DisplayName("content announced after the freeze keeps the freeze valid and the content event publishes the draft")
    void contentAfterFreezeKeepsTheFreezeAndPublishes() {
        UUID id = draft();
        freeze(id);

        UUID event = announceContent(id);

        assertThat(contentReference(id)).isEqualTo(id.toString());
        assertThat(lifecycle.publishConfirmedDraft(id)).isTrue();
        assertPublishedWithTheFreeze(id);
        assertThat(receipts.findById(id).orElseThrow().getEventId()).isEqualTo(event);
    }

    @Test
    @DisplayName("a freeze that overtook the content event publishes through reconciliation, and the late event is harmless")
    void freezeBeforeContentPublishesThroughReconciliation() {
        UUID id = draft();
        freeze(id);

        assertThat(lifecycle.publishDue(id, LocalDateTime.now().plusMinutes(5))).isTrue();
        assertPublishedWithTheFreeze(id);

        UUID event = announceContent(id);
        assertThat(lifecycle.publishConfirmedDraft(id)).isFalse();
        assertThat(stored(id).getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertThat(receipts.findById(id).orElseThrow().getEventId()).isEqualTo(event);
    }
}
