package ar.edu.utn.frc.tup.p4.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;

import ar.edu.utn.frc.tup.p4.dtos.ActivityResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportStepRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportViolationDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortImport;
import ar.edu.utn.frc.tup.p4.entities.CohortImportStep;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CohortImportRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortImportStepRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.activity.CourseActivityService;
import ar.edu.utn.frc.tup.p4.services.content.CourseContentService;
import ar.edu.utn.frc.tup.p4.services.content.CreatedContent;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortCreationService;
import ar.edu.utn.frc.tup.p4.services.courseimport.CourseImportDocument;
import ar.edu.utn.frc.tup.p4.services.courseimport.CourseImportPlan;
import ar.edu.utn.frc.tup.p4.services.courseimport.CourseImportSubjectResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TimeZone;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class CourseImportServiceTest {

    private static final UUID BASE = UUID.randomUUID();
    private static final ZoneId CORDOBA = ZoneId.of("America/Argentina/Cordoba");
    /** Practical template of the PRACTICAL challenge d2 of {@link #payload(String)}. */
    private static final String TEMPLATE_JSON = "{\"starter_files\":[{\"path\":"
            + "\"src/main/java/ar/edu/utn/Main.java\",\"content\":\"package ar.edu.utn;class Main {}\"}],"
            + "\"visible_tests\":[],\"hidden_tests\":[{\"path\":\"tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java\","
            + "\"content\":\"package ar.edu.utn.hidden;class HiddenTest { @Test void t() {} }\"}]}";

    private final UUID user = UUID.randomUUID();
    private final UUID importId = UUID.randomUUID();

    private CohortImportRepository imports;
    private CohortImportStepRepository steps;
    private CurrentUserProvider users;
    private CourseImportSubjectResolver subjects;
    private CourseCohortCreationService cohorts;
    private CourseSectionService sections;
    private CourseContentService contents;
    private CourseActivityService activities;
    private SectionAccessPolicy policy;
    private CourseImportDocument document;
    private CourseImportService service;

    @BeforeEach
    void setUp() {
        imports = mock(CohortImportRepository.class);
        steps = mock(CohortImportStepRepository.class);
        users = mock(CurrentUserProvider.class);
        subjects = mock(CourseImportSubjectResolver.class);
        cohorts = mock(CourseCohortCreationService.class);
        sections = mock(CourseSectionService.class);
        contents = mock(CourseContentService.class);
        activities = mock(CourseActivityService.class);
        policy = mock(SectionAccessPolicy.class);
        document = new CourseImportDocument(new ObjectMapper());
        service = serviceAt(Clock.system(CORDOBA));
        when(users.getUserId()).thenReturn(user);
        when(imports.findById(any())).thenReturn(Optional.empty());
        when(steps.findAllByImportIdOrderByStepKey(any())).thenReturn(List.of());
    }

    /** A valid canonical document: one unit, one section, LINK + GITHUB_REPO, one quiz, two challenges. */
    static String payload(String extraUnits) {
        String start = LocalDate.now().plusDays(10).toString();
        String end = LocalDate.now().plusDays(100).toString();
        return "{\"format\":\"tpi.course-create/v1\",\"subject\":{\"id\":\"" + BASE + "\"},"
                + "\"cohort\":{\"display_name\":\"Prog IV 2027\",\"start_date\":\"" + start + "\",\"end_date\":\""
                + end + "\",\"modality\":\"VIRTUAL\"},"
                + "\"units\":[{\"ref\":\"u1\",\"name\":\"Unit one\",\"sections\":[{\"ref\":\"u1s1\",\"name\":\"DI basics\","
                + "\"is_visible\":false,"
                + "\"materials\":[{\"ref\":\"m1\",\"type\":\"LINK\",\"title\":\"Guide\",\"url\":\"https://spring.io\"},"
                + "{\"ref\":\"m2\",\"type\":\"GITHUB_REPO\",\"title\":\"Repo\",\"url\":\"https://github.com/a/b\"}],"
                + "\"quizzes\":[{\"ref\":\"qz1\",\"title\":\"Quiz\",\"questions\":[{\"text\":\"2+2?\",\"options\":"
                + "[{\"text\":\"4\",\"correct\":true},{\"text\":\"5\",\"correct\":false}]}]}],"
                + "\"pending_files\":[{\"name\":\"notes.pdf\"}]}],"
                + "\"challenges\":[{\"ref\":\"d1\",\"type\":\"THEORETICAL\",\"title\":\"Quiz U1\",\"difficulty\":\"BASIC\",\"retries\":2,"
                + "\"approval_threshold\":60,\"questions\":[{\"ref\":\"q1\",\"type\":\"MULTIPLE_CHOICE\","
                + "\"statement\":\"Bean?\",\"options\":[{\"text\":\"@Service\",\"correct\":true},"
                + "{\"text\":\"@Entity\",\"correct\":false}]}]},"
                + "{\"ref\":\"d2\",\"type\":\"PRACTICAL\",\"title\":\"Tasks API\",\"difficulty\":\"BASIC\",\"retries\":0,"
                + "\"approval_threshold\":60,\"statement\":\"Build a CRUD\",\"language\":\"JAVA\"}]}"
                + extraUnits + "]}";
    }

    static String body(UUID id, String payload) {
        return "{\"import_id\":\"" + id + "\",\"payload\":" + payload + "}";
    }

    private CourseException rejected(String json) {
        return assertThrows(CourseException.class, () -> service.create(body(importId, json)));
    }

    private CourseImportService serviceAt(Clock clock) {
        return new CourseImportService(imports, steps, users, document,
                new ar.edu.utn.frc.tup.p4.services.courseimport.CourseImportCreators(subjects, cohorts, sections,
                        contents, activities), policy, clock);
    }

    /** The valid payload with the cohort dates replaced, so "today" can be controlled. */
    private static String withDates(String start, String end) {
        return payload("").replace(LocalDate.now().plusDays(10).toString(), start)
                .replace(LocalDate.now().plusDays(100).toString(), end);
    }

    @Test
    void createsEverythingInOrderAndRegistersTheExpectedSteps() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = mock(CourseCohort.class);
        when(cohort.getId()).thenReturn(cohortId);
        when(subjects.resolveForJob(any())).thenReturn(BASE);
        when(cohorts.createCohort(any())).thenReturn(cohort);
        UUID unitId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        CourseSection unit = mock(CourseSection.class);
        when(unit.getId()).thenReturn(unitId);
        CourseSection section = mock(CourseSection.class);
        when(section.getId()).thenReturn(sectionId);
        when(sections.create(eq(cohortId), any())).thenReturn(unit, section);
        UUID contentId = UUID.randomUUID();
        CourseContent content = mock(CourseContent.class);
        when(content.getId()).thenReturn(contentId);
        when(contents.create(eq(cohortId), any())).thenReturn(new CreatedContent(content, null));
        UUID quizId = UUID.randomUUID();
        when(activities.createQuiz(eq(sectionId), any(), anyBoolean())).thenReturn(new ActivityResponseDto().id(quizId));

        CourseImportService.CreateResult[] holder = new CourseImportService.CreateResult[1];
        ar.edu.utn.frc.tup.p4.security.OrganizationScope.withEventOrganization(UUID.randomUUID(),
                () -> holder[0] = service.createImport(body(importId, payload(""))));
        CourseImportResponseDto result = holder[0].response();
        assertThat(holder[0].replayed()).isFalse();

        ArgumentCaptor<CreateSectionRequestDto> created = ArgumentCaptor.forClass(CreateSectionRequestDto.class);
        verify(sections, times(2)).create(eq(cohortId), created.capture());
        assertThat(created.getAllValues().get(0).getParentSectionId()).isNull();
        assertThat(created.getAllValues().get(0).getIsVisible()).isTrue();
        assertThat(created.getAllValues().get(1).getParentSectionId()).isEqualTo(unitId);
        assertThat(created.getAllValues().get(1).getIsVisible()).isFalse();
        verify(contents, times(1)).create(eq(cohortId), any());

        ArgumentCaptor<CreateCourseCohortRequestDto> cohortRequest =
                ArgumentCaptor.forClass(CreateCourseCohortRequestDto.class);
        verify(cohorts).createCohort(cohortRequest.capture());
        assertThat(((Map<?, ?>) cohortRequest.getValue().getSettings()).get("visibility")).isEqualTo("PRIVATE");

        assertThat(result.cohortId()).isEqualTo(cohortId);
        assertThat(result.sectionIds()).containsEntry("u1", unitId).containsEntry("u1s1", sectionId);
        assertThat(result.materialIds()).containsOnlyKeys("m1").containsEntry("m1", contentId);
        assertThat(result.expectedSteps()).containsExactly("material:m1", "github:m2", "quiz:qz1", "challenge:d1",
                "theory-item:q1", "theory-content:d1", "roadmap-node:d1", "publish:d1", "challenge:d2",
                "practical:d2", "roadmap-node:d2", "publish:d2");
        assertThat(result.expectedSteps()).noneMatch(key -> key.startsWith("ai-"));
        ArgumentCaptor<CohortImportStep> saved = ArgumentCaptor.forClass(CohortImportStep.class);
        verify(steps, times(12)).save(saved.capture());
        assertThat(saved.getAllValues()).filteredOn(s -> s.getStepKey().startsWith("publish:"))
                .extracting(CohortImportStep::getService, CohortImportStep::getStatus)
                .containsOnly(org.assertj.core.api.Assertions.tuple("engine", "PENDING"));
        // The quiz of the document has no is_visible: visible, like units and sections.
        verify(activities).createQuiz(eq(sectionId), any(), eq(true));
        assertThat(saved.getAllValues()).filteredOn(s -> "COMPLETED".equals(s.getStatus()))
                .extracting(CohortImportStep::getStepKey).containsExactly("material:m1", "quiz:qz1");
    }

    /** An import whose steps are all server-owned: material and quiz only, no challenge, no pending file. */
    private static String serverOwnedOnly() {
        return payload("").replaceAll(",\\{\"ref\":\"m2\".*?\\}\\]", "]")
                .replace(",\"pending_files\":[{\"name\":\"notes.pdf\"}]", "")
                .replaceAll(",\"challenges\":\\[.*\\]\\}$", "}]}");
    }

    @Test
    void anAgentImportOfServerOwnedStepsStaysInProgressForTheTeacher() {
        stubCreation(UUID.randomUUID(), UUID.randomUUID());
        ArgumentCaptor<CohortImport> saved = ArgumentCaptor.forClass(CohortImport.class);

        CourseImportResponseDto result = createImportAsAgent(serverOwnedOnly());

        assertThat(result.expectedSteps()).containsExactly("material:m1", "quiz:qz1");
        assertThat(result.status()).isEqualTo("IN_PROGRESS");
        // One save when queued and one when created: the import is not closed at creation.
        verify(imports, times(2)).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo("IN_PROGRESS");
    }

    @Test
    void aHumanImportOfServerOwnedStepsIsLeftForTheFrontendToComplete() {
        stubCreation(UUID.randomUUID(), UUID.randomUUID());
        ArgumentCaptor<CohortImport> saved = ArgumentCaptor.forClass(CohortImport.class);

        createImport(serverOwnedOnly());

        verify(imports, times(2)).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo("IN_PROGRESS");
    }

    @Test
    void anAgentImportWithClientStepsStaysInProgressAlthoughTheMockedStepsAreEmpty() {
        stubCreation(UUID.randomUUID(), UUID.randomUUID());
        String noPendingFiles = payload("").replace(",\"pending_files\":[{\"name\":\"notes.pdf\"}]", "");

        CourseImportResponseDto result = createImportAsAgent(noPendingFiles);

        assertThat(result.expectedSteps()).contains("github:m2", "challenge:d1");
        assertThat(result.status()).isEqualTo("IN_PROGRESS");
    }

    @Test
    void anAgentImportCreatesEverythingHiddenWhateverTheDocumentAsks() {
        UUID cohortId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        stubCreation(cohortId, sectionId);
        String intent = payload("").replace("\"name\":\"Unit one\",", "\"name\":\"Unit one\",\"is_visible\":true,")
                .replace("\"is_visible\":false,", "\"is_visible\":true,");

        createImportAsAgent(intent);

        ArgumentCaptor<CreateSectionRequestDto> created = ArgumentCaptor.forClass(CreateSectionRequestDto.class);
        verify(sections, times(2)).create(eq(cohortId), created.capture());
        assertThat(created.getAllValues()).extracting(CreateSectionRequestDto::getIsVisible).containsOnly(false);
        verify(activities).createQuiz(eq(sectionId), any(), eq(false));
    }

    @Test
    void theWorkerCreatesAnAgentImportHiddenFromItsStoredMarker() {
        UUID cohortId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        stubCreation(cohortId, sectionId);
        String intent = payload("").replace("\"name\":\"Unit one\",", "\"name\":\"Unit one\",\"is_visible\":true,");
        CohortImport item = new CohortImport();
        item.setImportId(importId);
        item.setStatus(CohortImport.CREATING);
        item.setLockedBy("this-worker");
        item.setCreatedByAgent(true);
        item.setPayload(document.toMap(document.parse(body(importId, intent)).payload()));
        when(imports.findLockedByImportId(importId)).thenReturn(Optional.of(item));

        service.process(importId, "this-worker");

        ArgumentCaptor<CreateSectionRequestDto> created = ArgumentCaptor.forClass(CreateSectionRequestDto.class);
        verify(sections, times(2)).create(eq(cohortId), created.capture());
        assertThat(created.getAllValues()).extracting(CreateSectionRequestDto::getIsVisible).containsOnly(false);
        verify(activities).createQuiz(eq(sectionId), any(), eq(false));
        assertThat(item.getStatus()).isEqualTo(CourseImportService.IN_PROGRESS);
    }

    @Test
    void aHumanImportKeepsTheVisibilityOfItsDocument() {
        UUID cohortId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        stubCreation(cohortId, sectionId);

        createImport(payload("").replace("\"is_visible\":false,", "\"is_visible\":true,"));

        ArgumentCaptor<CreateSectionRequestDto> created = ArgumentCaptor.forClass(CreateSectionRequestDto.class);
        verify(sections, times(2)).create(eq(cohortId), created.capture());
        assertThat(created.getAllValues().get(1).getIsVisible()).isTrue();
        verify(activities).createQuiz(eq(sectionId), any(), eq(true));
    }

    @Test
    void anAgentNeverReceivesTheDocumentOfAnImport() {
        CohortImport stored = stored(document.hash(document.parse(body(importId, payload(""))).payload()));
        stored.setCreatedByAgent(true);
        when(imports.findById(importId)).thenReturn(Optional.of(stored));
        ar.edu.utn.frc.tup.p4.security.AgentContext.set("claude-code");
        try {
            CourseImportResponseDto read = service.get(importId);
            assertThat(read.payload()).isNull();
            assertThat(read.createdByAgent()).isTrue();
            assertThat(service.validate(body(importId, payload(""))).payload()).isNull();
        } finally {
            ar.edu.utn.frc.tup.p4.security.AgentContext.clear();
        }
    }

    @Test
    void anAgentListsTheImportsOfACohortWithoutTheirDocuments() {
        CohortImport stored = stored(document.hash(document.parse(body(importId, payload(""))).payload()));
        stored.setCreatedByAgent(true);
        when(imports.findAllByCohortIdOrderByCreatedAtAsc(stored.getCohortId())).thenReturn(List.of(stored));
        ar.edu.utn.frc.tup.p4.security.AgentContext.set("claude-code");
        try {
            List<CourseImportResponseDto> listed = service.list(stored.getCohortId(), List.of());
            assertThat(listed).hasSize(1);
            assertThat(listed.get(0).payload()).isNull();
        } finally {
            ar.edu.utn.frc.tup.p4.security.AgentContext.clear();
        }
    }

    @Test
    void aTeacherStillReadsTheDocumentOfAnAgentImport() {
        CohortImport stored = stored(document.hash(document.parse(body(importId, payload(""))).payload()));
        stored.setCreatedByAgent(true);
        when(imports.findById(importId)).thenReturn(Optional.of(stored));

        CourseImportResponseDto read = service.get(importId);

        assertThat(read.payload()).isNotNull();
        assertThat(read.createdByAgent()).isTrue();
    }

    @Test
    void aRejectionNamesThePathButNeverEchoesFileContent() {
        String secret = "SECRET-BODY-42";
        String wrongPackage = "{\"starter_files\":[{\"path\":\"src/main/java/ar/edu/utn/Main.java\","
                + "\"content\":\"package ar.edu.utn;class Main {}\"}],\"visible_tests\":[],"
                + "\"hidden_tests\":[{\"path\":\"tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java\","
                + "\"content\":\"package wrong;class HiddenTest { String s = \\\"" + secret + "\\\"; }\"}]}";
        String json = payload("").replace("\"language\":\"JAVA\"}", "\"language\":\"JAVA\",\"template\":" + wrongPackage + "}");
        ar.edu.utn.frc.tup.p4.security.AgentContext.set("claude-code");
        try {
            CourseException rejected = assertThrows(CourseException.class, () -> service.create(body(importId, json)));
            assertThat(rejected.getDetail() + rejected.getParams()).doesNotContain(secret);
            assertThat(rejected.getDetail() + rejected.getParams()).contains("hidden_tests");
        } finally {
            ar.edu.utn.frc.tup.p4.security.AgentContext.clear();
        }
    }

    private CourseImportResponseDto createImportAsAgent(String json) {
        CourseImportResponseDto[] holder = new CourseImportResponseDto[1];
        ar.edu.utn.frc.tup.p4.security.AgentContext.set("claude-code");
        try {
            ar.edu.utn.frc.tup.p4.security.OrganizationScope.withEventOrganization(UUID.randomUUID(),
                    () -> holder[0] = service.createImport(body(importId, json)).response());
        } finally {
            ar.edu.utn.frc.tup.p4.security.AgentContext.clear();
        }
        return holder[0];
    }

    private void stubCreation(UUID cohortId, UUID sectionId) {
        CourseCohort cohort = mock(CourseCohort.class);
        when(cohort.getId()).thenReturn(cohortId);
        when(subjects.resolveForJob(any())).thenReturn(BASE);
        when(cohorts.createCohort(any())).thenReturn(cohort);
        CourseSection unit = mock(CourseSection.class);
        when(unit.getId()).thenReturn(UUID.randomUUID());
        CourseSection section = mock(CourseSection.class);
        when(section.getId()).thenReturn(sectionId);
        when(sections.create(eq(cohortId), any())).thenReturn(unit, section);
        CourseContent content = mock(CourseContent.class);
        when(content.getId()).thenReturn(UUID.randomUUID());
        when(contents.create(eq(cohortId), any())).thenReturn(new CreatedContent(content, null));
        when(activities.createQuiz(eq(sectionId), any(), anyBoolean()))
                .thenReturn(new ActivityResponseDto().id(UUID.randomUUID()));
    }

    private void createImport(String json) {
        ar.edu.utn.frc.tup.p4.security.OrganizationScope.withEventOrganization(UUID.randomUUID(),
                () -> service.createImport(body(importId, json)));
    }

    @Test
    void livesPolicySurvivesStorageAndRead() {
        String json = payload("").replace("\"ref\":\"d2\",", "\"ref\":\"d2\",\"lives_policy\":\"RECOVERY\",");
        CohortImport item = stored("h");
        item.setPayload(document.toMap(document.parse(body(importId, json)).payload()));
        when(imports.findById(importId)).thenReturn(Optional.of(item));

        Map<String, Object> stored = service.get(importId).payload();

        assertThat(stored.toString()).contains("lives_policy=RECOVERY");
        assertThat(document.fromMap(stored).units().get(0).challenges().get(1).livesPolicy()).isEqualTo("RECOVERY");
        assertThat(document.toMap(document.parse(body(importId, payload(""))).payload()).toString())
                .doesNotContain("lives_policy");
    }

    @Test
    void importedQuizRespectsIsVisibleFalse() {
        UUID sectionId = UUID.randomUUID();
        stubCreation(UUID.randomUUID(), sectionId);

        createImport(payload("").replace("\"ref\":\"qz1\",", "\"ref\":\"qz1\",\"is_visible\":false,"));

        verify(activities).createQuiz(eq(sectionId), any(), eq(false));
    }

    @Test
    void cohortBiomesArePersistedInTheSettingsOnlyWhenSent() {
        stubCreation(UUID.randomUUID(), UUID.randomUUID());
        createImport(payload("").replace("\"modality\":\"VIRTUAL\"",
                "\"modality\":\"VIRTUAL\",\"biomes\":[\"MEADOW\",\"SPACE\"]"));
        ArgumentCaptor<CreateCourseCohortRequestDto> request = ArgumentCaptor.forClass(CreateCourseCohortRequestDto.class);
        verify(cohorts).createCohort(request.capture());
        assertThat(((Map<?, ?>) request.getValue().getSettings()).get("biomes"))
                .isEqualTo(List.of("MEADOW", "SPACE"));
    }

    @Test
    void cohortWithoutBiomesDoesNotStoreTheKey() {
        stubCreation(UUID.randomUUID(), UUID.randomUUID());
        createImport(payload(""));
        ArgumentCaptor<CreateCourseCohortRequestDto> request = ArgumentCaptor.forClass(CreateCourseCohortRequestDto.class);
        verify(cohorts).createCohort(request.capture());
        assertThat(((Map<?, ?>) request.getValue().getSettings()).containsKey("biomes")).isFalse();
    }

    @Test
    void anOldImportWithoutPublishRowsExposesThemAsPendingAndAcceptsTheirRegistration() {
        CohortImport item = stored("h");
        when(imports.findLockedByImportId(importId)).thenReturn(Optional.of(item));
        when(imports.findById(importId)).thenReturn(Optional.of(item));
        List<CohortImportStep> old = ar.edu.utn.frc.tup.p4.services.courseimport.CourseImportPlan
                .steps(document.parse(body(importId, payload(""))).payload()).stream()
                .filter(s -> !s.key().startsWith("publish:")).map(s -> step(s.key(), "COMPLETED")).toList();
        when(steps.findAllByImportIdOrderByStepKey(importId)).thenReturn(old);
        CohortImportStep publish = step("publish:d1", "PENDING");
        when(steps.findById(any())).thenReturn(Optional.empty(), Optional.of(publish));

        service.updateStep(importId, "publish:d1",
                new CourseImportStepRequestDto("engine", "d1-id", "COMPLETED", null));

        ArgumentCaptor<CohortImportStep> saved = ArgumentCaptor.forClass(CohortImportStep.class);
        verify(steps, org.mockito.Mockito.atLeast(3)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(CohortImportStep::getStepKey).contains("publish:d1", "publish:d2");
        assertThat(publish.getStatus()).isEqualTo("COMPLETED");
        assertThat(service.get(importId).steps()).extracting(s -> s.stepKey()).contains("publish:d1", "publish:d2");
    }

    @Test
    void completeAnswers409WhenAPublishStepIsPending() {
        CohortImport item = stored("h");
        when(imports.findLockedByImportId(importId)).thenReturn(Optional.of(item));
        List<CohortImportStep> all = ar.edu.utn.frc.tup.p4.services.courseimport.CourseImportPlan
                .steps(document.parse(body(importId, payload(""))).payload()).stream()
                .map(s -> step(s.key(), s.key().equals("publish:d2") ? "PENDING" : "COMPLETED")).toList();
        when(steps.findAllByImportIdOrderByStepKey(importId)).thenReturn(all);

        CourseException missing = assertThrows(CourseException.class, () -> service.complete(importId));

        assertThat(missing.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_STEPS_INCOMPLETE);
        assertThat(missing.getParams()).containsEntry("missing", List.of("publish:d2"));
    }

    @Test
    void identicalReplayReturnsTheStoredImportWithoutCreatingAgain() {
        CohortImport stored = stored(document.hash(document.parse(body(importId, payload(""))).payload()));
        when(imports.findById(importId)).thenReturn(Optional.of(stored));

        CourseImportService.CreateResult replay = service.createImport(body(importId, payload("")));
        CourseImportResponseDto result = replay.response();

        assertThat(replay.replayed()).isTrue();
        assertThat(result.importId()).isEqualTo(importId);
        assertThat(result.sectionIds()).containsEntry("u1", UUID.fromString(stored.getSectionIds().get("u1")));
        verify(cohorts, never()).createCohort(any());
    }

    @Test
    void replayWithAnotherDocumentIsAConflict() {
        when(imports.findById(importId)).thenReturn(Optional.of(stored("other-hash")));

        CourseException conflict = rejected(payload(""));

        assertThat(conflict.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_IDEMPOTENCY_CONFLICT);
        assertThat(conflict.getStatus()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void theHashDoesNotDependOnKeyOrder() {
        String reordered = payload("").replace("\"format\":\"tpi.course-create/v1\",\"subject\":{\"id\":\"" + BASE
                + "\"},", "\"subject\":{\"id\":\"" + BASE + "\"},\"format\":\"tpi.course-create/v1\",")
                .replace("{\"text\":\"4\",\"correct\":true}", "{\"correct\":true,\"text\":\"4\"}");
        assertThat(reordered).isNotEqualTo(payload(""));
        assertThat(document.hash(document.parse(body(importId, reordered)).payload()))
                .isEqualTo(document.hash(document.parse(body(importId, payload(""))).payload()));
    }

    @Test
    void enqueueStoresAQueuedImportWithoutCreatingTheCourse() {
        CourseImportService.CreateResult[] holder = new CourseImportService.CreateResult[1];
        ar.edu.utn.frc.tup.p4.security.OrganizationScope.withEventOrganization(UUID.randomUUID(),
                () -> holder[0] = service.enqueue(body(importId, payload(""))));
        CourseImportService.CreateResult result = holder[0];

        assertThat(result.response().status()).isEqualTo(CohortImport.QUEUED);
        assertThat(result.replayed()).isFalse();
        ArgumentCaptor<CohortImport> saved = ArgumentCaptor.forClass(CohortImport.class);
        verify(imports).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(CohortImport.QUEUED);
        assertThat(saved.getValue().getNextAttemptAt()).isNotNull();
        verify(cohorts, never()).createCohort(any());
    }

    @Test
    void queueTimestampsAreAbsoluteEvenWhenTheJvmIsInTheInstitutionZone() {
        TimeZone previous = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("America/Argentina/Cordoba"));
        try {
            CourseImportService.CreateResult[] holder = new CourseImportService.CreateResult[1];
            ar.edu.utn.frc.tup.p4.security.OrganizationScope.withEventOrganization(UUID.randomUUID(),
                    () -> holder[0] = service.enqueue(body(importId, payload(""))));

            ArgumentCaptor<CohortImport> saved = ArgumentCaptor.forClass(CohortImport.class);
            verify(imports).save(saved.capture());
            assertThat(saved.getValue().getNextAttemptAt())
                    .isCloseTo(LocalDateTime.now(Clock.systemUTC()), within(5, ChronoUnit.SECONDS));
            assertThat(saved.getValue().getCreatedAt())
                    .isCloseTo(LocalDateTime.now(Clock.systemUTC()), within(5, ChronoUnit.SECONDS));
            // The document is only useful once the creation stops: a queued poll must stay small.
            assertThat(holder[0].response().payload()).isNull();
        } finally {
            TimeZone.setDefault(previous);
        }
    }

    @Test
    void aFinishedImportStillCarriesItsDocumentForResume() {
        CohortImport stored = stored(document.hash(document.parse(body(importId, payload(""))).payload()));
        when(imports.findById(importId)).thenReturn(Optional.of(stored));

        assertThat(service.get(importId).payload()).isNotNull();
    }

    @Test
    void dryRunValidatesAndPersistsNothing() {
        CourseImportResponseDto valid = service.validate(body(importId, payload("")));
        CourseImportResponseDto invalid = service.validate(body(importId, payload("").replace("Unit one", "")));

        assertThat(valid.valid()).isTrue();
        assertThat(valid.status()).isEqualTo("VALID");
        assertThat(invalid.valid()).isFalse();
        assertThat(invalid.violations()).extracting(v -> v.path()).contains("units[0].name");
        verify(imports, never()).save(any());
        verify(steps, never()).save(any());
        verify(cohorts, never()).createCohort(any());
        verify(subjects, never()).resolve(any());
    }

    @Test
    void documentSizeAndDepthAreStillEnforced() {
        String big = payload("").replace("\"Guide\"", "\"" + "a".repeat(1100 * 1024) + "\"");
        assertThat(rejected(big).getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_LIMIT_EXCEEDED);

        String deep = payload("").replace("\"statement\":\"Bean?\"", "\"statement\":\"Bean?\",\"answer\":{\"a\":{\"b\":{\"c\":{\"d\":{\"e\":1}}}}}");
        CourseException depth = rejected(deep);
        assertThat(depth.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_LIMIT_EXCEEDED);
        assertThat(depth.getParams()).containsEntry("path", "payload");
    }

    @Test
    void documentHasNoCountLimits() {
        StringBuilder units = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            units.append(",{\"ref\":\"x").append(i).append("\",\"name\":\"Unit ").append(i)
                    .append("\",\"sections\":[],\"challenges\":[]}");
        }
        CourseImportResponseDto result = service.validate(body(importId, payload(units.toString())));
        assertThat(result.valid()).isTrue();
    }

    @Test
    void credentialFieldsAreForbidden() {
        String withToken = payload("").replace("\"title\":\"Repo\"", "\"title\":\"Repo\",\"repositoryToken\":\"ghp_x\"");
        CourseException forbidden = rejected(withToken);
        assertThat(forbidden.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_FORBIDDEN_FIELD);
        assertThat(forbidden.getParams().get("path")).asString().endsWith("materials[1].repositoryToken");
    }

    @Test
    void refsMustBeUniqueAcrossTheDocument() {
        CourseException duplicated = rejected(payload("").replace("\"ref\":\"q1\"", "\"ref\":\"m1\""));
        assertThat(duplicated.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_DUPLICATE_REF);
        assertThat(rejected(payload("").replace("\"ref\":\"u1\"", "\"ref\":\"bad ref\"")).getCode())
                .isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_INVALID_REF);
    }

    @Test
    void contentRulesReportTheirPath() {
        assertThat(rejected(payload("").replace("https://github.com/a/b", "https://gitlab.com/a/b")).getParams())
                .containsEntry("path", "units[0].sections[0].materials[1].url");
        assertThat(rejected(payload("").replace("https://spring.io", "ftp://spring.io")).getCode())
                .isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_INVALID_URL);
        assertThat(rejected(payload("").replace(",\"statement\":\"Build a CRUD\"", "")).getParams())
                .containsEntry("path", "units[0].challenges[1].statement");
        assertThat(rejected(payload("").replace("{\"text\":\"4\",\"correct\":true}",
                "{\"text\":\"4\",\"correct\":false}")).getParams())
                .containsEntry("path", "units[0].sections[0].quizzes[0].questions[0].options");
        assertThat(rejected(payload("").replace("\"approval_threshold\":60", "\"approval_threshold\":101"))
                .getParams()).containsEntry("path", "units[0].challenges[0].approval_threshold");
        assertThat(rejected(payload("").replace("\"retries\":2", "\"retries\":-1")).getParams())
                .containsEntry("path", "units[0].challenges[0].retries");
        assertThat(rejected(payload("").replace("\"modality\":\"VIRTUAL\"", "\"unknown\":1")).getCode())
                .isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_INVALID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"List<String>", "Map<K, V>", "a<b", "x <= y"})
    void codeAndComparisonsAreNotMistakenForHtml(String text) {
        CourseImportResponseDto result = service.validate(body(importId,
                payload("").replace("Unit one", text)));

        assertThat(result.violations()).isEmpty();
        assertThat(result.valid()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"<script>x</script>", "<b>x</b>", "<!-- x -->", "<!DOCTYPE html>", "<IMG src=x>"})
    void realHtmlIsRejected(String text) {
        CourseImportResponseDto result = service.validate(body(importId,
                payload("").replace("Unit one", text)));

        assertThat(result.valid()).isFalse();
        assertThat(result.violations()).extracting(v -> v.path()).contains("units[0].name");
    }

    @Test
    void anAiBlockIsRejectedAsAnUnknownKey() {
        CourseException rejected = rejected(payload("").replaceFirst("}$",
                ",\"ai\":{\"tutor_enabled\":true,\"evaluator_skills\":[\"clean-code\"]}}"));

        assertThat(rejected.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_INVALID);
        assertThat(rejected.getParams()).containsEntry("path", "payload.ai");
    }

    @Test
    void theAiStepKeysAreUnknown() {
        when(imports.findLockedByImportId(importId)).thenReturn(Optional.of(stored("h")));
        when(steps.findById(any())).thenReturn(Optional.empty());

        for (String key : List.of("ai-tutor", "ai-evaluator-skills")) {
            CourseException unknown = assertThrows(CourseException.class, () -> service.updateStep(importId, key,
                    new CourseImportStepRequestDto("llm", null, "COMPLETED", null)));
            assertThat(unknown.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_UNKNOWN_STEP);
        }
    }

    @Test
    void completeSucceedsForAnAgentImportWhoseStepsAreAllCompleted() {
        CohortImport item = stored("h");
        item.setCreatedByAgent(true);
        when(imports.findLockedByImportId(importId)).thenReturn(Optional.of(item));
        List<CohortImportStep> all = ar.edu.utn.frc.tup.p4.services.courseimport.CourseImportPlan
                .steps(document.parse(body(importId, payload(""))).payload()).stream()
                .map(s -> step(s.key(), "COMPLETED")).toList();
        when(steps.findAllByImportIdOrderByStepKey(importId)).thenReturn(all);

        assertThat(service.complete(importId).status()).isEqualTo("COMPLETED");
    }

    @Test
    void completeSucceedsWithoutAnyAiStep() {
        CohortImport item = stored("h");
        when(imports.findLockedByImportId(importId)).thenReturn(Optional.of(item));
        List<CohortImportStep> all = ar.edu.utn.frc.tup.p4.services.courseimport.CourseImportPlan
                .steps(document.parse(body(importId, payload(""))).payload()).stream()
                .map(s -> step(s.key(), "COMPLETED")).toList();
        when(steps.findAllByImportIdOrderByStepKey(importId)).thenReturn(all);

        assertThat(all).extracting(CohortImportStep::getStepKey).noneMatch(key -> key.startsWith("ai-"));
        assertThat(service.complete(importId).status()).isEqualTo("COMPLETED");
    }

    @Test
    void unknownStepIsRejected() {
        when(imports.findLockedByImportId(importId)).thenReturn(Optional.of(stored("h")));
        when(steps.findById(any())).thenReturn(Optional.empty());

        CourseException unknown = assertThrows(CourseException.class, () -> service.updateStep(importId,
                "challenge:zz", new CourseImportStepRequestDto("engine", null, "COMPLETED", null)));

        assertThat(unknown.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_UNKNOWN_STEP);
        assertThat(unknown.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    /** The base payload with the template on its practical challenge d2. */
    private static String withTemplate() {
        return payload("").replace("\"language\":\"JAVA\"}", "\"language\":\"JAVA\",\"template\":" + TEMPLATE_JSON + "}");
    }

    @Test
    void templateStepFollowsThePracticalStepOnlyWhenThePracticalHasATemplate() {
        assertThat(CourseImportPlan.keys(document.parse(body(importId, payload(""))).payload()))
                .doesNotContain("template:d2");
        assertThat(CourseImportPlan.keys(document.parse(body(importId, withTemplate())).payload()))
                .containsSubsequence("practical:d2", "template:d2", "roadmap-node:d2", "publish:d2");
    }

    @Test
    void templateStepIsUnknownWhenTheRefHasNoTemplateOrDoesNotExist() {
        when(imports.findLockedByImportId(importId)).thenReturn(Optional.of(stored("h")));
        when(steps.findById(any())).thenReturn(Optional.empty());

        for (String key : List.of("template:d1", "template:zz")) {
            CourseException unknown = assertThrows(CourseException.class, () -> service.updateStep(importId, key,
                    new CourseImportStepRequestDto("practical", null, "COMPLETED", null)));
            assertThat(unknown.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_UNKNOWN_STEP);
        }
    }

    @Test
    void templateStepIsAcceptedWhenThePlanHasIt() {
        CohortImport item = stored("h");
        item.setPayload(document.toMap(document.parse(body(importId, withTemplate())).payload()));
        when(imports.findLockedByImportId(importId)).thenReturn(Optional.of(item));
        CohortImportStep step = step("template:d2", "PENDING");
        when(steps.findById(any())).thenReturn(Optional.of(step));

        service.updateStep(importId, "template:d2", new CourseImportStepRequestDto("practical", null, "COMPLETED", null));

        assertThat(step.getStatus()).isEqualTo("COMPLETED");
        verify(steps).save(step);
    }

    @Test
    void templateSurvivesStorageAndReadWithItsHash() {
        CohortImport item = stored("h");
        item.setPayload(document.toMap(document.parse(body(importId, withTemplate())).payload()));
        when(imports.findById(importId)).thenReturn(Optional.of(item));

        CourseImportPayloadDto back = document.fromMap(service.get(importId).payload());
        CourseImportPayloadDto.PracticalTemplate template = back.units().get(0).challenges().get(1).template();

        assertThat(template.starterFiles().get(0).path()).isEqualTo("src/main/java/ar/edu/utn/Main.java");
        assertThat(template.hiddenTests()).hasSize(1);
        assertThat(document.hash(back))
                .isEqualTo(document.hash(document.parse(body(importId, withTemplate())).payload()))
                .isNotEqualTo(document.hash(document.parse(body(importId, payload(""))).payload()));
    }

    @Test
    void stepFieldsAreLengthCheckedBeforeAnythingIsWritten() {
        CohortImport item = stored("h");
        when(imports.findLockedByImportId(importId)).thenReturn(Optional.of(item));
        CohortImportStep step = step("challenge:d1", "PENDING");
        when(steps.findById(any())).thenReturn(Optional.of(step));

        assertInvalidStep(new CourseImportStepRequestDto("s".repeat(81), null, "COMPLETED", null), "service");
        assertInvalidStep(new CourseImportStepRequestDto("engine", "r".repeat(65), "COMPLETED", null), "resource_id");
        assertInvalidStep(new CourseImportStepRequestDto("engine", null, "FAILED", "e".repeat(121)), "error_code");
        verify(steps, never()).save(any());
        assertThat(step.getService()).isEqualTo("course");
        assertThat(step.getResourceId()).isNull();
        assertThat(step.getStatus()).isEqualTo("PENDING");

        service.updateStep(importId, "challenge:d1",
                new CourseImportStepRequestDto("s".repeat(80), "r".repeat(64), "FAILED", "e".repeat(120)));
        assertThat(step.getService()).hasSize(80);
        assertThat(step.getResourceId()).hasSize(64);
        assertThat(step.getErrorCode()).hasSize(120);
        verify(steps).save(step);
    }

    private void assertInvalidStep(CourseImportStepRequestDto request, String field) {
        CourseException invalid = assertThrows(CourseException.class,
                () -> service.updateStep(importId, "challenge:d1", request));
        assertThat(invalid.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_INVALID);
        assertThat(invalid.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(invalid.getParams()).containsEntry("path", field);
    }

    @Test
    void serverOwnedStepsCannotBeReportedButGithubStepsCan() {
        CohortImport item = stored("h");
        when(imports.findLockedByImportId(importId)).thenReturn(Optional.of(item));
        for (String key : List.of("material:m1", "quiz:qz1")) {
            when(steps.findById(any())).thenReturn(Optional.of(step(key, "COMPLETED")));
            CourseException owned = assertThrows(CourseException.class, () -> service.updateStep(importId, key,
                    new CourseImportStepRequestDto("course", null, "SKIPPED", null)));
            assertThat(owned.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_STEP_SERVER_OWNED);
            assertThat(owned.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        }
        verify(steps, never()).save(any());

        CohortImportStep github = step("github:m2", "PENDING");
        when(steps.findById(any())).thenReturn(Optional.of(github));
        service.updateStep(importId, "github:m2", new CourseImportStepRequestDto("course", null, "COMPLETED", null));
        assertThat(github.getStatus()).isEqualTo("COMPLETED");
        verify(steps).save(github);
    }

    @Test
    void failedStepMakesTheImportIncomplete() {
        CohortImport item = stored("h");
        when(imports.findLockedByImportId(importId)).thenReturn(Optional.of(item));
        CohortImportStep step = step("challenge:d1", "PENDING");
        when(steps.findById(any())).thenReturn(Optional.of(step));
        when(steps.findAllByImportIdOrderByStepKey(importId)).thenReturn(List.of(step));

        assertThrows(CourseException.class, () -> service.updateStep(importId, "challenge:d1",
                new CourseImportStepRequestDto("engine", null, "DONE", null)));
        service.updateStep(importId, "challenge:d1", new CourseImportStepRequestDto("engine", null, "FAILED", "X"));

        assertThat(item.getStatus()).isEqualTo("INCOMPLETE");
        assertThat(step.getErrorCode()).isEqualTo("X");
    }

    @Test
    void completeWithMissingStepsAnswers409AndMarksIncomplete() {
        CohortImport item = stored("h");
        when(imports.findLockedByImportId(importId)).thenReturn(Optional.of(item));
        when(steps.findAllByImportIdOrderByStepKey(importId))
                .thenReturn(List.of(step("material:m1", "COMPLETED"), step("github:m2", "PENDING")));

        CourseException missing = assertThrows(CourseException.class, () -> service.complete(importId));

        assertThat(missing.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_STEPS_INCOMPLETE);
        assertThat(missing.getParams()).containsEntry("missing", List.of("github:m2"));
        assertThat(item.getStatus()).isEqualTo("INCOMPLETE");
        verify(imports).save(item);

        when(steps.findAllByImportIdOrderByStepKey(importId))
                .thenReturn(List.of(step("material:m1", "COMPLETED"), step("github:m2", "SKIPPED")));
        assertThat(service.complete(importId).status()).isEqualTo("COMPLETED");
    }

    @Test
    void anotherTeacherWithoutWriteAccessIsForbidden() {
        CohortImport item = stored("h");
        item.setCreatedBy(UUID.randomUUID());
        when(imports.findById(importId)).thenReturn(Optional.of(item));
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN)).when(policy).assertCanWrite(any(), any());

        CourseException denied = assertThrows(CourseException.class, () -> service.get(importId));
        assertThat(denied.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_FORBIDDEN);
        assertThat(denied.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void theCreatorWithoutWriteAccessCanReadButNotWrite() {
        CohortImport item = stored("h");
        when(imports.findById(importId)).thenReturn(Optional.of(item));
        when(imports.findLockedByImportId(importId)).thenReturn(Optional.of(item));
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN)).when(policy).assertCanWrite(any(), any());

        assertThat(service.get(importId).importId()).isEqualTo(importId);
        CourseException denied = assertThrows(CourseException.class, () -> service.updateStep(importId, "challenge:d1",
                new CourseImportStepRequestDto("engine", null, "COMPLETED", null)));
        assertThat(denied.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_FORBIDDEN);
        assertThat(denied.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void theCreatorOutsideTheOrganizationCannotRead() {
        CohortImport item = stored("h");
        item.setOrganizationId(UUID.randomUUID());
        when(imports.findById(importId)).thenReturn(Optional.of(item));

        assertThrows(ResponseStatusException.class, () -> ar.edu.utn.frc.tup.p4.security.OrganizationScope
                .withEventOrganization(UUID.randomUUID(), () -> service.get(importId)));
    }

    @Test
    void aCohortWriterWhoIsNotTheCreatorCanReadIt() {
        CohortImport item = stored("h");
        item.setCreatedBy(UUID.randomUUID());
        when(imports.findById(importId)).thenReturn(Optional.of(item));

        assertThat(service.get(importId).importId()).isEqualTo(importId);
    }

    @Test
    void doesNotCreateTheCourseWhenAnotherWorkerOwnsTheClaim() {
        CohortImport item = new CohortImport();
        item.setStatus(CohortImport.CREATING);
        item.setLockedBy("other-worker");
        when(imports.findLockedByImportId(importId)).thenReturn(Optional.of(item));

        service.process(importId, "this-worker");

        verify(cohorts, never()).createCohort(any());
    }

    @Test
    void aFailureHalfwayPropagatesSoTheTransactionRollsBack() {
        CourseCohort cohort = mock(CourseCohort.class);
        when(cohort.getId()).thenReturn(UUID.randomUUID());
        when(subjects.resolveForJob(any())).thenReturn(BASE);
        when(cohorts.createCohort(any())).thenReturn(cohort);
        when(sections.create(any(), any())).thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST));

        assertThrows(ResponseStatusException.class, () -> ar.edu.utn.frc.tup.p4.security.OrganizationScope
                .withEventOrganization(UUID.randomUUID(), () -> service.create(body(importId, payload("")))));
        verify(steps, never()).save(any());
    }

    @Test
    void listFiltersByStatusAndHidesImportsTheCallerCannotUse() {
        UUID cohortId = UUID.randomUUID();
        CohortImport running = stored("a");
        running.setCohortId(cohortId);
        CohortImport done = stored("b");
        done.setImportId(UUID.randomUUID());
        done.setCohortId(cohortId);
        done.setStatus("COMPLETED");
        when(imports.findAllByCohortIdOrderByCreatedAtAsc(cohortId)).thenReturn(List.of(running, done));

        assertThat(service.list(cohortId, List.of("IN_PROGRESS", "INCOMPLETE")))
                .extracting(CourseImportResponseDto::importId).containsExactly(importId);
        assertThat(service.list(cohortId, List.of())).hasSize(2);

        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN)).when(policy).assertCanWrite(any(), any());
        assertThat(service.list(cohortId, List.of())).isEmpty();
    }

    @Test
    void listChecksTheCohortOnceAndLoadsTheStepsOfAllImportsInOneQuery() {
        UUID cohortId = UUID.randomUUID();
        CohortImport first = stored("a");
        first.setCohortId(cohortId);
        CohortImport second = stored("b");
        second.setImportId(UUID.randomUUID());
        second.setCohortId(cohortId);
        when(imports.findAllByCohortIdOrderByCreatedAtAsc(cohortId)).thenReturn(List.of(first, second));
        CohortImportStep owned = new CohortImportStep();
        owned.setImportId(second.getImportId());
        owned.setStepKey("challenge:d1");
        owned.setService("engine");
        owned.setStatus("COMPLETED");
        when(steps.findAllByImportIdInOrderByStepKey(any())).thenReturn(List.of(owned));

        List<CourseImportResponseDto> listed = service.list(cohortId, List.of());

        assertThat(listed).extracting(CourseImportResponseDto::importId).containsExactly(importId, second.getImportId());
        assertThat(listed.get(0).steps()).isEmpty();
        assertThat(listed.get(1).steps()).extracting(s -> s.stepKey()).contains("challenge:d1");
        verify(policy, times(1)).assertCanWrite(cohortId, user);
        verify(steps, times(1)).findAllByImportIdInOrderByStepKey(any());
    }

    @Test
    void aCohortWithoutImportsListsNothing() {
        when(imports.findAllByCohortIdOrderByCreatedAtAsc(any())).thenReturn(List.of());
        assertThat(service.list(UUID.randomUUID(), List.of("IN_PROGRESS"))).isEmpty();
    }

    @Test
    void practicalTypeIsValidatedAndOnlyHashedWhenPresent() {
        String withType = payload("").replace("\"statement\":\"Build a CRUD\"",
                "\"statement\":\"Build a CRUD\",\"practical_type\":\"SQL_QUERY\"");
        var plain = document.parse(body(importId, payload(""))).payload();
        var typed = document.parse(body(importId, withType)).payload();
        assertThat(service.validate(body(importId, withType)).valid()).isTrue();
        assertThat(document.toMap(plain).toString()).doesNotContain("practical_type");
        assertThat(document.hash(typed)).isNotEqualTo(document.hash(plain));

        CourseException invalid = rejected(withType.replace("SQL_QUERY", "QUIZ"));
        assertThat(invalid.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_INVALID_ENUM);
        assertThat(invalid.getParams()).containsEntry("path", "units[0].challenges[1].practical_type");
    }

    @Test
    void integersMustBeJsonIntegers() {
        CourseException text = rejected(payload("").replace("\"modality\":\"VIRTUAL\"",
                "\"modality\":\"VIRTUAL\",\"max_students\":\"30\""));
        assertThat(text.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_INVALID_TYPE);
        assertThat(text.getParams()).containsEntry("path", "cohort.max_students");

        CourseException fraction = rejected(payload("").replace("\"modality\":\"VIRTUAL\"",
                "\"modality\":\"VIRTUAL\",\"max_students\":1.5"));
        assertThat(fraction.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_NOT_INTEGER);
        assertThat(fraction.getParams()).containsEntry("path", "cohort.max_students");

        CourseException retries = rejected(payload("").replace("\"retries\":2", "\"retries\":\"2\""));
        assertThat(retries.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_INVALID_TYPE);
        assertThat(retries.getParams()).containsEntry("path", "units[0].challenges[0].retries");

        CourseException retriesFraction = rejected(payload("").replace("\"retries\":2", "\"retries\":1.5"));
        assertThat(retriesFraction.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_NOT_INTEGER);
    }

    @Test
    void approvalThresholdMustBeAJsonInteger() {
        CourseException text = rejected(payload("").replace("\"approval_threshold\":60", "\"approval_threshold\":\"70\""));
        assertThat(text.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_INVALID_TYPE);
        assertThat(text.getParams()).containsEntry("path", "units[0].challenges[0].approval_threshold");

        CourseException fraction = rejected(payload("").replace("\"approval_threshold\":60",
                "\"approval_threshold\":70.5"));
        assertThat(fraction.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_NOT_INTEGER);
        assertThat(fraction.getParams()).containsEntry("path", "units[0].challenges[0].approval_threshold");

        assertThat(service.validate(body(importId, payload("").replace("\"approval_threshold\":60",
                "\"approval_threshold\":70"))).valid()).isTrue();
    }

    @Test
    void todayIsTakenInTheInstitutionZoneNotTheServerZone() {
        // 02:30 UTC on 2026-11-05 is still 2026-11-04 in Cordoba (UTC-3).
        CourseImportService atCordoba = serviceAt(Clock.fixed(Instant.parse("2026-11-05T02:30:00Z"), CORDOBA));

        CourseImportResponseDto sameDay = atCordoba.validate(body(importId, withDates("2026-11-04", "2027-02-01")));
        assertThat(sameDay.valid()).isTrue();

        CourseImportResponseDto yesterday = atCordoba.validate(body(importId,
                withDates("2026-11-03", "2027-02-01")));
        assertThat(yesterday.valid()).isFalse();
        assertThat(yesterday.violations()).anySatisfy(violation -> {
            assertThat(violation.code()).isEqualTo("COURSE_IMPORT_DATE_IN_PAST");
            assertThat(violation.path()).isEqualTo("cohort.start_date");
        });
    }

    @Test
    void aDocumentWithoutUnitsIsValid() {
        String withoutUnits = payload("").replaceFirst(",\"units\":\\[.*\\]\\}$", "}");
        assertThat(withoutUnits).doesNotContain("\"units\"");

        CourseImportResponseDto result = service.validate(body(importId, withoutUnits));

        assertThat(result.valid()).isTrue();
        assertThat(result.violations()).isEmpty();
    }

    @Test
    void dryRunReportsACohortNameThatIsAlreadyTaken() {
        when(cohorts.isDisplayNameTaken(any())).thenReturn(true);

        CourseImportResponseDto result = service.validate(body(importId, payload("")));

        assertThat(result.valid()).isFalse();
        assertThat(result.status()).isEqualTo("INVALID");
        assertThat(result.violations()).containsExactly(new CourseImportViolationDto("COURSE_IMPORT_NAME_TAKEN",
                "cohort.display_name", "A cohort with this name already exists"));
        verify(imports, never()).save(any());
        verify(cohorts, never()).createCohort(any());
    }

    @Test
    void dryRunAcceptsAFreeCohortName() {
        when(cohorts.isDisplayNameTaken(any())).thenReturn(false);

        CourseImportResponseDto result = service.validate(body(importId, payload("")));

        assertThat(result.valid()).isTrue();
        assertThat(result.status()).isEqualTo("VALID");
        assertThat(result.violations()).isEmpty();
    }

    @Test
    void aControlCharacterInANameIsRejectedBeforeAnythingIsPersisted() {
        CourseException rejected = rejected(payload("").replace("Prog IV 2027", "Prog\\u0000IV 2027"));

        assertThat(rejected.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_INVALID_CHARACTERS);
        assertThat(rejected.getParams()).containsEntry("path", "cohort.display_name");
        verify(imports, never()).save(any());
        verify(cohorts, never()).createCohort(any());
    }

    private CohortImport stored(String hash) {
        CohortImport item = new CohortImport();
        item.setImportId(importId);
        item.setCreatedBy(user);
        item.setCohortId(UUID.randomUUID());
        item.setStatus("IN_PROGRESS");
        item.setPayloadHash(hash);
        item.setPayload(document.toMap(document.parse(body(importId, payload(""))).payload()));
        item.setSectionIds(new java.util.LinkedHashMap<>(Map.of("u1", UUID.randomUUID().toString())));
        item.setMaterialIds(new java.util.LinkedHashMap<>());
        item.setCreatedAt(LocalDateTime.now());
        item.setUpdatedAt(LocalDateTime.now());
        return item;
    }

    private CohortImportStep step(String key, String status) {
        CohortImportStep step = new CohortImportStep();
        step.setImportId(importId);
        step.setStepKey(key);
        step.setService("course");
        step.setStatus(status);
        return step;
    }
}
