package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicBreakdownResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.EconomicBlockStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.EconomicBreakdownSource;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.EconomicOutcomeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingAccountNow;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingAttemptEffect;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingCoinsEffect;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingEconomicOutcomeResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingItemEntry;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingItemsEffect;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingLivesEffect;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;

/** Unit tests for {@link AttemptEconomicBreakdownQuery}. */
@ExtendWith(MockitoExtension.class)
class AttemptEconomicBreakdownQueryTest {
    private static final UUID ORG_ID = TestOrganizations.TEST_ORGANIZATION;
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID OTHER_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID VERSION_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-11-12T20:00:00Z");

    @Mock private AttemptRepository attempts;
    @Mock private ChallengeRepository challenges;
    @Mock private ChallengeVersionRepository versions;
    @Mock private CourseAccessClient courseAccess;
    @Mock private AttemptGradeRevisionRepository revisions;
    @Mock private ObjectProvider<EconomicOutcomeClient> clientProvider;
    @Mock private EconomicOutcomeClient client;

    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    @BeforeEach
    void setUp() {
        AttemptEntity attempt = attempt(AttemptStatus.COMPLETED);
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(challenges.existsById(CHALLENGE_ID)).thenReturn(true);
    }

    private AttemptEconomicBreakdownQuery query(boolean enabled) {
        return query(enabled, clock, new MockEnvironment()
                .withProperty(AttemptEconomicBreakdownQuery.ENABLED_PROPERTY, Boolean.toString(enabled)));
    }

    private AttemptEconomicBreakdownQuery query(boolean enabled, Clock testClock, MockEnvironment env) {
        env.setProperty(AttemptEconomicBreakdownQuery.ENABLED_PROPERTY, Boolean.toString(enabled));
        AttemptReadAccess readAccess = new AttemptReadAccess(attempts, challenges, versions, courseAccess, testClock);
        EconomicOutcomeSnapshotCache cache = new EconomicOutcomeSnapshotCache(testClock, env);
        return new AttemptEconomicBreakdownQuery(readAccess, revisions, clientProvider, cache, env);
    }

    private static AttemptEntity attempt(AttemptStatus status) {
        return AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .organizationId(ORG_ID)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .status(status)
                .build();
    }

    private static AccountingAccountNow accountNow(Integer maxLives) {
        return new AccountingAccountNow(NOW, 2, 0, maxLives, new BigDecimal("120.00"));
    }

    private static AccountingEconomicOutcomeResponse snapshot(
            UUID attemptId, UUID studentId, UUID courseId, Integer accountingRevision, Integer outcomeVersion,
            AccountingLivesEffect lives, AccountingCoinsEffect coins, AccountingItemsEffect items,
            AccountingAccountNow accountNow) {
        return snapshot(attemptId, studentId, courseId, "SETTLED", accountingRevision, outcomeVersion,
                lives, coins, items, accountNow);
    }

    private static AccountingEconomicOutcomeResponse snapshot(
            UUID attemptId, UUID studentId, UUID courseId, String settlementStatus,
            Integer accountingRevision, Integer outcomeVersion,
            AccountingLivesEffect lives, AccountingCoinsEffect coins, AccountingItemsEffect items,
            AccountingAccountNow accountNow) {
        return new AccountingEconomicOutcomeResponse(
                studentId, courseId, attemptId, settlementStatus, "COMPLETED", false,
                outcomeVersion, accountingRevision, UUID.randomUUID(), UUID.randomUUID(),
                new AccountingAttemptEffect(lives, coins, items), accountNow);
    }

    @Test
    void returnsDisabledWhenFlagIsFalseWithoutCallingAccounting() {
        AttemptEconomicBreakdownResponse response = query(false)
                .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);

        assertThat(response.source()).isEqualTo(EconomicBreakdownSource.DISABLED);
        assertThat(response.resultRevision()).isNull();
        assertThat(response.lives()).isNull();
        assertThat(response.coins()).isNull();
        assertThat(response.items()).isNull();
        assertThat(response.accountNow()).isNull();
        verifyNoInteractions(clientProvider, client);
    }

    @Test
    void returnsPendingClosureForUnclosedAttemptEvenWhenFlagIsFalse() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt(AttemptStatus.STARTED)));

        AttemptEconomicBreakdownResponse response = query(false)
                .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);

        assertThat(response.source()).isEqualTo(EconomicBreakdownSource.PENDING_CLOSURE);
        assertThat(response.resultRevision()).isNull();
        assertThat(response.lives().status()).isEqualTo(EconomicBlockStatus.PENDING);
        assertThat(response.coins().status()).isEqualTo(EconomicBlockStatus.PENDING);
        assertThat(response.items().status()).isEqualTo(EconomicBlockStatus.PENDING);
        assertThat(response.accountNow()).isNull();
        verifyNoInteractions(clientProvider, client);
    }

    @Test
    void returnsPendingClosureForOpenOrManualAttemptsWithoutCallingAccounting() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt(AttemptStatus.PENDING_MANUAL)));

        AttemptEconomicBreakdownResponse response = query(true)
                .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);

        assertThat(response.source()).isEqualTo(EconomicBreakdownSource.PENDING_CLOSURE);
        assertThat(response.resultRevision()).isNull();
        assertThat(response.lives().status()).isEqualTo(EconomicBlockStatus.PENDING);
        assertThat(response.coins().status()).isEqualTo(EconomicBlockStatus.PENDING);
        assertThat(response.items().status()).isEqualTo(EconomicBlockStatus.PENDING);
        assertThat(response.accountNow()).isNull();
        verifyNoInteractions(clientProvider, client);
    }

    @Test
    void returnsPendingClosureForStudentWhenResultsAreHidden() {
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .resultsVisibility(ResultsVisibility.AFTER_CLOSE)
                .dueDate(LocalDateTime.of(2026, 11, 20, 23, 59))
                .build();
        when(versions.findById(VERSION_ID)).thenReturn(Optional.of(version));

        AttemptEconomicBreakdownResponse response = query(true)
                .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);

        assertThat(response.source()).isEqualTo(EconomicBreakdownSource.PENDING_CLOSURE);
        verifyNoInteractions(clientProvider, client);
    }

    @Test
    void returnsUnavailableWhenAccountingReturnsEmpty() {
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
        when(clientProvider.getIfAvailable()).thenReturn(client);
        when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID)).thenReturn(Optional.empty());

        AttemptEconomicBreakdownResponse response = query(true)
                .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);

        assertThat(response.source()).isEqualTo(EconomicBreakdownSource.UNAVAILABLE);
        assertThat(response.resultRevision()).isEqualTo(1);
        assertThat(response.lives()).isNull();
        assertThat(response.coins()).isNull();
        assertThat(response.items()).isNull();
        assertThat(response.accountNow()).isNull();
    }

    @Test
    void returnsMismatchWhenIdentityDiffersOrAccountingRevisionAheadOfMotor() {
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
        when(clientProvider.getIfAvailable()).thenReturn(client);

        when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                .thenReturn(Optional.of(snapshot(ATTEMPT_ID, OTHER_ID, COURSE_ID, 0, 1,
                        null, null, null, accountNow(3))));
        AttemptEconomicBreakdownResponse idMismatch = query(true)
                .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);
        assertThat(idMismatch.source()).isEqualTo(EconomicBreakdownSource.MISMATCH);
        assertThat(idMismatch.accountNow()).isNull();

        when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                .thenReturn(Optional.of(snapshot(ATTEMPT_ID, STUDENT_ID, COURSE_ID, 2, 2,
                        null, null, null, accountNow(3))));
        AttemptEconomicBreakdownResponse aheadMismatch = query(true)
                .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);
        assertThat(aheadMismatch.source()).isEqualTo(EconomicBreakdownSource.MISMATCH);
        assertThat(aheadMismatch.lives()).isNull();
        assertThat(aheadMismatch.accountNow()).isNull();
    }

    @Test
    void returnsPendingBlocksWithAccountNowWhenAccountingRevisionBehindMotor() {
        AttemptGradeRevisionEntity applied = AttemptGradeRevisionEntity.builder()
                .attemptId(ATTEMPT_ID)
                .applicationStatus(AttemptGradeRectification.APPLIED)
                .build();
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of(applied));
        when(clientProvider.getIfAvailable()).thenReturn(client);
        when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                .thenReturn(Optional.of(snapshot(ATTEMPT_ID, STUDENT_ID, COURSE_ID, 0, 1,
                        new AccountingLivesEffect("CONFIRMED", -1, "LIFE_DEDUCTED", -1, "LIFE_DEDUCTED", -1),
                        new AccountingCoinsEffect("CONFIRMED", new BigDecimal("10.00")),
                        new AccountingItemsEffect("CONFIRMED", List.of()),
                        accountNow(null))));

        AttemptEconomicBreakdownResponse response = query(true)
                .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);

        assertThat(response.source()).isEqualTo(EconomicBreakdownSource.ACCOUNTING);
        assertThat(response.resultRevision()).isEqualTo(1);
        assertThat(response.lives().status()).isEqualTo(EconomicBlockStatus.PENDING);
        assertThat(response.lives().netLifeDelta()).isNull();
        assertThat(response.coins().status()).isEqualTo(EconomicBlockStatus.PENDING);
        assertThat(response.coins().netAmount()).isNull();
        assertThat(response.items().status()).isEqualTo(EconomicBlockStatus.PENDING);
        assertThat(response.items().summary()).isNull();
        assertThat(response.items().entries()).isNull();
        assertThat(response.accountNow()).isNotNull();
        assertThat(response.accountNow().maxLives()).isNull();
    }

    @Test
    void marksLivesUnknownOnInitialClosureContradictionAndNeverTurnsUnknownIntoZero() {
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
        when(clientProvider.getIfAvailable()).thenReturn(client);
        when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                .thenReturn(Optional.of(snapshot(ATTEMPT_ID, STUDENT_ID, COURSE_ID, 0, 1,
                        new AccountingLivesEffect("CONFIRMED", 0, "LIFE_DEDUCTED", -1, "LIFE_DEDUCTED", -1),
                        new AccountingCoinsEffect("UNKNOWN", null),
                        new AccountingItemsEffect("PENDING", List.of()),
                        accountNow(null))));

        AttemptEconomicBreakdownResponse response = query(true)
                .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);

        assertThat(response.source()).isEqualTo(EconomicBreakdownSource.ACCOUNTING);
        assertThat(response.lives().status()).isEqualTo(EconomicBlockStatus.UNKNOWN);
        assertThat(response.lives().netLifeDelta()).isNull();
        assertThat(response.lives().lifeReason()).isNull();
        assertThat(response.coins().status()).isEqualTo(EconomicBlockStatus.UNKNOWN);
        assertThat(response.coins().netAmount()).isNull();
        assertThat(response.items().status()).isEqualTo(EconomicBlockStatus.PENDING);
        assertThat(response.items().summary()).isNull();
        assertThat(response.items().entries()).isNull();
    }

    @Test
    void ordersItemEntriesAndComputesSummaryMathWithRestoredToZero() {
        UUID shieldId = UUID.randomUUID();
        AccountingItemEntry second = new AccountingItemEntry(
                2, Instant.parse("2026-11-12T19:05:00Z"), shieldId, "Escudo Nuevo", "SHIELD", "ABSORB_FAILURE",
                2, "diamond", "RECTIFICATION_RESTORED", false, 2, 2, 2);
        AccountingItemEntry first = new AccountingItemEntry(
                1, Instant.parse("2026-11-12T19:00:00Z"), shieldId, "Escudo", "SHIELD", "ABSORB_FAILURE",
                1, "gold", "RESOLVED", true, 1, 2, 0);

        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
        when(clientProvider.getIfAvailable()).thenReturn(client);
        when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                .thenReturn(Optional.of(snapshot(ATTEMPT_ID, STUDENT_ID, COURSE_ID, 0, 1,
                        new AccountingLivesEffect("CONFIRMED", -1, "LIFE_DEDUCTED", -1, "LIFE_DEDUCTED", -1),
                        new AccountingCoinsEffect("CONFIRMED", new BigDecimal("12.50")),
                        new AccountingItemsEffect("CONFIRMED", List.of(second, first)),
                        accountNow(3))));

        AttemptEconomicBreakdownResponse response = query(true)
                .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);

        assertThat(response.source()).isEqualTo(EconomicBreakdownSource.ACCOUNTING);
        assertThat(response.resultRevision()).isEqualTo(1);
        assertThat(response.items().status()).isEqualTo(EconomicBlockStatus.CONFIRMED);
        assertThat(response.items().entries()).extracting(e -> e.sequence()).containsExactly(1, 2);
        assertThat(response.items().summary()).hasSize(1);
        var itemSummary = response.items().summary().getFirst();
        assertThat(itemSummary.itemInstanceId()).isEqualTo(shieldId);
        assertThat(itemSummary.netChargesSpent()).isZero();
        assertThat(itemSummary.itemName()).isEqualTo("Escudo Nuevo");
        assertThat(itemSummary.iconShape()).isEqualTo(2);
        assertThat(itemSummary.iconVariant()).isEqualTo("diamond");
        assertThat(itemSummary.remainingUsesAfter()).isEqualTo(2);
        assertThat(itemSummary.maxCharges()).isEqualTo(2);
    }

    @Test
    void enforcesOwnershipCourseAccessAndOrganization() {
        AttemptEconomicBreakdownQuery service = query(false);

        assertThatThrownBy(() -> service.query(ATTEMPT_ID, OTHER_ID, ORG_ID, true, false))
                .isInstanceOf(AttemptOwnershipException.class);
        assertThatThrownBy(() -> service.query(ATTEMPT_ID, STUDENT_ID, UUID.randomUUID(), true, false))
                .isInstanceOf(AttemptNotFoundException.class);

        when(courseAccess.belongsToProfessor(OTHER_ID, COURSE_ID, ORG_ID)).thenReturn(false);
        assertThatThrownBy(() -> service.query(ATTEMPT_ID, OTHER_ID, ORG_ID, false, true))
                .isInstanceOf(CourseAccessDeniedException.class);
    }

    @Test
    void mapsHistoricalUnknownWithNullRevisionToThreeUnknownBlocks() {
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
        when(clientProvider.getIfAvailable()).thenReturn(client);
        when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                .thenReturn(Optional.of(snapshot(ATTEMPT_ID, STUDENT_ID, COURSE_ID, "UNKNOWN", null, 1,
                        new AccountingLivesEffect("UNKNOWN", null, null, null, null, null),
                        new AccountingCoinsEffect("UNKNOWN", null),
                        new AccountingItemsEffect("UNKNOWN", null),
                        accountNow(3))));

        AttemptEconomicBreakdownResponse response = query(true)
                .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);

        assertThat(response.source()).isEqualTo(EconomicBreakdownSource.ACCOUNTING);
        assertThat(response.resultRevision()).isNull();
        assertThat(response.settlementStatus()).isEqualTo("UNKNOWN");
        assertThat(response.lives().status()).isEqualTo(EconomicBlockStatus.UNKNOWN);
        assertThat(response.lives().netLifeDelta()).isNull();
        assertThat(response.coins().status()).isEqualTo(EconomicBlockStatus.UNKNOWN);
        assertThat(response.coins().netAmount()).isNull();
        assertThat(response.items().status()).isEqualTo(EconomicBlockStatus.UNKNOWN);
        assertThat(response.items().summary()).isNull();
        assertThat(response.items().entries()).isNull();
        assertThat(response.accountNow()).isNotNull();
    }

    @Test
    void mapsNotSettledWithNullRevisionToThreePendingBlocks() {
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
        when(clientProvider.getIfAvailable()).thenReturn(client);
        when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                .thenReturn(Optional.of(snapshot(ATTEMPT_ID, STUDENT_ID, COURSE_ID, "NOT_SETTLED", null, 0,
                        new AccountingLivesEffect("PENDING", null, null, null, null, null),
                        new AccountingCoinsEffect("PENDING", null),
                        new AccountingItemsEffect("PENDING", null),
                        accountNow(3))));

        AttemptEconomicBreakdownResponse response = query(true)
                .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);

        assertThat(response.source()).isEqualTo(EconomicBreakdownSource.ACCOUNTING);
        assertThat(response.resultRevision()).isNull();
        assertThat(response.settlementStatus()).isEqualTo("NOT_SETTLED");
        assertThat(response.lives().status()).isEqualTo(EconomicBlockStatus.PENDING);
        assertThat(response.coins().status()).isEqualTo(EconomicBlockStatus.PENDING);
        assertThat(response.items().status()).isEqualTo(EconomicBlockStatus.PENDING);
        assertThat(response.items().summary()).isNull();
        assertThat(response.items().entries()).isNull();
        assertThat(response.accountNow()).isNotNull();
    }

    @Test
    void evaluatesPendingLivesBeforeInitialContradictionAndRequiresMinimumOutcomeVersion() {
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
        when(clientProvider.getIfAvailable()).thenReturn(client);

        when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                .thenReturn(Optional.of(snapshot(ATTEMPT_ID, STUDENT_ID, COURSE_ID, 0, 1,
                        new AccountingLivesEffect("PENDING", 0, null, -1, "LIFE_DEDUCTED", null),
                        new AccountingCoinsEffect("PENDING", null),
                        new AccountingItemsEffect("PENDING", List.of()),
                        accountNow(3))));
        AttemptEconomicBreakdownResponse pendingResponse = query(true)
                .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);
        assertThat(pendingResponse.lives().status()).isEqualTo(EconomicBlockStatus.PENDING);

        when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                .thenReturn(Optional.of(snapshot(ATTEMPT_ID, STUDENT_ID, COURSE_ID, 0, null,
                        new AccountingLivesEffect("CONFIRMED", -1, "LIFE_DEDUCTED", -1, "LIFE_DEDUCTED", -1),
                        new AccountingCoinsEffect("CONFIRMED", BigDecimal.ZERO),
                        new AccountingItemsEffect("CONFIRMED", List.of()),
                        accountNow(3))));
        AttemptEconomicBreakdownResponse nullVersionResponse = query(true)
                .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);
        assertThat(nullVersionResponse.lives().status()).isEqualTo(EconomicBlockStatus.UNKNOWN);
        assertThat(nullVersionResponse.lives().netLifeDelta()).isNull();

        when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                .thenReturn(Optional.of(snapshot(ATTEMPT_ID, STUDENT_ID, COURSE_ID, 0, 0,
                        new AccountingLivesEffect("CONFIRMED", -1, "LIFE_DEDUCTED", -1, "LIFE_DEDUCTED", -1),
                        new AccountingCoinsEffect("CONFIRMED", BigDecimal.ZERO),
                        new AccountingItemsEffect("CONFIRMED", List.of()),
                        accountNow(3))));
        AttemptEconomicBreakdownResponse zeroVersionResponse = query(true)
                .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);
        assertThat(zeroVersionResponse.lives().status()).isEqualTo(EconomicBlockStatus.UNKNOWN);
        assertThat(zeroVersionResponse.lives().netLifeDelta()).isNull();
    }

    @Test
    void mapsUnknownBlockStatusValueToUnknownAndLogsWarning() {
        Logger logger = (Logger) LoggerFactory.getLogger(AttemptEconomicBlockMapper.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
            when(clientProvider.getIfAvailable()).thenReturn(client);
            when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                    .thenReturn(Optional.of(snapshot(ATTEMPT_ID, STUDENT_ID, COURSE_ID, 0, 1,
                            new AccountingLivesEffect("PARTIAL", -1, "LIFE_DEDUCTED", -1, "LIFE_DEDUCTED", -1),
                            new AccountingCoinsEffect("PARTIAL", BigDecimal.TEN),
                            new AccountingItemsEffect("PARTIAL", List.of()),
                            accountNow(3))));

            AttemptEconomicBreakdownResponse response = query(true)
                    .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);

            assertThat(response.lives().status()).isEqualTo(EconomicBlockStatus.UNKNOWN);
            assertThat(response.coins().status()).isEqualTo(EconomicBlockStatus.UNKNOWN);
            assertThat(response.items().status()).isEqualTo(EconomicBlockStatus.UNKNOWN);
            assertThat(appender.list)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .anyMatch(msg -> msg.contains("ACCOUNTING_ECONOMIC_OUTCOME_UNKNOWN_STATUS")
                            && msg.contains("attemptId=" + ATTEMPT_ID)
                            && msg.contains("block=lives")
                            && msg.contains("value=PARTIAL"));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void returnsPendingBlocksAndLogsWarnWhenRevisionIsNullOnSettledOrRectified() {
        Logger logger = (Logger) LoggerFactory.getLogger(AttemptEconomicBreakdownQuery.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
            when(clientProvider.getIfAvailable()).thenReturn(client);
            when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                    .thenReturn(Optional.of(snapshot(ATTEMPT_ID, STUDENT_ID, COURSE_ID, "SETTLED", null, 1,
                            new AccountingLivesEffect("CONFIRMED", -1, "LIFE_DEDUCTED", -1, "LIFE_DEDUCTED", -1),
                            new AccountingCoinsEffect("CONFIRMED", new BigDecimal("10.00")),
                            new AccountingItemsEffect("CONFIRMED", List.of()),
                            accountNow(3))));

            AttemptEconomicBreakdownResponse settledResponse = query(true)
                    .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);

            assertThat(settledResponse.source()).isEqualTo(EconomicBreakdownSource.ACCOUNTING);
            assertThat(settledResponse.resultRevision()).isNull();
            assertThat(settledResponse.settlementStatus()).isEqualTo("SETTLED");
            assertThat(settledResponse.reversed()).isFalse();
            assertThat(settledResponse.lives().status()).isEqualTo(EconomicBlockStatus.PENDING);
            assertThat(settledResponse.coins().status()).isEqualTo(EconomicBlockStatus.PENDING);
            assertThat(settledResponse.items().status()).isEqualTo(EconomicBlockStatus.PENDING);
            assertThat(settledResponse.accountNow()).isNotNull();

            AttemptGradeRevisionEntity applied = AttemptGradeRevisionEntity.builder()
                    .attemptId(ATTEMPT_ID)
                    .applicationStatus(AttemptGradeRectification.APPLIED)
                    .build();
            when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of(applied));
            when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                    .thenReturn(Optional.of(snapshot(ATTEMPT_ID, STUDENT_ID, COURSE_ID, "RECTIFIED", null, 2,
                            new AccountingLivesEffect("CONFIRMED", 0, "RESTORED", -1, "LIFE_DEDUCTED", 1),
                            new AccountingCoinsEffect("CONFIRMED", new BigDecimal("25.00")),
                            new AccountingItemsEffect("CONFIRMED", List.of()),
                            accountNow(3))));

            AttemptEconomicBreakdownResponse rectifiedResponse = query(true)
                    .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);

            assertThat(rectifiedResponse.source()).isEqualTo(EconomicBreakdownSource.ACCOUNTING);
            assertThat(rectifiedResponse.resultRevision()).isNull();
            assertThat(rectifiedResponse.settlementStatus()).isEqualTo("RECTIFIED");
            assertThat(rectifiedResponse.lives().status()).isEqualTo(EconomicBlockStatus.PENDING);
            assertThat(rectifiedResponse.coins().status()).isEqualTo(EconomicBlockStatus.PENDING);
            assertThat(rectifiedResponse.items().status()).isEqualTo(EconomicBlockStatus.PENDING);

            assertThat(appender.list)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .anyMatch(msg -> msg.contains("ACCOUNTING_ECONOMIC_OUTCOME_REVISION_MISSING")
                            && msg.contains("attemptId=" + ATTEMPT_ID)
                            && msg.contains("settlementStatus=SETTLED"))
                    .anyMatch(msg -> msg.contains("ACCOUNTING_ECONOMIC_OUTCOME_REVISION_MISSING")
                            && msg.contains("attemptId=" + ATTEMPT_ID)
                            && msg.contains("settlementStatus=RECTIFIED"));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void mapsConfirmedItemsWithNullEntriesToUnknownAndEmptyListToConfirmed() {
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
        when(clientProvider.getIfAvailable()).thenReturn(client);

        when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                .thenReturn(Optional.of(snapshot(ATTEMPT_ID, STUDENT_ID, COURSE_ID, 0, 1,
                        new AccountingLivesEffect("CONFIRMED", 0, "NO_LOSS", 0, "NO_LOSS", 0),
                        new AccountingCoinsEffect("CONFIRMED", BigDecimal.ZERO),
                        new AccountingItemsEffect("CONFIRMED", null),
                        accountNow(3))));
        AttemptEconomicBreakdownResponse nullEntries = query(true)
                .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);
        assertThat(nullEntries.items().status()).isEqualTo(EconomicBlockStatus.UNKNOWN);
        assertThat(nullEntries.items().summary()).isNull();
        assertThat(nullEntries.items().entries()).isNull();

        when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                .thenReturn(Optional.of(snapshot(ATTEMPT_ID, STUDENT_ID, COURSE_ID, 0, 1,
                        new AccountingLivesEffect("CONFIRMED", 0, "NO_LOSS", 0, "NO_LOSS", 0),
                        new AccountingCoinsEffect("CONFIRMED", BigDecimal.ZERO),
                        new AccountingItemsEffect("CONFIRMED", List.of()),
                        accountNow(3))));
        AttemptEconomicBreakdownResponse emptyEntries = query(true)
                .query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);
        assertThat(emptyEntries.items().status()).isEqualTo(EconomicBlockStatus.CONFIRMED);
        assertThat(emptyEntries.items().summary()).isEmpty();
        assertThat(emptyEntries.items().entries()).isEmpty();
    }

    @Test
    void returnsBreakdownWithNullAccountNowForAssignedProfessorAndAdminEvenWhenResultsHiddenForStudent() {
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .resultsVisibility(ResultsVisibility.AFTER_CLOSE)
                .dueDate(LocalDateTime.of(2026, 11, 20, 23, 59))
                .build();
        when(versions.findById(VERSION_ID)).thenReturn(Optional.of(version));
        when(courseAccess.belongsToProfessor(OTHER_ID, COURSE_ID, ORG_ID)).thenReturn(true);
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
        when(clientProvider.getIfAvailable()).thenReturn(client);
        when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                .thenReturn(Optional.of(snapshot(ATTEMPT_ID, STUDENT_ID, COURSE_ID, 0, 1,
                        new AccountingLivesEffect("CONFIRMED", -1, "LIFE_DEDUCTED", -1, "LIFE_DEDUCTED", -1),
                        new AccountingCoinsEffect("CONFIRMED", new BigDecimal("15.00")),
                        new AccountingItemsEffect("CONFIRMED", List.of()),
                        accountNow(3))));

        AttemptEconomicBreakdownResponse professorResponse = query(true)
                .query(ATTEMPT_ID, OTHER_ID, ORG_ID, false, true);
        assertThat(professorResponse.source()).isEqualTo(EconomicBreakdownSource.ACCOUNTING);
        assertThat(professorResponse.lives().status()).isEqualTo(EconomicBlockStatus.CONFIRMED);
        assertThat(professorResponse.coins().netAmount()).isEqualByComparingTo("15.00");
        assertThat(professorResponse.accountNow()).isNull();

        AttemptEconomicBreakdownResponse adminResponse = query(true)
                .query(ATTEMPT_ID, OTHER_ID, ORG_ID, false, false);
        assertThat(adminResponse.source()).isEqualTo(EconomicBreakdownSource.ACCOUNTING);
        assertThat(adminResponse.lives().status()).isEqualTo(EconomicBlockStatus.CONFIRMED);
        assertThat(adminResponse.accountNow()).isNull();
    }

    @Test
    void cachesSuccessfulSnapshotWithinWindowRespectsZeroWindowAndDoesNotCacheFailures() {
        final Instant[] currentInstant = {NOW};
        Clock mutableClock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return currentInstant[0];
            }
        };
        MockEnvironment env = new MockEnvironment()
                .withProperty(EconomicOutcomeSnapshotCache.MIN_INTERVAL_PROPERTY, "30");
        AttemptEconomicBreakdownQuery cachedService = query(true, mutableClock, env);

        when(courseAccess.belongsToProfessor(OTHER_ID, COURSE_ID, ORG_ID)).thenReturn(true);
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
        when(clientProvider.getIfAvailable()).thenReturn(client);
        AccountingEconomicOutcomeResponse okSnapshot = snapshot(ATTEMPT_ID, STUDENT_ID, COURSE_ID, 0, 1,
                new AccountingLivesEffect("CONFIRMED", -1, "LIFE_DEDUCTED", -1, "LIFE_DEDUCTED", -1),
                new AccountingCoinsEffect("CONFIRMED", new BigDecimal("10.00")),
                new AccountingItemsEffect("CONFIRMED", List.of()),
                accountNow(3));

        // 1. Failure is not cached; next call within window still fetches from Accounting.
        when(client.fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(okSnapshot));

        AttemptEconomicBreakdownResponse failedFirst =
                cachedService.query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);
        assertThat(failedFirst.source()).isEqualTo(EconomicBreakdownSource.UNAVAILABLE);

        // 2. Subsequent student read fetches and caches; professor read within window reuses raw snapshot
        //    without calling Accounting again, and still masks account_now for the professor.
        AttemptEconomicBreakdownResponse studentRead =
                cachedService.query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);
        currentInstant[0] = NOW.plusSeconds(10);
        AttemptEconomicBreakdownResponse professorRead =
                cachedService.query(ATTEMPT_ID, OTHER_ID, ORG_ID, false, true);

        assertThat(studentRead.accountNow()).isNotNull();
        assertThat(professorRead.accountNow()).isNull();
        verify(client, times(2)).fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID);

        // 3. After the 30s window expires, Accounting is called again.
        currentInstant[0] = NOW.plusSeconds(31);
        cachedService.query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);
        verify(client, times(3)).fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID);

        // 4. With min-interval-seconds=0, every read calls Accounting.
        env.setProperty(EconomicOutcomeSnapshotCache.MIN_INTERVAL_PROPERTY, "0");
        cachedService.query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);
        cachedService.query(ATTEMPT_ID, STUDENT_ID, ORG_ID, true, false);
        verify(client, times(5)).fetchEconomicOutcome(ORG_ID, COURSE_ID, STUDENT_ID, ATTEMPT_ID);
    }
}
