package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateCommittedEvent;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersion;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProvisionedBaselineBackfillTest {

    private static final String MAIN_SHA = "a".repeat(40);
    private static final String TESTS_SHA = "b".repeat(40);

    private final PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);
    private final TemplateWriteCoordinator coordinator = mock(TemplateWriteCoordinator.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final ProvisionedBaselineBackfill backfill =
            new ProvisionedBaselineBackfill(challenges, coordinator, events);

    @Test
    void seedsTheMainAndTestsShasAndRequestsTheBaselinesOfEachUnversionedChallenge() {
        page("", List.of(new UnversionedTemplate("c-1", MAIN_SHA, TESTS_SHA)));
        when(coordinator.recordProvisionedBaseline(any(), any())).thenReturn(Optional.of(mock(TemplateVersion.class)));

        assertThat(backfill.backfill()).isEqualTo(1);

        verify(coordinator).recordProvisionedBaseline("c-1",
                new TemplateRefMap(Map.of("refs/heads/main", MAIN_SHA, "refs/heads/tests", TESTS_SHA)));
        verify(events).publishEvent(new TemplateCommittedEvent("c-1"));
    }

    @Test
    void aChallengeWithoutTestsShaRecordsOnlyItsMainBranch() {
        page("", List.of(new UnversionedTemplate("c-1", MAIN_SHA, null)));
        when(coordinator.recordProvisionedBaseline(any(), any())).thenReturn(Optional.of(mock(TemplateVersion.class)));

        backfill.backfill();

        verify(coordinator).recordProvisionedBaseline("c-1", new TemplateRefMap(Map.of("refs/heads/main", MAIN_SHA)));
    }

    @Test
    void aChallengeHeldByAPendingWriteIsLeftForItsSaveAndRequestsNothing() {
        page("", List.of(new UnversionedTemplate("c-1", MAIN_SHA, TESTS_SHA)));
        when(coordinator.recordProvisionedBaseline(any(), any())).thenReturn(Optional.empty());

        assertThat(backfill.backfill()).isZero();

        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    void aFailingChallengeNeverStopsTheOthers() {
        // A short legacy sha is refused by the ref map; the next challenge is still seeded.
        page("", List.of(new UnversionedTemplate("c-1", "abc123", null),
                new UnversionedTemplate("c-2", MAIN_SHA, null)));
        when(coordinator.recordProvisionedBaseline(eq("c-2"), any()))
                .thenReturn(Optional.of(mock(TemplateVersion.class)));

        assertThat(backfill.backfill()).isEqualTo(1);

        verify(events).publishEvent(new TemplateCommittedEvent("c-2"));
        verify(events, never()).publishEvent(new TemplateCommittedEvent("c-1"));
    }

    @Test
    void pagesAfterTheLastIdReadUntilAShortPage() {
        List<UnversionedTemplate> full = new ArrayList<>();
        for (int i = 0; i < ProvisionedBaselineBackfill.PAGE_SIZE; i++) {
            full.add(new UnversionedTemplate(String.format("c-%03d", i), MAIN_SHA, null));
        }
        String last = full.getLast().challengeId();
        page("", full);
        page(last, List.of(new UnversionedTemplate("c-999", MAIN_SHA, null)));
        when(coordinator.recordProvisionedBaseline(any(), any())).thenReturn(Optional.of(mock(TemplateVersion.class)));

        assertThat(backfill.backfill()).isEqualTo(ProvisionedBaselineBackfill.PAGE_SIZE + 1);

        verify(challenges).findReadyWithoutTemplateVersion(ProvisioningStatus.READY, last,
                PageRequest.of(0, ProvisionedBaselineBackfill.PAGE_SIZE));
    }

    private void page(String afterId, List<UnversionedTemplate> rows) {
        when(challenges.findReadyWithoutTemplateVersion(ProvisioningStatus.READY, afterId,
                PageRequest.of(0, ProvisionedBaselineBackfill.PAGE_SIZE))).thenReturn(rows);
    }
}
