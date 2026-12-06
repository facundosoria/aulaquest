package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCallOrganization;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit coverage of the opening sweep (US-8394 T03, Task-8410): every due
 * auction is processed on its own, a failed or incomplete revalidation never
 * reaches the write transaction, a losing concurrent run is skipped
 * without failing the sweep, and each course's cutoff is resolved once per
 * sweep.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Auction opening sweep (US-8394 T03)")
class AuctionOpeningServiceImplTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 25, 9, 7);
    private static final LocalDateTime CUTOFF = LocalDateTime.of(2026, 11, 1, 3, 0);

    @Mock private AuctionRepository auctions;
    @Mock private CohortCutoffResolver cutoffs;
    @Mock private AuctionOpeningWriter writer;

    private AuctionOpeningServiceImpl service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-10-25T09:07:00Z"), ZoneOffset.UTC);
        service = new AuctionOpeningServiceImpl(auctions, cutoffs, writer, clock);
    }

    @Test
    void sweep_should_selectDueAuctionsAtTheClockInstant_and_openThemWithTheirStoredVersion() {
        AuctionEntity due = scheduled("course-a", 3L);
        when(auctions.findDueScheduled(NOW)).thenReturn(List.of(due));
        when(cutoffs.currentCutoff("course-a")).thenReturn(CUTOFF);
        when(writer.open(due.getId(), 3L, CUTOFF)).thenReturn(AuctionOpeningWriter.Outcome.OPENED);

        service.openDueAuctions();

        verify(writer).open(due.getId(), 3L, CUTOFF);
    }

    @Test
    void sweep_should_notOpen_when_theCohortIsDisabled() {
        AuctionEntity due = scheduled("course-off", 0L);
        when(auctions.findDueScheduled(NOW)).thenReturn(List.of(due));
        when(cutoffs.currentCutoff("course-off")).thenThrow(new CourseMarketDisabledException("course-off"));

        assertThatCode(service::openDueAuctions).doesNotThrowAnyException();

        verify(writer, never()).open(any(), anyLong(), any());
    }

    @Test
    void sweep_should_notOpen_when_cursosIsUnavailable() {
        AuctionEntity due = scheduled("course-down", 0L);
        when(auctions.findDueScheduled(NOW)).thenReturn(List.of(due));
        when(cutoffs.currentCutoff("course-down")).thenThrow(new CourseServiceUnavailableException());

        assertThatCode(service::openDueAuctions).doesNotThrowAnyException();

        verify(writer, never()).open(any(), anyLong(), any());
    }

    @Test
    void sweep_should_skipTheLoser_when_anotherRunOpenedTheAuctionFirst_and_continueWithTheNext() {
        AuctionEntity lost = scheduled("course-a", 0L);
        AuctionEntity next = scheduled("course-a", 0L);
        when(auctions.findDueScheduled(NOW)).thenReturn(List.of(lost, next));
        when(cutoffs.currentCutoff("course-a")).thenReturn(CUTOFF);
        when(writer.open(lost.getId(), 0L, CUTOFF)).thenThrow(
                new ObjectOptimisticLockingFailureException(AuctionEntity.class, lost.getId()));
        when(writer.open(next.getId(), 0L, CUTOFF)).thenReturn(AuctionOpeningWriter.Outcome.OPENED);

        assertThatCode(service::openDueAuctions).doesNotThrowAnyException();

        verify(writer).open(next.getId(), 0L, CUTOFF);
    }

    @Test
    void sweep_should_keepOpeningTheOthers_when_oneAuctionFails() {
        AuctionEntity failing = scheduled("course-broken", 0L);
        AuctionEntity healthy = scheduled("course-a", 0L);
        when(auctions.findDueScheduled(NOW)).thenReturn(List.of(failing, healthy));
        when(cutoffs.currentCutoff("course-broken")).thenThrow(new IllegalStateException("unexpected"));
        when(cutoffs.currentCutoff("course-a")).thenReturn(CUTOFF);
        when(writer.open(healthy.getId(), 0L, CUTOFF)).thenReturn(AuctionOpeningWriter.Outcome.OPENED);

        assertThatCode(service::openDueAuctions).doesNotThrowAnyException();

        verify(writer, never()).open(failing.getId(), 0L, CUTOFF);
        verify(writer).open(healthy.getId(), 0L, CUTOFF);
    }

    @Test
    void sweep_should_resolveEachCourseCutoffOncePerSweep_and_againOnTheNextSweep() {
        AuctionEntity first = scheduled("course-a", 0L);
        AuctionEntity other = scheduled("course-b", 1L);
        AuctionEntity second = scheduled("course-a", 2L);
        AuctionEntity third = scheduled("course-a", 3L);
        when(auctions.findDueScheduled(NOW)).thenReturn(List.of(first, other, second, third));
        when(cutoffs.currentCutoff("course-a")).thenReturn(CUTOFF);
        when(cutoffs.currentCutoff("course-b")).thenReturn(CUTOFF.minusDays(1));
        when(writer.open(any(), anyLong(), any())).thenReturn(AuctionOpeningWriter.Outcome.OPENED);

        service.openDueAuctions();

        verify(cutoffs, times(1)).currentCutoff("course-a");
        verify(cutoffs, times(1)).currentCutoff("course-b");
        verify(writer).open(first.getId(), 0L, CUTOFF);
        verify(writer).open(second.getId(), 2L, CUTOFF);
        verify(writer).open(third.getId(), 3L, CUTOFF);
        verify(writer).open(other.getId(), 1L, CUTOFF.minusDays(1));

        service.openDueAuctions();

        verify(cutoffs, times(2)).currentCutoff("course-a");
        verify(cutoffs, times(2)).currentCutoff("course-b");
    }

    @Test
    void sweep_should_keepEveryAuctionOfAFailingCourseScheduled_withOneLookup_and_openTheOtherCourses() {
        AuctionEntity disabled = scheduled("course-off", 0L);
        AuctionEntity down = scheduled("course-down", 0L);
        AuctionEntity broken = scheduled("course-broken", 0L);
        AuctionEntity healthy = scheduled("course-a", 0L);
        AuctionEntity disabledToo = scheduled("course-off", 0L);
        AuctionEntity downToo = scheduled("course-down", 0L);
        AuctionEntity brokenToo = scheduled("course-broken", 0L);
        when(auctions.findDueScheduled(NOW)).thenReturn(
                List.of(disabled, down, broken, healthy, disabledToo, downToo, brokenToo));
        when(cutoffs.currentCutoff("course-off")).thenThrow(new CourseMarketDisabledException("course-off"));
        when(cutoffs.currentCutoff("course-down")).thenThrow(new CourseServiceUnavailableException());
        when(cutoffs.currentCutoff("course-broken")).thenThrow(new IllegalStateException("unexpected"));
        when(cutoffs.currentCutoff("course-a")).thenReturn(CUTOFF);
        when(writer.open(healthy.getId(), 0L, CUTOFF)).thenReturn(AuctionOpeningWriter.Outcome.OPENED);

        assertThatCode(service::openDueAuctions).doesNotThrowAnyException();

        verify(cutoffs, times(1)).currentCutoff("course-off");
        verify(cutoffs, times(1)).currentCutoff("course-down");
        verify(cutoffs, times(1)).currentCutoff("course-broken");
        verify(writer).open(healthy.getId(), 0L, CUTOFF);
        verify(writer, times(1)).open(any(), anyLong(), any());
    }

    @Test
    void sweep_should_resolveTheCutoffOncePerOrganizationAndCourse_and_openEachAuctionWithItsOwnVersion() {
        AuctionEntity ofA = scheduled("course-shared", 1L);
        AuctionEntity otherOfA = scheduled("course-shared", 2L);
        AuctionEntity ofB = scheduled("course-shared", 3L);
        ofB.setOrganizationId(TestOrganizations.ORG_B);
        when(auctions.findDueScheduled(NOW)).thenReturn(List.of(ofA, otherOfA, ofB));
        when(cutoffs.currentCutoff("course-shared")).thenReturn(CUTOFF);
        when(writer.open(any(), anyLong(), any())).thenReturn(AuctionOpeningWriter.Outcome.OPENED);

        service.openDueAuctions();

        verify(cutoffs, times(2)).currentCutoff("course-shared");
        verify(writer).open(ofA.getId(), 1L, CUTOFF);
        verify(writer).open(otherOfA.getId(), 2L, CUTOFF);
        verify(writer).open(ofB.getId(), 3L, CUTOFF);
    }

    @Test
    void sweep_should_resolveEachCutoffAsTheOrganizationOfTheAuction_and_leaveNoBindingBehind() {
        AuctionEntity ofA = scheduled("course-shared", 1L);
        AuctionEntity ofB = scheduled("course-shared", 2L);
        ofB.setOrganizationId(TestOrganizations.ORG_B);
        when(auctions.findDueScheduled(NOW)).thenReturn(List.of(ofA, ofB));
        List<Optional<String>> boundOrganizations = new ArrayList<>();
        when(cutoffs.currentCutoff("course-shared")).thenAnswer(invocation -> {
            boundOrganizations.add(CourseCallOrganization.current());
            return CUTOFF;
        });
        when(writer.open(any(), anyLong(), any())).thenReturn(AuctionOpeningWriter.Outcome.OPENED);

        service.openDueAuctions();

        assertThat(boundOrganizations).containsExactly(
                Optional.of(TestOrganizations.ORG_A.toString()), Optional.of(TestOrganizations.ORG_B.toString()));
        assertThat(CourseCallOrganization.current()).isEmpty();
    }

    private static AuctionEntity scheduled(String courseId, long version) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        ReflectionTestUtils.setField(auction, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(auction, "version", version);
        auction.setCourseId(courseId);
        auction.setStatus(AuctionStatus.SCHEDULED);
        auction.setScheduledStartAt(NOW.minusMinutes(7));
        auction.setDurationMinutes(120);
        return auction;
    }
}
