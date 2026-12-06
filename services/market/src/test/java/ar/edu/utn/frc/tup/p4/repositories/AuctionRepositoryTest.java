package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.OptimisticLockException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.Limit;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Persistence contract shared by H2 and the real PostgreSQL subclass.
 */
@DataJpaTest
@DisplayName("Auction persistence and immutable delivery snapshots")
public class AuctionRepositoryTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 17, 12, 0);

    @Autowired
    private AuctionRepository repository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @ParameterizedTest
    @EnumSource(AuctionMode.class)
    void save_should_reloadCompleteAuction_when_eitherMode(AuctionMode mode) {
        AuctionEntity auction = auction(AuctionStatus.OPEN);
        auction.setMode(mode);
        auction.setScheduledStartAt(NOW.minusDays(1));
        auction.setFinalPhaseMinutes(30);
        auction.setBaseAmount(new BigDecimal("100.00"));
        auction.setMinIncrement(new BigDecimal("5.00"));
        auction.setFinalAmount(new BigDecimal("250.00"));

        AuctionEntity loaded = reload(auction);

        assertThat(loaded.getId()).isNotNull();
        assertThat(loaded.getMode()).isEqualTo(mode);
        assertThat(loaded.getCourseId()).isEqualTo("cohort-a");
        assertThat(loaded.getCreatedBy()).isEqualTo("professor-a");
        assertThat(loaded.getSourceOfferId()).isEqualTo(1L);
        assertThat(loaded.getScheduledStartAt()).isEqualTo(NOW.minusDays(1));
        assertThat(loaded.getStartsAt()).isEqualTo(NOW);
        assertThat(loaded.getEndsAt()).isEqualTo(NOW.plusHours(1));
        assertThat(loaded.getFinalPhaseMinutes()).isEqualTo(30);
        assertThat(loaded.getBaseAmount()).isEqualByComparingTo("100");
        assertThat(loaded.getMinIncrement()).isEqualByComparingTo("5");
        assertThat(loaded.getWinnerBidId()).isNull();
        assertThat(loaded.getFinalAmount()).isEqualByComparingTo("250");
        assertThat(loaded.getVersion()).isZero();
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(loaded.getUpdatedAt()).isNotNull();
        assertThat(loaded.getItemSnapshot()).isEqualTo(auction.getItemSnapshot());
    }

    @Test
    void winnerBidId_should_storeTheLongIdOfABidOfTheAuction() {
        AuctionEntity auction = repository.saveAndFlush(auction(AuctionStatus.OPEN));
        AuctionBidEntity bid = AuctionBidEntity.place(auction, "student-a", new BigDecimal("120.00"));
        entityManager.persist(bid);
        entityManager.flush();
        auction.setWinnerBidId(bid.getId());

        AuctionEntity loaded = reload(auction);

        assertThat(loaded.getWinnerBidId()).isEqualTo(bid.getId());
    }

    @ParameterizedTest
    @MethodSource("prizeOffers")
    void snapshot_should_surviveCatalogAndTemplateEdits_when_reloaded(CourseCatalogOfferEntity offer) {
        BoostMode originalMode = offer.getBoostMode();
        BaseTemplateEntity template = BaseTemplateEntity.builder()
                .templateId(offer.getTemplateId()).itemType(offer.getItemType())
                .name("Original template").defaultCoinPrice(100).defaultCharges(99).build();
        entityManager.persist(template);
        offer.setId(null);
        entityManager.persist(offer);
        entityManager.flush();
        AuctionItemSnapshot expected = AuctionItemSnapshot.fromOffer(offer);
        AuctionEntity auction = auction(AuctionStatus.OPEN);
        auction.setSourceOfferId(offer.getId());
        auction.setItemSnapshot(expected);
        UUID id = reload(auction).getId();

        CourseCatalogOfferEntity source = entityManager.find(CourseCatalogOfferEntity.class, offer.getId());
        source.setCustomName("Changed offer");
        source.setCharges(19);
        source.setMultiplier(new BigDecimal("3.50"));
        source.setAttempts(20);
        source.setDurationMinutes(999);
        source.setBoostMode(BoostMode.TTL);
        source.setConsumptionRule(ConsumptionRule.ALWAYS_CONSUME);
        source.setApplicableChallenges(ChallengeApplicability.ALL);
        BaseTemplateEntity sourceTemplate = entityManager.find(BaseTemplateEntity.class, template.getId());
        sourceTemplate.setName("Changed template");
        sourceTemplate.setDefaultCharges(88);
        entityManager.flush();
        entityManager.clear();

        AuctionItemSnapshot actual = repository.findById(id).orElseThrow().getItemSnapshot();
        assertThat(actual).isEqualTo(expected);
        assertThat(actual.getItemName()).isEqualTo("Original prize");
        assertThat(actual.getItemDescription()).isEqualTo("Original description");
        assertThat(actual.getTemplateId()).isEqualTo(offer.getTemplateId());
        assertThat(actual.getItemType()).isEqualTo(offer.getItemType());
        if (offer.getItemType() == ItemType.SHIELD) {
            assertThat(actual.getCharges()).isEqualTo(6);
            assertThat(actual.getApplicableChallenges()).isEqualTo(ChallengeApplicability.ALL);
        } else {
            assertThat(actual.getMultiplier()).isEqualByComparingTo("2.25");
            assertThat(actual.getBoostMode()).isEqualTo(originalMode);
            assertThat(actual.getConsumptionRule()).isEqualTo(originalMode == BoostMode.PER_EXAM
                    ? ConsumptionRule.CONSUME_ON_PASS_ONLY : null);
            assertThat(actual.getDurationMinutes()).isEqualTo(originalMode == BoostMode.TTL ? 90 : null);
            assertThat(actual.getAttempts()).isEqualTo(originalMode == BoostMode.PER_EXAM ? 4 : null);
        }
        CourseCatalogOfferEntity unchangedStock = entityManager.find(CourseCatalogOfferEntity.class, offer.getId());
        assertThat(unchangedStock.getAvailableStock()).isEqualTo(4);
        assertThat(unchangedStock.getTotalStock()).isEqualTo(7);
        assertThat(unchangedStock.getUnitsSold()).isEqualTo(3);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"DRAFT", "SCHEDULED", "CANCELLED"})
    void save_should_allowMissingSnapshot_when_beforeOpening(AuctionStatus status) {
        AuctionEntity auction = auction(status);
        auction.setItemSnapshot(null);
        auction.setStartsAt(null);
        auction.setEndsAt(null);

        assertThat(reload(auction).getItemSnapshot()).isNull();
    }

    @Test
    void save_should_reloadOpenResolvedLot_withoutOfferProvenance() {
        AuctionEntity auction = auction(AuctionStatus.OPEN);
        auction.setSourceOfferId(null);
        BaseTemplateEntity template = BaseTemplateEntity.builder()
                .templateId("standalone-shield").itemType(ItemType.SHIELD)
                .name("Standalone shield").defaultCoinPrice(100)
                .defaultCharges(2).defaultApplicableChallenges(ChallengeApplicability.ALL)
                .build();
        AuctionItemSnapshot resolved = AuctionItemSnapshot.fromTemplate(template);
        auction.setItemSnapshot(resolved);

        AuctionEntity loaded = reload(auction);

        assertThat(loaded.getSourceOfferId()).isNull();
        assertThat(loaded.getItemSnapshot()).isEqualTo(resolved);
        assertThat(loaded.isSnapshotFrozen()).isTrue();
    }

    @Test
    void historicalDraft_should_remainReadableAndCancellable_withIncompleteLot() {
        AuctionEntity draft = auction(AuctionStatus.DRAFT);
        draft.setSourceOfferId(null);
        draft.setItemSnapshot(shield().toBuilder().charges(null).build());

        AuctionEntity loaded = reload(draft);
        loaded.setStatus(AuctionStatus.CANCELLED);

        AuctionEntity cancelled = reload(loaded);
        assertThat(cancelled.getItemSnapshot().getCharges()).isNull();
        assertThat(cancelled.getSourceOfferId()).isNull();
        assertThat(cancelled.isSnapshotFrozen()).isFalse();
    }

    @Test
    void lifecycle_should_persistDraftThenScheduledThenOpen_withoutLosingTheSchedule() {
        AuctionEntity draft = auction(AuctionStatus.DRAFT);
        draft.setItemSnapshot(null);
        AuctionEntity savedDraft = reload(draft);
        assertThat(savedDraft.getStatus()).isEqualTo(AuctionStatus.DRAFT);
        assertThat(savedDraft.getScheduledStartAt()).isNull();

        savedDraft.schedule(NOW.plusDays(2));
        AuctionEntity scheduled = reload(savedDraft);
        assertThat(scheduled.getStatus()).isEqualTo(AuctionStatus.SCHEDULED);
        assertThat(scheduled.getScheduledStartAt()).isEqualTo(NOW.plusDays(2));
        assertThat(scheduled.isSnapshotFrozen()).isFalse();
        assertThat(scheduled.getVersion()).isEqualTo(1L);

        scheduled.setItemSnapshot(shield());
        scheduled.transitionTo(AuctionStatus.OPEN);
        AuctionEntity opened = reload(scheduled);
        assertThat(opened.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(opened.getScheduledStartAt()).isEqualTo(NOW.plusDays(2));
        assertThat(opened.isSnapshotFrozen()).isTrue();
        assertThat(opened.getVersion()).isEqualTo(2L);
    }

    @Test
    void draft_should_persistDuration_andRevisedPreparation() {
        AuctionEntity draft = auction(AuctionStatus.DRAFT);
        draft.setStartsAt(null);
        draft.setEndsAt(null);
        draft.setDurationMinutes(90);
        AuctionEntity saved = reload(draft);
        assertThat(saved.getDurationMinutes()).isEqualTo(90);

        saved.revise(new AuctionEntity.Preparation(AuctionMode.BLIND, 120, null, null, new BigDecimal("7.00"), true,
                true));
        AuctionEntity revised = reload(saved);

        assertThat(revised.getMode()).isEqualTo(AuctionMode.BLIND);
        assertThat(revised.getDurationMinutes()).isEqualTo(120);
        assertThat(revised.getFinalPhaseMinutes()).isNull();
        assertThat(revised.getBaseAmount()).isEqualByComparingTo("7");
        assertThat(revised.isLosingBidsPay()).isTrue();
        assertThat(revised.isAllowRebidAfterWithdrawal()).isTrue();
        assertThat(revised.getVersion()).isEqualTo(1L);
    }

    @Test
    void save_should_persistAllowRebidAsFalse_when_neverSet() {
        AuctionEntity saved = reload(auction(AuctionStatus.DRAFT));

        assertThat(saved.isAllowRebidAfterWithdrawal()).isFalse();
    }

    @Test
    void update_should_rejectAllowRebidChange_when_auctionIsOpen() {
        AuctionEntity opened = reload(auction(AuctionStatus.OPEN));
        opened.setAllowRebidAfterWithdrawal(true);

        assertThatThrownBy(() -> repository.flush())
                .hasRootCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    void save_should_persistLosingBidsPayAsFalse_when_neverSet() {
        AuctionEntity saved = reload(auction(AuctionStatus.DRAFT));

        assertThat(saved.isLosingBidsPay()).isFalse();
    }

    @Test
    void update_should_rejectLosingBidsPayChange_when_auctionIsOpen() {
        AuctionEntity opened = reload(auction(AuctionStatus.OPEN));
        opened.setLosingBidsPay(true);

        assertThatThrownBy(() -> repository.flush())
                .hasRootCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    void update_should_rejectPreparationChange_when_auctionIsOpen() {
        AuctionEntity opened = reload(auction(AuctionStatus.OPEN));
        opened.setBaseAmount(new BigDecimal("99.00"));

        assertThatThrownBy(() -> repository.flush())
                .hasRootCauseInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest(name = "{0} -> {1} is rejected on flush")
    @MethodSource("undefinedPersistedTransitions")
    void update_should_rejectUndefinedTransition_when_statusIsSetDirectly(AuctionStatus from, AuctionStatus to) {
        AuctionEntity loaded = reload(auction(from));
        loaded.setStatus(to);
        loaded.setScheduledStartAt(NOW.plusDays(1));

        assertThatThrownBy(() -> repository.flush())
                .hasRootCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    void save_should_rejectScheduled_when_startIsMissing() {
        AuctionEntity auction = auction(AuctionStatus.SCHEDULED);
        auction.setScheduledStartAt(null);

        assertThatThrownBy(() -> repository.saveAndFlush(auction))
                .hasRootCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    void update_should_rejectClearedStart_when_stillScheduled() {
        AuctionEntity loaded = reload(auction(AuctionStatus.SCHEDULED));
        loaded.setScheduledStartAt(null);

        assertThatThrownBy(() -> repository.flush())
                .hasRootCauseInstanceOf(IllegalStateException.class);
    }

    private static Stream<Arguments> undefinedPersistedTransitions() {
        return Stream.of(
                Arguments.of(AuctionStatus.SCHEDULED, AuctionStatus.DRAFT),
                Arguments.of(AuctionStatus.OPEN, AuctionStatus.SCHEDULED),
                Arguments.of(AuctionStatus.CANCELLED, AuctionStatus.SCHEDULED),
                Arguments.of(AuctionStatus.CANCELLED, AuctionStatus.DRAFT));
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"DRAFT", "SCHEDULED", "CANCELLED"},
            mode = EnumSource.Mode.EXCLUDE)
    void save_should_rejectMissingSnapshot_when_openOrLater(AuctionStatus status) {
        AuctionEntity auction = auction(status);
        auction.setItemSnapshot(null);

        assertThatThrownBy(() -> repository.saveAndFlush(auction))
                .hasRootCauseInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @MethodSource("incompletePrizes")
    void save_should_rejectIncompleteSnapshot_when_open(AuctionItemSnapshot incomplete) {
        AuctionEntity auction = auction(AuctionStatus.OPEN);
        auction.setItemSnapshot(incomplete);

        assertThatThrownBy(() -> repository.saveAndFlush(auction))
                .hasRootCauseInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"DRAFT", "SCHEDULED"})
    void save_should_freezePersistedDraft_when_opened(AuctionStatus initialStatus) {
        AuctionEntity draft = auction(initialStatus);
        draft.setItemSnapshot(null);
        AuctionEntity loaded = reload(draft);
        LocalDateTime created = loaded.getCreatedAt();
        loaded.setItemSnapshot(shield());
        loaded.setStatus(AuctionStatus.OPEN);

        AuctionEntity opened = reload(loaded);

        assertThat(opened.getItemSnapshot()).isEqualTo(shield());
        assertThat(opened.isSnapshotFrozen()).isTrue();
        assertThat(opened.getVersion()).isEqualTo(1L);
        assertThat(opened.getCreatedAt()).isEqualTo(created);
        assertThat(opened.getUpdatedAt()).isAfterOrEqualTo(created);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"OPEN", "CANCELLED", "DRAFT"})
    void snapshot_should_rejectReplacement_when_frozenAndReloaded(AuctionStatus nextStatus) {
        AuctionEntity loaded = reload(auction(AuctionStatus.OPEN));
        loaded.setStatus(nextStatus);
        CourseCatalogOfferEntity changed = offer(ItemType.SHIELD, null);
        changed.setCharges(33);

        assertThatThrownBy(() -> loaded.setItemSnapshot(AuctionItemSnapshot.fromOffer(changed)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void snapshot_should_rejectRemoval_when_cancelledAfterOpening() {
        AuctionEntity opened = reload(auction(AuctionStatus.OPEN));
        opened.setStatus(AuctionStatus.CANCELLED);
        AuctionEntity cancelled = reload(opened);

        assertThatThrownBy(() -> cancelled.setItemSnapshot(null))
                .isInstanceOf(IllegalStateException.class);
        assertThat(reload(cancelled).getItemSnapshot()).isEqualTo(shield());
    }

    @Test
    void snapshot_should_rejectChangedOrigin_when_frozen() {
        AuctionEntity loaded = reload(auction(AuctionStatus.OPEN));
        loaded.setSourceOfferId(99L);

        assertThatThrownBy(() -> repository.flush())
                .hasRootCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    void provenance_should_rejectChange_when_scheduledAuctionIsReloaded() {
        AuctionEntity loaded = reload(auction(AuctionStatus.SCHEDULED));
        loaded.setSourceOfferId(99L);

        assertThatThrownBy(() -> repository.flush())
                .hasRootCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("A draft may move its lot to another source offer (tpi-market#450)")
    void provenance_should_change_when_draftIsReloaded() {
        AuctionEntity loaded = reload(auction(AuctionStatus.DRAFT));
        loaded.setSourceOfferId(99L);

        repository.flush();
        entityManager.clear();

        assertThat(repository.findById(loaded.getId()).orElseThrow().getSourceOfferId()).isEqualTo(99L);
    }

    @Test
    void save_should_rejectMergeReplacement_when_detachedObjectClaimsDraft() {
        AuctionEntity existing = reload(auction(AuctionStatus.OPEN));
        UUID id = existing.getId();
        Long version = existing.getVersion();
        entityManager.clear();
        AuctionEntity detached = auction(AuctionStatus.DRAFT);
        // Emulate a persistence merge that bypasses application setter guards.
        org.springframework.test.util.ReflectionTestUtils.setField(detached, "id", id);
        org.springframework.test.util.ReflectionTestUtils.setField(detached, "version", version);
        detached.setItemSnapshot(null);

        assertThatThrownBy(() -> repository.saveAndFlush(detached))
                .hasRootCauseInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"MARKED_DESERTED", "EVALUATING_WINNER"})
    void close_should_persistClosingStateAndMoment_when_reloaded(AuctionStatus closing) {
        AuctionEntity auction = reload(auction(AuctionStatus.OPEN));
        LocalDateTime closedAt = auction.getEndsAt().plusSeconds(3);
        if (closing == AuctionStatus.MARKED_DESERTED) {
            auction.closeAsDeserted(closedAt);
        } else {
            auction.closeForWinnerEvaluation(closedAt);
        }

        AuctionEntity loaded = reload(auction);

        assertThat(loaded.getStatus()).isEqualTo(closing);
        assertThat(loaded.getClosedAt()).isEqualTo(closedAt);
        assertThat(loaded.getVersion()).isEqualTo(1L);
        assertThat(loaded.getItemSnapshot()).isEqualTo(auction.getItemSnapshot());
    }

    @Test
    void findOpen_should_filterTimeCourseAndState_and_orderByEndThenId() {
        AuctionEntity early = auction(AuctionStatus.OPEN);
        early.setEndsAt(NOW.plusMinutes(1));
        repository.save(early);
        AuctionEntity tieA = repository.save(auction(AuctionStatus.OPEN));
        AuctionEntity tieB = repository.save(auction(AuctionStatus.OPEN));
        AuctionEntity future = auction(AuctionStatus.OPEN);
        future.setStartsAt(NOW.plusSeconds(1));
        repository.save(future);
        AuctionEntity ended = auction(AuctionStatus.OPEN);
        ended.setStartsAt(NOW.minusHours(1));
        ended.setEndsAt(NOW);
        repository.save(ended);
        AuctionEntity other = auction(AuctionStatus.OPEN);
        other.setCourseId("cohort-b");
        repository.save(other);
        for (AuctionStatus status : AuctionStatus.values()) {
            if (status != AuctionStatus.OPEN) {
                repository.save(auction(status));
            }
        }
        repository.flush();
        entityManager.clear();
        // UUID textual order matches PostgreSQL's unsigned UUID byte ordering.
        List<UUID> ties = Stream.of(tieA.getId(), tieB.getId())
                .sorted(Comparator.comparing(UUID::toString)).toList();

        assertThat(repository.findOpenByCourseId(TestOrganizations.ORG_A, "cohort-a", NOW))
                .extracting(AuctionEntity::getId)
                .containsExactly(early.getId(), ties.get(0), ties.get(1));
        assertThat(repository.findOpenByCourseId(TestOrganizations.ORG_A, "cohort-missing", NOW)).isEmpty();
    }

    @Test
    @DisplayName("the cohort archive locks only the open auctions of its organization and course")
    void findByOrganizationIdAndCourseIdAndStatusForUpdate_should_scopeByOrganizationCourseAndState() {
        AuctionEntity mine = repository.save(auction(AuctionStatus.OPEN));
        AuctionEntity otherOrganization = auction(AuctionStatus.OPEN);
        otherOrganization.setOrganizationId(TestOrganizations.ORG_B);
        repository.save(otherOrganization);
        AuctionEntity otherCourse = auction(AuctionStatus.OPEN);
        otherCourse.setCourseId("cohort-b");
        repository.save(otherCourse);
        repository.save(auction(AuctionStatus.CANCELLED));
        repository.flush();

        assertThat(repository.findByOrganizationIdAndCourseIdAndStatusForUpdate(
                TestOrganizations.ORG_A, "cohort-a", AuctionStatus.OPEN))
                .extracting(AuctionEntity::getId).containsExactly(mine.getId());
        assertThat(repository.findByOrganizationIdAndCourseIdAndStatusForUpdate(
                TestOrganizations.ORG_B, "cohort-a", AuctionStatus.OPEN))
                .extracting(AuctionEntity::getId).containsExactly(otherOrganization.getId());
    }

    @Test
    @DisplayName("the cohort archive locks the auctions of its organization and course in any of the given states")
    void findByOrganizationIdAndCourseIdAndStatusInForUpdate_should_scopeByOrganizationCourseAndStates() {
        AuctionEntity draft = repository.save(auction(AuctionStatus.DRAFT));
        AuctionEntity scheduled = repository.save(auction(AuctionStatus.SCHEDULED));
        AuctionEntity open = repository.save(auction(AuctionStatus.OPEN));
        repository.save(auction(AuctionStatus.EVALUATING_WINNER));
        repository.save(auction(AuctionStatus.CANCELLED));
        AuctionEntity otherOrganization = auction(AuctionStatus.OPEN);
        otherOrganization.setOrganizationId(TestOrganizations.ORG_B);
        repository.save(otherOrganization);
        AuctionEntity otherCourse = auction(AuctionStatus.DRAFT);
        otherCourse.setCourseId("cohort-b");
        repository.save(otherCourse);
        repository.flush();

        assertThat(repository.findByOrganizationIdAndCourseIdAndStatusInForUpdate(TestOrganizations.ORG_A,
                "cohort-a", EnumSet.of(AuctionStatus.DRAFT, AuctionStatus.SCHEDULED, AuctionStatus.OPEN)))
                .extracting(AuctionEntity::getId)
                .containsExactlyInAnyOrder(draft.getId(), scheduled.getId(), open.getId());
    }

    @Test
    @DisplayName("the organizations of a course are the distinct ones that own auctions in any state")
    void findOrganizationIdsByCourseId_should_returnTheDistinctOrganizationsOfAnyState() {
        repository.save(auction(AuctionStatus.OPEN));
        repository.save(auction(AuctionStatus.OPEN));
        AuctionEntity otherOrganization = auction(AuctionStatus.OPEN);
        otherOrganization.setOrganizationId(TestOrganizations.ORG_B);
        repository.save(otherOrganization);
        AuctionEntity cancelledElsewhere = auction(AuctionStatus.CANCELLED);
        UUID third = UUID.fromString("00000000-0000-4000-8000-000000000003");
        cancelledElsewhere.setOrganizationId(third);
        repository.save(cancelledElsewhere);
        AuctionEntity otherCourse = auction(AuctionStatus.OPEN);
        otherCourse.setCourseId("cohort-b");
        otherCourse.setOrganizationId(UUID.fromString("00000000-0000-4000-8000-000000000004"));
        repository.save(otherCourse);
        repository.flush();

        assertThat(repository.findOrganizationIdsByCourseId("cohort-a"))
                .containsExactlyInAnyOrder(TestOrganizations.ORG_A, TestOrganizations.ORG_B, third);
        assertThat(repository.findOrganizationIdsByCourseId("cohort-missing")).isEmpty();
    }

    @Test
    void findExpiredOpen_should_selectReachedOpenAuctionsOfEveryCourse_byEndThenId_upToTheLimit() {
        AuctionEntity oldest = auction(AuctionStatus.OPEN);
        oldest.setEndsAt(NOW.minusHours(1));
        repository.save(oldest);
        AuctionEntity tieA = auction(AuctionStatus.OPEN);
        tieA.setEndsAt(NOW);
        repository.save(tieA);
        AuctionEntity tieB = auction(AuctionStatus.OPEN);
        tieB.setCourseId("cohort-b");
        tieB.setEndsAt(NOW);
        repository.save(tieB);
        AuctionEntity running = auction(AuctionStatus.OPEN);
        running.setEndsAt(NOW.plusNanos(1000));
        repository.save(running);
        for (AuctionStatus status : AuctionStatus.values()) {
            if (status != AuctionStatus.OPEN) {
                AuctionEntity other = auction(status);
                other.setEndsAt(NOW.minusDays(1));
                repository.save(other);
            }
        }
        repository.flush();
        entityManager.clear();
        // UUID textual order matches PostgreSQL's unsigned UUID byte ordering.
        List<UUID> ties = Stream.of(tieA.getId(), tieB.getId())
                .sorted(Comparator.comparing(UUID::toString)).toList();

        assertThat(repository.findExpiredOpen(NOW, Limit.of(10)))
                .extracting(AuctionEntity::getId)
                .containsExactly(oldest.getId(), ties.get(0), ties.get(1));
        assertThat(repository.findExpiredOpen(NOW, Limit.of(2)))
                .extracting(AuctionEntity::getId)
                .containsExactly(oldest.getId(), ties.get(0));
        assertThat(repository.findExpiredOpen(NOW.minusDays(2), Limit.of(10))).isEmpty();

        assertThat(repository.findExpiredOpenAfter(NOW, oldest.getEndsAt(), oldest.getId(), Limit.of(10)))
                .extracting(AuctionEntity::getId).containsExactly(ties.get(0), ties.get(1));
        assertThat(repository.findExpiredOpenAfter(NOW, NOW, ties.get(0), Limit.of(10)))
                .extracting(AuctionEntity::getId).containsExactly(ties.get(1));
        assertThat(repository.findExpiredOpenAfter(NOW, NOW, ties.get(1), Limit.of(10))).isEmpty();
    }

    @Test
    void findExpiredOpenAfter_should_continue_when_theCursorRowWasClosedOrRemoved() {
        AuctionEntity cursorRow = auction(AuctionStatus.OPEN);
        cursorRow.setEndsAt(NOW.minusMinutes(2));
        repository.save(cursorRow);
        AuctionEntity closedLater = auction(AuctionStatus.OPEN);
        closedLater.setEndsAt(NOW.minusMinutes(1));
        repository.save(closedLater);
        AuctionEntity next = auction(AuctionStatus.OPEN);
        next.setEndsAt(NOW);
        repository.save(next);
        repository.flush();
        LocalDateTime cursorEnd = cursorRow.getEndsAt();
        UUID cursorId = cursorRow.getId();
        repository.delete(cursorRow);
        closedLater.closeAsDeserted(NOW);
        repository.saveAndFlush(closedLater);
        entityManager.clear();

        assertThat(repository.findExpiredOpenAfter(NOW, cursorEnd, cursorId, Limit.of(10)))
                .extracting(AuctionEntity::getId).containsExactly(next.getId());
    }

    @Test
    void findAwaitingWinnerEvaluation_should_selectUnregisteredEvaluations_byClosingThenId_upToTheBound() {
        AuctionEntity oldest = evaluating(NOW.minusHours(1));
        AuctionEntity tieA = evaluating(NOW);
        AuctionEntity tieB = evaluating(NOW);
        AuctionEntity resolvedOnly = evaluating(NOW.minusMinutes(5));
        resolve(resolvedOnly, false);
        AuctionEntity registered = evaluating(NOW.minusMinutes(4));
        resolve(registered, true);
        AuctionEntity closedAfterTheBound = evaluating(NOW.plusNanos(1000));
        for (AuctionStatus status : AuctionStatus.values()) {
            if (status != AuctionStatus.EVALUATING_WINNER) {
                AuctionEntity other = auction(status);
                other.setEndsAt(NOW.minusDays(1));
                repository.save(other);
            }
        }
        repository.flush();
        entityManager.clear();
        List<UUID> ties = Stream.of(tieA.getId(), tieB.getId())
                .sorted(Comparator.comparing(UUID::toString)).toList();

        assertThat(repository.findAwaitingWinnerEvaluation(NOW, Limit.of(10)))
                .extracting(AuctionEntity::getId)
                .containsExactly(oldest.getId(), resolvedOnly.getId(), ties.get(0), ties.get(1));
        assertThat(repository.findAwaitingWinnerEvaluation(NOW, Limit.of(2)))
                .extracting(AuctionEntity::getId).containsExactly(oldest.getId(), resolvedOnly.getId());
        assertThat(repository.findAwaitingWinnerEvaluation(NOW.minusDays(2), Limit.of(10))).isEmpty();
        assertThat(repository.findAwaitingWinnerEvaluation(NOW.plusSeconds(1), Limit.of(10)))
                .extracting(AuctionEntity::getId).contains(closedAfterTheBound.getId()).doesNotContain(
                        registered.getId());

        assertThat(repository.findAwaitingWinnerEvaluationAfter(NOW, oldest.getClosedAt(), oldest.getId(),
                Limit.of(10))).extracting(AuctionEntity::getId)
                .containsExactly(resolvedOnly.getId(), ties.get(0), ties.get(1));
        assertThat(repository.findAwaitingWinnerEvaluationAfter(NOW, NOW, ties.get(0), Limit.of(10)))
                .extracting(AuctionEntity::getId).containsExactly(ties.get(1));
        assertThat(repository.findAwaitingWinnerEvaluationAfter(NOW, NOW, ties.get(1), Limit.of(10))).isEmpty();
    }

    @Test
    void version_should_rejectSecondWriter_when_bothReadSameVersion() {
        UUID id;
        try (EntityManager setup = entityManagerFactory.createEntityManager()) {
            setup.getTransaction().begin();
            AuctionEntity auction = auction(AuctionStatus.OPEN);
            setup.persist(auction);
            setup.getTransaction().commit();
            id = auction.getId();
        }
        try (EntityManager first = entityManagerFactory.createEntityManager();
             EntityManager second = entityManagerFactory.createEntityManager()) {
            first.getTransaction().begin();
            second.getTransaction().begin();
            AuctionEntity firstCopy = first.find(AuctionEntity.class, id);
            AuctionEntity secondCopy = second.find(AuctionEntity.class, id);
            firstCopy.setFinalAmount(new BigDecimal("10"));
            secondCopy.setFinalAmount(new BigDecimal("20"));
            first.getTransaction().commit();
            assertThatThrownBy(second::flush).isInstanceOf(OptimisticLockException.class);
            second.getTransaction().rollback();
        } finally {
            try (EntityManager cleanup = entityManagerFactory.createEntityManager()) {
                cleanup.getTransaction().begin();
                cleanup.remove(cleanup.find(AuctionEntity.class, id));
                cleanup.getTransaction().commit();
            }
        }
    }

    private AuctionEntity evaluating(LocalDateTime closedAt) {
        AuctionEntity auction = auction(AuctionStatus.OPEN);
        auction.setEndsAt(closedAt);
        auction.closeForWinnerEvaluation(closedAt);
        return repository.save(auction);
    }

    private void resolve(AuctionEntity auction, boolean registered) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, "student-a", BigDecimal.TEN);
        bid.setStatus(AuctionBidStatus.ACTIVE);
        entityManager.persist(bid);
        entityManager.flush();
        AuctionWinnerResolutionEntity resolution = AuctionWinnerResolutionEntity.direct(ORG_A, auction.getId(),
                bid.getId(), BigDecimal.TEN, NOW);
        if (registered) {
            resolution.markSettlementRegistered(NOW);
        }
        entityManager.persist(resolution);
    }

    @Test
    void findByOrganizationIdAndIdAndCourseIdForUpdate_should_returnOnlyTheAuctionOfThatCourse() {
        AuctionEntity saved = repository.saveAndFlush(auction(AuctionStatus.OPEN));
        entityManager.clear();

        assertThat(repository.findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, saved.getId(), "cohort-a"))
                .map(AuctionEntity::getId).contains(saved.getId());
        assertThat(repository.findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, saved.getId(), "cohort-b"))
                .isEmpty();
        assertThat(repository.findByOrganizationIdAndIdAndCourseIdForUpdate(TestOrganizations.ORG_B, saved.getId(),
                "cohort-a")).isEmpty();
    }

    private AuctionEntity reload(AuctionEntity auction) {
        AuctionEntity saved = repository.saveAndFlush(auction);
        UUID id = saved.getId();
        entityManager.clear();
        return repository.findById(id).orElseThrow();
    }

    private static AuctionEntity auction(AuctionStatus status) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId("cohort-a");
        auction.setCreatedBy("professor-a");
        auction.setSourceOfferId(1L);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(status);
        if (status == AuctionStatus.SCHEDULED) {
            auction.setScheduledStartAt(NOW.plusDays(1));
        }
        auction.setStartsAt(NOW);
        auction.setEndsAt(NOW.plusHours(1));
        auction.setItemSnapshot(shield());
        return auction;
    }

    private static AuctionItemSnapshot shield() {
        return AuctionItemSnapshot.fromOffer(offer(ItemType.SHIELD, null));
    }

    private static Stream<CourseCatalogOfferEntity> prizeOffers() {
        return Stream.of(offer(ItemType.SHIELD, null),
                offer(ItemType.BOOST_XP, BoostMode.PER_EXAM),
                offer(ItemType.BOOST_COINS, BoostMode.PER_EXAM),
                offer(ItemType.BOOST_XP, BoostMode.TTL),
                offer(ItemType.BOOST_COINS, BoostMode.TTL));
    }

    private static Stream<AuctionItemSnapshot> incompletePrizes() {
        AuctionItemSnapshot exam = AuctionItemSnapshot.fromOffer(offer(ItemType.BOOST_XP, BoostMode.PER_EXAM));
        AuctionItemSnapshot ttl = AuctionItemSnapshot.fromOffer(offer(ItemType.BOOST_COINS, BoostMode.TTL));
        return Stream.of(shield().toBuilder().templateId(null).build(),
                shield().toBuilder().itemName(" ").build(),
                shield().toBuilder().itemType(null).build(),
                shield().toBuilder().charges(null).build(),
                shield().toBuilder().applicableChallenges(null).build(),
                exam.toBuilder().multiplier(null).build(),
                exam.toBuilder().boostMode(null).build(),
                exam.toBuilder().attempts(null).build(),
                exam.toBuilder().consumptionRule(null).build(),
                ttl.toBuilder().durationMinutes(null).build(),
                ttl.toBuilder().multiplier(null).build());
    }

    private static CourseCatalogOfferEntity offer(ItemType itemType, BoostMode mode) {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(1L).courseId("cohort-a").templateId("tpl-test").itemType(itemType)
                .customName("Original prize").customDescription("Original description")
                .coinPrice(100).active(true).deleted(false)
                .totalStock(7).availableStock(4).unitsSold(3)
                .charges(itemType == ItemType.SHIELD ? 6 : null)
                .applicableChallenges(itemType == ItemType.SHIELD ? ChallengeApplicability.ALL : null)
                .multiplier(mode == null ? null : new BigDecimal("2.25")).boostMode(mode)
                .durationMinutes(mode == BoostMode.TTL ? 90 : null)
                .attempts(mode == BoostMode.PER_EXAM ? 4 : null)
                .consumptionRule(mode == BoostMode.PER_EXAM ? ConsumptionRule.CONSUME_ON_PASS_ONLY : null)
                .build();
    }
}
