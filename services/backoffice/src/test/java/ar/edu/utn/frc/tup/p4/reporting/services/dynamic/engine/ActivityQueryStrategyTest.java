package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentActivitySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentActivitySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.dynamic.AttemptEventRow;
import ar.edu.utn.frc.tup.p4.reporting.repositories.dynamic.ReportAttemptEventRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.challengeformat.ChallengeFormatProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension.COURSE;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension.RISK_LEVEL;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.RISK_DISTRIBUTION;
import static ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric.WEEKLY_ACTIVITY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ActivityQueryStrategyTest {

    private static final ZoneId CORDOBA = ZoneId.of("America/Argentina/Cordoba");

    /** September 2026 in Cordoba, as instants and as the query receives it. */
    private static final Instant START = Instant.parse("2026-09-01T03:00:00Z");

    private static final Instant END = Instant.parse("2026-10-01T03:00:00Z");

    private static final ReportPlan.Period SEPTEMBER = new ReportPlan.Period(LocalDate.of(2026, 9, 1),
            LocalDate.of(2026, 9, 30), START, END, CORDOBA);

    private static final OffsetDateTime INSIDE = OffsetDateTime.of(2026, 9, 10, 15, 0, 0, 0, ZoneOffset.UTC);

    @Mock
    private StudentActivitySummaryRepository studentRepository;

    @Mock
    private ReportAttemptEventRepository eventRepository;

    private final ReportEngineProperties properties = new ReportEngineProperties();

    private final AtomicBoolean streamClosed = new AtomicBoolean();

    private ActivityQueryStrategy strategy;

    /** Projection row whose accessors are the getters of the interface. */
    private record Row(String getEventId, OffsetDateTime getOccurredAt, String getEventType, String getPayload)
            implements AttemptEventRow {
    }

    @BeforeEach
    void createStrategy() {
        strategy = new ActivityQueryStrategy(studentRepository, eventRepository,
                new AttemptFactParser(new ObjectMapper(), new ChallengeFormatProperties()), properties);
    }

    private static ReportPlan plan(List<ReportMetric> metrics, List<ReportDimension> groupBy, RiskLevel... riskLevels) {
        return new ReportPlan(metrics, groupBy, List.of(riskLevels), SEPTEMBER);
    }

    private static StudentActivitySummary student(String courseId, String studentId, RiskLevel riskLevel) {
        StudentActivitySummary summary = new StudentActivitySummary();
        summary.setCourseId(courseId);
        summary.setStudentId(studentId);
        summary.setRiskLevel(riskLevel);
        return summary;
    }

    private static AttemptEventRow attempt(String courseId, String studentId) {
        String payload = "{\"id_course\":\"%s\",\"id_user\":\"%s\",\"result\":{\"status\":\"APPROVED\"}}"
                .formatted(courseId, studentId);
        return new Row("evt-" + courseId + "-" + studentId, INSIDE, AttemptFactParser.CHALLENGE_COMPLETED, payload);
    }

    private void givenEvents(AttemptEventRow... rows) {
        when(eventRepository.streamAttempts(any(), any(), any(), any(), any()))
                .thenReturn(Stream.of(rows).onClose(() -> streamClosed.set(true)));
    }

    private static void assertValue(String expected, ReportRowDto row, ReportMetric metric) {
        assertEquals(0, new BigDecimal(expected).compareTo(row.getValues().get(metric)));
    }

    @Test
    @DisplayName("execute - course scope: reads only that course, then the events, and closes the stream")
    void execute_courseScope_readsOnlyThatCourse() {
        // GIVEN: the events of the period also carry another course and a student without read model row
        ReportScope scope = ReportScope.ofCourse("c-a");
        when(studentRepository.findByCourseId("c-a")).thenReturn(List.of(student("c-a", "s-1", RiskLevel.GREEN)));
        givenEvents(attempt("c-a", "s-1"), attempt("c-b", "s-9"), attempt("c-a", "ghost"), attempt("c-a", "s-1"));

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(List.of(WEEKLY_ACTIVITY), List.of(COURSE)), scope);

        // THEN
        assertEquals(1, rows.size());
        assertEquals("c-a", rows.get(0).getDimensions().get(COURSE));
        assertValue("2", rows.get(0), WEEKLY_ACTIVITY);
        assertTrue(streamClosed.get());
        InOrder order = inOrder(studentRepository, eventRepository);
        order.verify(studentRepository).findByCourseId("c-a");
        order.verify(eventRepository).streamAttempts(eq(scope.getOrganizationId()), eq(List.of("T03")), eq(AttemptFactParser.EVENT_TYPES),
                eq(START.atOffset(ZoneOffset.UTC)), eq(END.atOffset(ZoneOffset.UTC)));
        verify(studentRepository, never()).findAll();
    }

    @Test
    @DisplayName("execute - platform scope: every student of the read model is in the population")
    void execute_allCoursesScope_readsEveryStudent() {
        // GIVEN
        when(studentRepository.findAll()).thenReturn(List.of(student("c-a", "s-1", RiskLevel.GREEN),
                student("c-b", "s-9", RiskLevel.RED)));
        givenEvents(attempt("c-a", "s-1"), attempt("c-b", "s-9"), attempt("c-b", "s-9"));

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(List.of(WEEKLY_ACTIVITY), List.of(COURSE)), ReportScope.all());

        // THEN
        assertEquals(List.of("c-a", "c-b"), rows.stream().map(row -> row.getDimensions().get(COURSE)).toList());
        assertValue("1", rows.get(0), WEEKLY_ACTIVITY);
        assertValue("2", rows.get(1), WEEKLY_ACTIVITY);
        verify(studentRepository, never()).findByCourseId(any());
    }

    @Test
    @DisplayName("execute - the risk filter of the plan leaves out the attempts of the other students")
    void execute_riskFilter_countsOnlyThoseStudents() {
        // GIVEN
        when(studentRepository.findByCourseId("c-a")).thenReturn(List.of(student("c-a", "s-1", RiskLevel.RED),
                student("c-a", "s-2", RiskLevel.GREEN)));
        givenEvents(attempt("c-a", "s-1"), attempt("c-a", "s-2"), attempt("c-a", "s-2"));

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(List.of(WEEKLY_ACTIVITY), List.of(), RiskLevel.RED),
                ReportScope.ofCourse("c-a"));

        // THEN
        assertValue("1", rows.get(0), WEEKLY_ACTIVITY);
    }

    @Test
    @DisplayName("execute - more matched attempts than the cap answers 422 and still closes the stream")
    void execute_matchedFactsOverTheCap_throwsBusinessRuleViolation() {
        // GIVEN
        properties.setMaxFacts(2);
        when(studentRepository.findByCourseId("c-a")).thenReturn(List.of(student("c-a", "s-1", RiskLevel.GREEN)));
        givenEvents(attempt("c-a", "s-1"), attempt("c-a", "s-1"), attempt("c-a", "s-1"));
        ReportPlan plan = plan(List.of(WEEKLY_ACTIVITY), List.of());

        // WHEN
        BusinessRuleViolationException thrown = assertThrows(BusinessRuleViolationException.class,
                () -> strategy.execute(plan, ReportScope.ofCourse("c-a")));

        // THEN
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, thrown.getStatusCode());
        assertEquals("The report covers more than 2 attempts; narrow its period or its course", thrown.getReason());
        assertTrue(streamClosed.get());
    }

    @Test
    @DisplayName("execute - rows of other courses and unreadable events do not count against the cap")
    void execute_unmatchedRows_doNotCountAgainstTheCap() {
        // GIVEN: two attempts of the course, among the volume of the rest of the platform
        properties.setMaxFacts(2);
        when(studentRepository.findByCourseId("c-a")).thenReturn(List.of(student("c-a", "s-1", RiskLevel.GREEN)));
        givenEvents(attempt("c-b", "s-9"), attempt("c-a", "s-1"), attempt("c-b", "s-9"), attempt("c-b", "s-8"),
                new Row("evt-broken", INSIDE, AttemptFactParser.CHALLENGE_COMPLETED, "{not json"),
                attempt("c-a", "s-1"), attempt("c-c", "s-1"));

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(List.of(WEEKLY_ACTIVITY), List.of()),
                ReportScope.ofCourse("c-a"));

        // THEN
        assertValue("2", rows.get(0), WEEKLY_ACTIVITY);
    }

    @Test
    @DisplayName("execute - a hostile course id is only a bind value: no students, so no rows and no event read")
    void execute_hostileCourseId_isOnlyABindValue() {
        // GIVEN
        String hostile = "' OR 1=1 --";
        when(studentRepository.findByCourseId(hostile)).thenReturn(List.of());

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(List.of(WEEKLY_ACTIVITY), List.of(COURSE)),
                ReportScope.ofCourse(hostile));

        // THEN
        assertEquals(List.of(), rows);
        verify(studentRepository).findByCourseId(hostile);
        verifyNoInteractions(eventRepository);
    }

    @Test
    @DisplayName("execute - the risk distribution alone is today's picture: no event is read")
    void execute_onlyRiskDistribution_doesNotReadEvents() {
        // GIVEN
        when(studentRepository.findByCourseId("c-a")).thenReturn(List.of(student("c-a", "s-1", RiskLevel.RED),
                student("c-a", "s-2", RiskLevel.RED)));

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(List.of(RISK_DISTRIBUTION), List.of(RISK_LEVEL)),
                ReportScope.ofCourse("c-a"));

        // THEN
        assertValue("2", rows.get(0), RISK_DISTRIBUTION);
        verifyNoInteractions(eventRepository);
    }

    @Test
    @DisplayName("execute - metrics that are not executable never get a value, even if the plan carries them")
    void execute_planWithNonExecutableMetrics_keepsOnlyExecutableOnes() {
        // GIVEN
        when(studentRepository.findByCourseId("c-a")).thenReturn(List.of(student("c-a", "s-1", RiskLevel.GREEN)));
        givenEvents(attempt("c-a", "s-1"));
        List<ReportMetric> metrics = List.of(ReportMetric.CSAT_SATISFIED_PCT, WEEKLY_ACTIVITY,
                ReportMetric.AI_TUTOR_USAGE);

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(metrics, List.of()), ReportScope.ofCourse("c-a"));

        // THEN
        assertEquals(List.of(WEEKLY_ACTIVITY), List.copyOf(rows.get(0).getValues().keySet()));
    }

    @Test
    @DisplayName("execute - without any executable metric nothing is read")
    void execute_noExecutableMetric_readsNothing() {
        // GIVEN
        List<ReportMetric> metrics = List.of(ReportMetric.CSAT_SATISFIED_PCT, ReportMetric.PROMOTION_RATE);

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(metrics, List.of(COURSE)), ReportScope.all());

        // THEN
        assertEquals(Collections.emptyList(), rows);
        verifyNoInteractions(studentRepository, eventRepository);
    }

    @Test
    @DisplayName("execute - joins the transaction of the runner and never opens one: the scope lives there")
    void execute_declaration_requiresTheTransactionOfTheCaller() throws NoSuchMethodException {
        // GIVEN / WHEN
        Transactional transactional = ActivityQueryStrategy.class
                .getMethod("execute", ReportPlan.class, ReportScope.class).getAnnotation(Transactional.class);

        // THEN
        assertNotNull(transactional);
        assertEquals(Propagation.MANDATORY, transactional.propagation());
    }

    @Test
    @DisplayName("execute - exactly the maximum number of matched attempts is allowed")
    void execute_matchedFactsExactlyAtCap_doesNotThrow() {
        // GIVEN: the cap is two and exactly two attempts match
        properties.setMaxFacts(2);
        when(studentRepository.findByCourseId("c-a")).thenReturn(List.of(student("c-a", "s-1", RiskLevel.GREEN)));
        givenEvents(attempt("c-a", "s-1"), attempt("c-a", "s-1"));

        // WHEN
        List<ReportRowDto> rows = strategy.execute(plan(List.of(WEEKLY_ACTIVITY), List.of()),
                ReportScope.ofCourse("c-a"));

        // THEN
        assertValue("2", rows.get(0), WEEKLY_ACTIVITY);
    }

    @Test
    @DisplayName("execute - a zero cap rejects the very first matched attempt")
    void execute_maxFactsZeroWithOneMatch_throws() {
        // GIVEN
        properties.setMaxFacts(0);
        when(studentRepository.findByCourseId("c-a")).thenReturn(List.of(student("c-a", "s-1", RiskLevel.GREEN)));
        givenEvents(attempt("c-a", "s-1"));

        // WHEN
        BusinessRuleViolationException thrown = assertThrows(BusinessRuleViolationException.class,
                () -> strategy.execute(plan(List.of(WEEKLY_ACTIVITY), List.of()), ReportScope.ofCourse("c-a")));

        // THEN
        assertEquals("The report covers more than 0 attempts; narrow its period or its course",
                thrown.getReason());
    }
}
