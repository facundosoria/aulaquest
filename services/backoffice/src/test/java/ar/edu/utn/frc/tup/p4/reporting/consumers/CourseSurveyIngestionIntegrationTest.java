package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.configs.SurveyIngestionProperties;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionCounter;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestionCounterRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveyNpsSummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyNpsSummary;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveyIngestionService;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Cross-testing of Mateo's S3-32 (HU25) against a real PostgreSQL: a
 * SURVEY_SUBMITTED of courses.events goes through the consumer, its
 * deduplication and the native upsert of the course summary in one
 * transaction. The unit tests mock each of those steps.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@DisplayName("S3-32 survey ingestion through courses.events (cross-testing Mateo)")
class CourseSurveyIngestionIntegrationTest {

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    private static final String TOPIC = "courses.events";

    private static final String EVENT_TYPE = "SURVEY_SUBMITTED";

    /** Name the course consumer registers its processed events under. */
    private static final String CONSUMER = "courses-lifecycle-consumer";

    private static final String SOURCE_TEAM = "T02";

    private static final String PRODUCER = "tema-02-cursos";

    @MockitoBean
    private DeadLetterPublisher deadLetterPublisher;

    @MockitoSpyBean
    private SurveyIngestionProperties surveyIngestionProperties;

    /** Real ingestion, so a test can make it fail and check the consumer rollback. */
    @MockitoSpyBean
    private SurveyIngestionService surveyIngestionService;

    private final CourseEventConsumer courseEventConsumer;

    private final SurveySummaryRepository surveySummaryRepository;
    private final SurveyNpsSummaryRepository surveyNpsSummaryRepository;

    private final ProcessedEventRepository processedEventRepository;

    private final IngestionCounterRepository counterRepository;

    private final JdbcTemplate jdbcTemplate;

    private long offset;

    CourseSurveyIngestionIntegrationTest(CourseEventConsumer courseEventConsumer,
                                         SurveySummaryRepository surveySummaryRepository,
                                         SurveyNpsSummaryRepository surveyNpsSummaryRepository,
                                         ProcessedEventRepository processedEventRepository,
                                         IngestionCounterRepository counterRepository,
                                         JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        this.courseEventConsumer = courseEventConsumer;
        this.surveySummaryRepository = surveySummaryRepository;
        this.surveyNpsSummaryRepository = surveyNpsSummaryRepository;
        this.processedEventRepository = processedEventRepository;
        this.counterRepository = counterRepository;
    }

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
        registry.add("reporting.projection.enabled", () -> "false");
        registry.add("reporting.ingestion.t02-survey-enabled", () -> "true");
    }

    /** The container is shared: counters of earlier tests must not leak in. */
    @BeforeEach
    void cleanCounters() {
        counterRepository.deleteAll();
        jdbcTemplate.update("INSERT INTO reporting.organization_status (organization_id, status, event_timestamp) "
                + "VALUES (?, 'ACTIVE', now()) ON CONFLICT (organization_id) DO NOTHING",
                TestOrganizations.ORGANIZATION_ID);
    }

    private static String newCourse() {
        return "CURS-IT-" + UUID.randomUUID();
    }

    private static String envelope(String eventId, String payloadJson) {
        return "{"
                + "\"event_id\":\"" + eventId + "\","
                + "\"event_type\":\"" + EVENT_TYPE + "\","
                + "\"event_version\":1,"
                + "\"timestamp\":\"2026-10-19T15:00:00Z\","
                + "\"producer\":\"" + PRODUCER + "\","
                + "\"organization_id\":\"" + TestOrganizations.ORGANIZATION_ID_VALUE + "\","
                + "\"payload\":" + payloadJson
                + "}";
    }

    private static String answer(String course, String stars) {
        return "{\"course_id\":\"" + course + "\",\"dimension\":\"COURSE\",\"stars\":" + stars + "}";
    }

    private void consume(String course, String value) {
        offset++;
        courseEventConsumer.onCourseEvent(new ConsumerRecord<>(TOPIC, 0, offset, course, value));
    }

    private Optional<SurveySummary> summaryOf(String course) {
        return surveySummaryRepository.findByCourseIdAndDimension(course, SurveyDimension.COURSE);
    }

    private IngestionCounter counter() {
        return counterRepository.findById(SOURCE_TEAM).orElseThrow();
    }

    @Test
    @DisplayName("A valid answer adds one star to its course summary and marks the event processed")
    void onCourseEvent_validAnswer_addsItToTheCourseSummary() {
        // GIVEN
        String course = newCourse();
        String eventId = UUID.randomUUID().toString();

        // WHEN
        consume(course, envelope(eventId, answer(course, "4")));

        // THEN
        SurveySummary summary = summaryOf(course).orElseThrow();
        assertThat(summary.getFourStars()).isEqualTo(1);
        assertThat(summary.getFiveStars()).isZero();
        assertThat(summary.getAbstentions()).isZero();
        assertThat(processedEventRepository.existsByConsumerAndEventId(CONSUMER, eventId)).isTrue();
        assertThat(counter().getEventsProcessed()).isEqualTo(1L);
    }

    @Test
    @DisplayName("Answers of the same course add up in one summary row")
    void onCourseEvent_twoAnswers_addUpInOneRow() {
        // GIVEN
        String course = newCourse();

        // WHEN
        consume(course, envelope(UUID.randomUUID().toString(), answer(course, "5")));
        consume(course, envelope(UUID.randomUUID().toString(), answer(course, "5")));

        // THEN
        assertThat(summaryOf(course).orElseThrow().getFiveStars()).isEqualTo(2);
    }

    @Test
    @DisplayName("A redelivered event id is counted once")
    void onCourseEvent_sameEventIdTwice_countsTheAnswerOnce() {
        // GIVEN
        String course = newCourse();
        String value = envelope(UUID.randomUUID().toString(), answer(course, "5"));
        consume(course, value);

        // WHEN
        consume(course, value);

        // THEN
        assertThat(summaryOf(course).orElseThrow().getFiveStars()).isEqualTo(1);
        assertThat(counter().getEventsProcessed()).isEqualTo(1L);
        assertThat(counter().getDuplicatesDiscarded()).isEqualTo(1L);
    }

    @Test
    @DisplayName("An abstention is counted apart from the stars")
    void onCourseEvent_abstention_countsAnAbstention() {
        // GIVEN
        String course = newCourse();
        String abstention = "{\"course_id\":\"" + course + "\",\"dimension\":\"COURSE\",\"abstention\":true}";

        // WHEN
        consume(course, envelope(UUID.randomUUID().toString(), abstention));

        // THEN
        SurveySummary summary = summaryOf(course).orElseThrow();
        assertThat(summary.getAbstentions()).isEqualTo(1);
        assertThat(summary.getFiveStars()).isZero();
    }

    @Test
    @DisplayName("Stars out of 1..5 go to the dead letter topic and store nothing")
    void onCourseEvent_starsOutOfRange_deadLettersWithoutStoring() {
        // GIVEN
        String course = newCourse();
        String value = envelope(UUID.randomUUID().toString(), answer(course, "7"));

        // WHEN
        consume(course, value);

        // THEN
        verify(deadLetterPublisher).publish(TOPIC, course, value, "unparseable SURVEY_SUBMITTED payload");
        assertThat(summaryOf(course)).isEmpty();
        assertThat(counter().getDeadLettered()).isEqualTo(1L);
    }

    @Test
    @DisplayName("With the T02 flag off an answer stores nothing and is not marked processed, so a replay counts it")
    void onCourseEvent_flagOff_storesNothingAndAcceptsTheReplay() {
        // GIVEN
        doReturn(false).when(surveyIngestionProperties).isT02SurveyEnabled();
        String course = newCourse();
        String eventId = UUID.randomUUID().toString();
        String value = envelope(eventId, answer(course, "5"));

        // WHEN: it arrives with the flag off
        consume(course, value);

        // THEN
        assertThat(summaryOf(course)).isEmpty();
        assertThat(processedEventRepository.existsByConsumerAndEventId(CONSUMER, eventId)).isFalse();
        assertThat(counterRepository.findAll()).isEmpty();
        verify(deadLetterPublisher, never()).publish(anyString(), anyString(), anyString(), anyString());

        // WHEN: the same event is replayed once the flag is on
        doReturn(true).when(surveyIngestionProperties).isT02SurveyEnabled();
        consume(course, value);

        // THEN
        assertThat(summaryOf(course).orElseThrow().getFiveStars()).isEqualTo(1);
        assertThat(processedEventRepository.existsByConsumerAndEventId(CONSUMER, eventId)).isTrue();
        assertThat(counter().getEventsProcessed()).isEqualTo(1L);
    }

    @Test
    @DisplayName("An event already in the ingestion history is processed again when it is not marked processed")
    void onCourseEvent_eventAlreadyInTheHistory_isProcessedWithoutDuplicatingTheHistory() {
        // GIVEN: it arrived while the flag was off and the old code stored it; the registry was then cleaned
        String course = newCourse();
        String eventId = UUID.randomUUID().toString();
        jdbcTemplate.update("INSERT INTO reporting.ingested_event (event_id, organization_id, source_team, topic, "
                + "event_type, producer, occurred_at) VALUES (?, ?, ?, ?, ?, ?, now())",
                eventId, TestOrganizations.ORGANIZATION_ID, SOURCE_TEAM, TOPIC, EVENT_TYPE, PRODUCER);
        // ...and counted it once: the counter row is created on its first increment
        IngestionCounter firstIngestion = IngestionCounter.emptyFor(SOURCE_TEAM);
        firstIngestion.setEventsProcessed(1L);
        counterRepository.saveAndFlush(firstIngestion);

        // WHEN
        consume(course, envelope(eventId, answer(course, "5")));

        // THEN: the answer is counted, the history keeps its single row and the monitor does not count it again
        assertThat(summaryOf(course).orElseThrow().getFiveStars()).isEqualTo(1);
        assertThat(processedEventRepository.existsByConsumerAndEventId(CONSUMER, eventId)).isTrue();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM reporting.ingested_event WHERE event_id = ?", Long.class, eventId)).isEqualTo(1L);
        assertThat(counter().getEventsProcessed()).isEqualTo(1L);
    }

    @Test
    @DisplayName("An answer for a closed survey changes no count, is marked processed and is not dead-lettered")
    void onCourseEvent_closedSurvey_keepsTheCountsAndAcknowledges() {
        // GIVEN: the survey of the course already ended with two 5-star answers
        String course = newCourse();
        surveySummaryRepository.saveAndFlush(
                new SurveySummary(course, SurveyDimension.COURSE, TestOrganizations.ORGANIZATION_ID, 0, 0, 0, 0, 2, 0, true, null, null));
        String eventId = UUID.randomUUID().toString();

        // WHEN
        consume(course, envelope(eventId, answer(course, "5")));

        // THEN: the upsert matched the row but its WHERE survey_closed = false left it alone
        SurveySummary summary = summaryOf(course).orElseThrow();
        assertThat(summary.getFiveStars()).isEqualTo(2);
        assertThat(summary.getAbstentions()).isZero();
        assertThat(summary.isSurveyClosed()).isTrue();
        assertThat(processedEventRepository.existsByConsumerAndEventId(CONSUMER, eventId)).isTrue();
        assertThat(counter().getEventsProcessed()).isEqualTo(1L);
        verify(deadLetterPublisher, never()).publish(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("When storing the answer fails, the event is not left as processed, so a redelivery counts it")
    void onCourseEvent_ingestionFails_doesNotMarkTheEventProcessed() {
        // GIVEN
        String course = newCourse();
        String eventId = UUID.randomUUID().toString();
        doThrow(new IllegalStateException("database unavailable")).when(surveyIngestionService).record(any());

        // WHEN
        assertThatThrownBy(() -> consume(course, envelope(eventId, answer(course, "5"))))
                .isInstanceOf(IllegalStateException.class);

        // THEN: the @Transactional of onCourseEvent rolled the deduplication row back too
        assertThat(processedEventRepository.existsByConsumerAndEventId(CONSUMER, eventId)).isFalse();
        assertThat(summaryOf(course)).isEmpty();
    }

    private static String closedEnvelope(String eventId, String payloadJson) {
        return "{"
                + "\"event_id\":\"" + eventId + "\","
                + "\"event_type\":\"SURVEY_SUMMARY_CLOSED\","
                + "\"event_version\":1,"
                + "\"timestamp\":\"2026-12-01T03:00:00Z\","
                + "\"producer\":\"" + PRODUCER + "\","
                + "\"organization_id\":\"" + TestOrganizations.ORGANIZATION_ID_VALUE + "\","
                + "\"payload\":" + payloadJson
                + "}";
    }

    @Test
    @DisplayName("SURVEY_SUMMARY_CLOSED: replaces aggregate, saves NPS and sets survey_closed=true (contract §7.1)")
    void onCourseEvent_surveySummaryClosed_savesReplacementAndNps() {
        // GIVEN
        String course = newCourse();
        String eventId = UUID.randomUUID().toString();
        String payload = "{"
                + "\"course_id\":\"" + course + "\","
                + "\"eligible_students\":40,"
                + "\"submissions\":31,"
                + "\"csat\":{"
                + "  \"distribution\":{\"1\":1,\"2\":2,\"3\":5,\"4\":12,\"5\":8},"
                + "  \"abstentions\":3"
                + "},"
                + "\"nps\":{"
                + "  \"distribution\":{\"1\":0,\"2\":0,\"3\":1,\"4\":0,\"5\":1,\"6\":4,\"7\":4,\"8\":6,\"9\":8,\"10\":7}"
                + "}"
                + "}";

        // WHEN
        consume(course, closedEnvelope(eventId, payload));

        // THEN: survey_summary has replacement values
        SurveySummary summary = summaryOf(course).orElseThrow();
        assertThat(summary.getOneStar()).isEqualTo(1);
        assertThat(summary.getTwoStars()).isEqualTo(2);
        assertThat(summary.getThreeStars()).isEqualTo(5);
        assertThat(summary.getFourStars()).isEqualTo(12);
        assertThat(summary.getFiveStars()).isEqualTo(8);
        assertThat(summary.getAbstentions()).isEqualTo(3);
        assertThat(summary.getEligibleStudents()).isEqualTo(40);
        assertThat(summary.getSubmissions()).isEqualTo(31);
        assertThat(summary.isSurveyClosed()).isTrue();

        // AND: survey_nps_summary has scores
        SurveyNpsSummary nps = surveyNpsSummaryRepository.findByCourseId(course).orElseThrow();
        assertThat(nps.getScore3()).isEqualTo(1);
        assertThat(nps.getScore5()).isEqualTo(1);
        assertThat(nps.getScore6()).isEqualTo(4);
        assertThat(nps.getScore7()).isEqualTo(4);
        assertThat(nps.getScore8()).isEqualTo(6);
        assertThat(nps.getScore9()).isEqualTo(8);
        assertThat(nps.getScore10()).isEqualTo(7);

        assertThat(processedEventRepository.existsByConsumerAndEventId(CONSUMER, eventId)).isTrue();
        verify(deadLetterPublisher, never()).publish(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("SURVEY_SUMMARY_CLOSED: already closed survey is ignored and not changed (rules R5, A6)")
    void onCourseEvent_surveySummaryClosed_whenAlreadyClosed_ignoresWithoutChanging() {
        // GIVEN: an existing closed survey
        String course = newCourse();
        SurveySummary initial = new SurveySummary(course, SurveyDimension.COURSE, TestOrganizations.ORGANIZATION_ID,
                0, 0, 0, 0, 10, 0, true, 20, 10);
        surveySummaryRepository.saveAndFlush(initial);

        String eventId = UUID.randomUUID().toString();
        String payload = "{"
                + "\"course_id\":\"" + course + "\","
                + "\"eligible_students\":50,"
                + "\"submissions\":50,"
                + "\"csat\":{"
                + "  \"distribution\":{\"1\":50},"
                + "  \"abstentions\":0"
                + "}"
                + "}";

        // WHEN
        consume(course, closedEnvelope(eventId, payload));

        // THEN: counts remain unchanged
        SurveySummary summary = summaryOf(course).orElseThrow();
        assertThat(summary.getFiveStars()).isEqualTo(10);
        assertThat(summary.getOneStar()).isZero();
        assertThat(summary.getSubmissions()).isEqualTo(10);
        assertThat(processedEventRepository.existsByConsumerAndEventId(CONSUMER, eventId)).isTrue();
        verify(deadLetterPublisher, never()).publish(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("SURVEY_SUMMARY_CLOSED: payload with forbidden identifying field routes to DLT (rule A7)")
    void onCourseEvent_surveySummaryClosed_withForbiddenField_routesToDlt() {
        // GIVEN
        String course = newCourse();
        String eventId = UUID.randomUUID().toString();
        String payload = "{"
                + "\"course_id\":\"" + course + "\","
                + "\"submissions\":10,"
                + "\"teacher\":\"Dr. Smith\""
                + "}";

        // WHEN
        consume(course, closedEnvelope(eventId, payload));

        // THEN: routed to DLT, not stored in summary
        assertThat(summaryOf(course)).isEmpty();
        verify(deadLetterPublisher).publish(eq(TOPIC), eq(course), anyString(), anyString());
    }
}
