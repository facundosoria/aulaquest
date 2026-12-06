package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyNpsSummary;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveyNpsSummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveyAnswered;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveySummaryClosed;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.NpsCounts;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.SurveyCsatCounts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertThrows;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link SurveyIngestionServiceImpl}.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("SurveyIngestionServiceImpl unit tests")
class SurveyIngestionServiceImplTest {

    @Mock
    private SurveySummaryRepository repository;

    @Mock
    private SurveyNpsSummaryRepository npsRepository;

    @Mock
    private TenantContext tenantContext;

    private SurveyIngestionServiceImpl ingestionService;

    @BeforeEach
    void setUp() {
        ingestionService = new SurveyIngestionServiceImpl(repository, npsRepository, tenantContext);
    }

    @Test
    @DisplayName("record with null answer does nothing")
    void record_whenAnswerIsNull_doesNothing() {
        // GIVEN
        SurveyAnswered answered = null;

        // WHEN
        ingestionService.record(answered);

        // THEN
        verifyNoInteractions(repository, npsRepository, tenantContext);
    }

    @Test
    @DisplayName("record with null courseId or dimension does nothing")
    void record_whenCourseOrDimensionNull_doesNothing() {
        // GIVEN
        SurveyAnswered nullCourse = new SurveyAnswered(null, SurveyDimension.COURSE, 5, false);
        SurveyAnswered nullDim = new SurveyAnswered("COH-1", null, 5, false);

        // WHEN
        ingestionService.record(nullCourse);
        ingestionService.record(nullDim);

        // THEN
        verifyNoInteractions(repository, npsRepository, tenantContext);
    }

    @Test
    @DisplayName("record when valid star answer invokes atomic upsert on repository")
    void record_whenValidStarAnswer_invokesUpsertAnswer() {
        // GIVEN
        SurveyAnswered answered = new SurveyAnswered("COH-1", SurveyDimension.COURSE, 5, false).withOrganizationId(TestOrganizations.ORGANIZATION_ID);

        // WHEN
        ingestionService.record(answered);

        // THEN
        InOrder inOrder = inOrder(tenantContext, repository);
        inOrder.verify(tenantContext).apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
        inOrder.verify(repository).upsertAnswer(answered);
    }

    @Test
    @DisplayName("record when abstention answer invokes atomic upsert on repository")
    void record_whenAbstentionAnswer_invokesUpsertAnswer() {
        // GIVEN
        SurveyAnswered answered = new SurveyAnswered("COH-2", SurveyDimension.CONTENT, 0, true).withOrganizationId(TestOrganizations.ORGANIZATION_ID);

        // WHEN
        ingestionService.record(answered);

        // THEN
        InOrder inOrder = inOrder(tenantContext, repository);
        inOrder.verify(tenantContext).apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
        inOrder.verify(repository).upsertAnswer(answered);
    }

    @Test
    @DisplayName("record rejects an answer without organization instead of assigning one")
    void record_whenAnswerHasNoOrganization_isRejected() {
        // GIVEN
        SurveyAnswered answered = new SurveyAnswered("COH-4", SurveyDimension.COURSE, 5, false);

        // WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> ingestionService.record(answered));
        verifyNoInteractions(repository);
    }

    @Test
    @DisplayName("record when survey is closed returns 0 affected rows and completes normally")
    void record_whenSurveyIsClosed_completesNormally() {
        // GIVEN
        SurveyAnswered answered = new SurveyAnswered("COH-3", SurveyDimension.COURSE, 4, false).withOrganizationId(TestOrganizations.ORGANIZATION_ID);
        when(repository.upsertAnswer(answered)).thenReturn(0);

        // WHEN
        ingestionService.record(answered);

        // THEN
        InOrder inOrder = inOrder(tenantContext, repository);
        inOrder.verify(tenantContext).apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
        inOrder.verify(repository).upsertAnswer(answered);
    }

    @Test
    @DisplayName("recordClosed: when survey is already closed, ignores event and registers warning (R5, A6)")
    void recordClosed_whenAlreadyClosed_ignoresAndDoesNotSave() {
        // GIVEN
        UUID orgId = UUID.randomUUID();
        SurveySummary closedRow = new SurveySummary("COH-CLOSED", SurveyDimension.COURSE, orgId,
                1, 2, 3, 4, 5, 0, true, null, null);
        when(repository.findByCourseIdAndDimension("COH-CLOSED", SurveyDimension.COURSE))
                .thenReturn(Optional.of(closedRow));

        SurveySummaryClosed event = new SurveySummaryClosed("COH-CLOSED", orgId, 50, 40,
                new SurveyCsatCounts(10, 10, 10, 10, 10, 0),
                new NpsCounts(0, 0, 0, 0, 0, 0, 0, 0, 20, 20));

        // WHEN
        ingestionService.recordClosed(event);

        // THEN
        verify(tenantContext).apply(ReportScope.forOrganization(orgId));
        verify(repository, never()).save(any());
        verify(npsRepository, never()).save(any());
    }

    @Test
    @DisplayName("recordClosed: new course replaces and saves both CSAT and NPS aggregates")
    void recordClosed_whenNewCourse_savesBothSummaryAndNps() {
        // GIVEN
        UUID orgId = UUID.randomUUID();
        when(repository.findByCourseIdAndDimension("COH-NEW", SurveyDimension.COURSE))
                .thenReturn(Optional.empty());
        when(npsRepository.findByOrganizationIdAndCourseId(orgId, "COH-NEW"))
                .thenReturn(Optional.empty());

        SurveySummaryClosed event = new SurveySummaryClosed("COH-NEW", orgId, 40, 31,
                new SurveyCsatCounts(1, 2, 5, 12, 8, 3),
                new NpsCounts(0, 0, 1, 0, 1, 4, 4, 6, 8, 7));

        // WHEN
        ingestionService.recordClosed(event);

        // THEN
        ArgumentCaptor<SurveySummary> summaryCaptor = ArgumentCaptor.forClass(SurveySummary.class);
        verify(repository).save(summaryCaptor.capture());
        SurveySummary savedSummary = summaryCaptor.getValue();
        assertThat(savedSummary.getCourseId()).isEqualTo("COH-NEW");
        assertThat(savedSummary.getEligibleStudents()).isEqualTo(40);
        assertThat(savedSummary.getSubmissions()).isEqualTo(31);
        assertThat(savedSummary.getOneStar()).isEqualTo(1);
        assertThat(savedSummary.getFiveStars()).isEqualTo(8);
        assertThat(savedSummary.getAbstentions()).isEqualTo(3);
        assertThat(savedSummary.isSurveyClosed()).isTrue();

        ArgumentCaptor<SurveyNpsSummary> npsCaptor = ArgumentCaptor.forClass(SurveyNpsSummary.class);
        verify(npsRepository).save(npsCaptor.capture());
        SurveyNpsSummary savedNps = npsCaptor.getValue();
        assertThat(savedNps.getCourseId()).isEqualTo("COH-NEW");
        assertThat(savedNps.getScore3()).isEqualTo(1);
        assertThat(savedNps.getScore9()).isEqualTo(8);
        assertThat(savedNps.getScore10()).isEqualTo(7);
    }

    @Test
    @DisplayName("recordClosed: an event without CSAT block keeps the counts the open survey already has")
    void recordClosed_whenCsatOmitted_keepsAccumulatedCounts() {
        // GIVEN
        UUID orgId = UUID.randomUUID();
        SurveySummary openRow = new SurveySummary("COH-OPEN", SurveyDimension.COURSE, orgId,
                1, 2, 3, 4, 5, 6, false, null, null);
        when(repository.findByCourseIdAndDimension("COH-OPEN", SurveyDimension.COURSE))
                .thenReturn(Optional.of(openRow));
        SurveySummaryClosed event = new SurveySummaryClosed("COH-OPEN", orgId, 40, 31, null, null);

        // WHEN
        ingestionService.recordClosed(event);

        // THEN
        ArgumentCaptor<SurveySummary> captor = ArgumentCaptor.forClass(SurveySummary.class);
        verify(repository).save(captor.capture());
        SurveySummary saved = captor.getValue();
        assertThat(saved.getOneStar()).isEqualTo(1);
        assertThat(saved.getThreeStars()).isEqualTo(3);
        assertThat(saved.getFiveStars()).isEqualTo(5);
        assertThat(saved.getAbstentions()).isEqualTo(6);
        assertThat(saved.getSubmissions()).isEqualTo(31);
        assertThat(saved.isSurveyClosed()).isTrue();
        verify(npsRepository, never()).save(any());
    }
}
