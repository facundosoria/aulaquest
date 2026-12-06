package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.clients.ChallengeAttemptsClient;
import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.AnswerSubmissionDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateQuestionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateSurveyTemplateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateTemplateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.SubmitSurveyRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.SurveyQuestionTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.SurveySectionTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateQuestionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateSurveyTemplateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateTemplateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterResponse;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortSurvey;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveyAnswer;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveyQuestion;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveySection;
import ar.edu.utn.frc.tup.p4.entities.CohortSurveySubmission;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.IntegrationOutboxEvent;
import ar.edu.utn.frc.tup.p4.entities.SurveyQuestionType;
import ar.edu.utn.frc.tup.p4.entities.SurveySectionType;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplate;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplateQuestion;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplateSection;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveyAnswerRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveyParticipantRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveyRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortSurveySubmissionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrationOutboxEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.SurveyTemplateRepository;
import ar.edu.utn.frc.tup.p4.services.courseParameter.BackofficeParameterCache;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.services.kafka.KafkaEventPublisher;
import ar.edu.utn.frc.tup.p4.services.survey.CohortSurveyActivationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveImports", "PMD.CouplingBetweenObjects", "PMD.AvoidDuplicateLiterals"})
class SurveyControllersIntegrationTest {

    private static final String BASE = "/api/course";
    private static final int NPS_DEFAULT_SCORE = 10;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private IntegrationOutboxEventRepository outboxEventRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    @Autowired
    private CourseCohortProfessorRepository professorRepository;

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private SurveyTemplateRepository templateRepository;

    @Autowired
    private CohortSurveyRepository surveyRepository;

    @Autowired
    private CohortSurveyParticipantRepository participantRepository;

    @Autowired
    private CohortSurveySubmissionRepository submissionRepository;

    @Autowired
    private CohortSurveyAnswerRepository answerRepository;

    @Autowired
    private CohortSurveyActivationService activationService;

    @MockitoBean
    private KafkaEventPublisher kafkaEventPublisher;

    @MockitoBean
    private ChallengeAttemptsClient challengeAttemptsClient;

    @MockitoBean
    private UsersProfileClient usersProfileClient;

    @MockitoBean
    private BackofficeParameterCache backofficeParameterCache;

    private UUID studentId;
    private UUID professorId;
    private CourseCohort cohort;
    private CohortSurvey activatedSurvey;

    @BeforeEach
    void setUp() {
        studentId = UUID.randomUUID();
        professorId = UUID.randomUUID();

        org.mockito.Mockito.lenient().when(kafkaEventPublisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(java.util.concurrent.CompletableFuture.completedFuture(null));

        BackofficeParameterResponse anonymityThreshold = new BackofficeParameterResponse();
        anonymityThreshold.setValue(5);
        org.mockito.Mockito.lenient().when(backofficeParameterCache.getEffective(any(UUID.class), any(String.class)))
                .thenReturn(java.util.Optional.of(anonymityThreshold));

        Institution institution = institutionRepository.findAll().stream().findFirst()
                .orElseGet(() -> institutionRepository.save(new Institution("UTN-FRC", true)));

        CourseBase courseBase = courseBaseRepository.findAll().stream().findFirst()
                .orElseGet(() -> courseBaseRepository.save(TestOrganization.courseBase(institution, "Programación III")));

        cohort = new CourseCohort(courseBase, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 7, 1));
        cohort.setStatus(CohortStatus.ACTIVE);
        cohort = courseCohortRepository.save(cohort);

        CourseCohortProfessor profAssignment = CourseCohortProfessor.builder()
                .courseCohort(cohort)
                .professorId(professorId)
                .role(CohortProfessorRole.PROFESSOR)
                .institutionalEmail("usuario131@example.com")
                .active(true)
                .build();
        professorRepository.save(profAssignment);

        Enrollment enrollment = Enrollment.builder()
                .courseCohort(cohort)
                .studentId(studentId)
                .status(EnrollmentStatus.VALIDATED)
                .enrollmentType(Enrollment.TYPE_ROSTER_MATCH)
                .active(true)
                .build();
        enrollmentRepository.save(enrollment);

        SurveyTemplate defaultTemplate = templateRepository.findBySystemDefaultTrueAndActiveTrue()
                .orElseGet(() -> {
                    SurveyTemplate t = SurveyTemplate.builder()
                            .title("Evaluación Académica Default")
                            .description("Plantilla institucional")
                            .systemDefault(true)
                            .active(true)
                            .sections(new ArrayList<>())
                            .build();

                    SurveyTemplateSection sectionGeneral = SurveyTemplateSection.builder()
                            .surveyTemplate(t)
                            .title("1. Asignatura")
                            .sectionType(SurveySectionType.GENERAL)
                            .orderIndex(1)
                            .active(true)
                            .questions(new ArrayList<>())
                            .build();

                    SurveyTemplateQuestion qNps = SurveyTemplateQuestion.builder()
                            .section(sectionGeneral)
                            .questionText("Recomendación")
                            .questionType(SurveyQuestionType.SCALE_NPS_1_10)
                            .required(true)
                            .orderIndex(1)
                            .active(true)
                            .build();
                    sectionGeneral.getQuestions().add(qNps);

                    SurveyTemplateQuestion qText = SurveyTemplateQuestion.builder()
                            .section(sectionGeneral)
                            .questionText("Comentario general")
                            .questionType(SurveyQuestionType.TEXT)
                            .required(false)
                            .orderIndex(2)
                            .active(true)
                            .build();
                    sectionGeneral.getQuestions().add(qText);

                    SurveyTemplateSection sectionDocente = SurveyTemplateSection.builder()
                            .surveyTemplate(t)
                            .title("2. Desempeño Docente")
                            .sectionType(SurveySectionType.PER_PROFESSOR)
                            .orderIndex(2)
                            .active(true)
                            .questions(new ArrayList<>())
                            .build();

                    SurveyTemplateQuestion qProf = SurveyTemplateQuestion.builder()
                            .section(sectionDocente)
                            .questionText("Claridad pedagógica")
                            .questionType(SurveyQuestionType.SCALE_UTN_STANDARD)
                            .required(true)
                            .orderIndex(1)
                            .active(true)
                            .build();

                    sectionDocente.getQuestions().add(qProf);

                    t.getSections().add(sectionGeneral);
                    t.getSections().add(sectionDocente);
                    return templateRepository.save(t);
                });

        cohort.setStatus(CohortStatus.ARCHIVED);
        courseCohortRepository.save(cohort);
        activatedSurvey = activationService.activateSurveyForCohort(cohort, UUID.randomUUID()).orElseThrow();
    }

    private MockMvc asUser(UUID userId, String role) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", userId.toString())
                        .header("X-User-Roles", role))
                .build();
    }

    private List<AnswerSubmissionDto> buildValidAnswers(CohortSurvey survey, UUID profId) {
        List<AnswerSubmissionDto> answers = new ArrayList<>();
        for (CohortSurveySection section : survey.getSections()) {
            for (CohortSurveyQuestion question : section.getQuestions()) {
                AnswerSubmissionDto answer = new AnswerSubmissionDto().questionId(question.getId());
                if (section.getSectionType() == SurveySectionType.PER_PROFESSOR) {
                    answer.targetProfessorId(profId).selectedOption("EXCELENTE");
                } else if (question.getQuestionType() == SurveyQuestionType.SCALE_NPS_1_10) {
                    answer.numericValue(NPS_DEFAULT_SCORE);
                } else if (question.getQuestionType() == SurveyQuestionType.TEXT) {
                    answer.textValue("Todo excelente");
                } else {
                    answer.selectedOption("EXCELENTE");
                }
                answers.add(answer);
            }
        }
        return answers;
    }

    @Test
    void getPendingSurveysReturnsArchivedCohortForEnrolledStudent() throws Exception {
        asUser(studentId, "STUDENT")
                .perform(get(BASE + "/students/me/pending-surveys"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$[0].subject_name", is("Programación III")));
    }

    @Test
    void getSurveyFormReturnsSectionsAndProfessors() throws Exception {
        asUser(studentId, "STUDENT")
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/survey"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.professors", hasSize(1)))
                .andExpect(jsonPath("$.professors[0].professor_id", is(professorId.toString())))
                .andExpect(jsonPath("$.sections", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    void submitSurveyAndVerifyAnonymityAndSubsequentPendingListEmpty() throws Exception {
        List<AnswerSubmissionDto> answers = buildValidAnswers(activatedSurvey, professorId);
        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(answers);

        asUser(studentId, "STUDENT")
                .perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/survey/responses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNoContent());

        // Participant checklist is recorded
        assertTrue(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(
                activatedSurvey.getId(), studentId));

        // Submissions exist anonymously
        assertEquals(1, submissionRepository.countByCohortSurveyIdAndActiveTrue(activatedSurvey.getId()));

        // Student pending list is now empty (block released)
        asUser(studentId, "STUDENT")
                .perform(get(BASE + "/students/me/pending-surveys"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void submitSurveyTwiceReturnsConflict() throws Exception {
        List<AnswerSubmissionDto> answers = buildValidAnswers(activatedSurvey, professorId);
        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(answers);

        asUser(studentId, "STUDENT")
                .perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/survey/responses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNoContent());

        asUser(studentId, "STUDENT")
                .perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/survey/responses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict());
    }

    @Test
    void studentCannotAccessGeneralAnalytics() throws Exception {
        asUser(studentId, "STUDENT")
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/survey/analytics/general"))
                .andExpect(status().isForbidden());
    }

    @Test
    void staffCanAccessGeneralAnalytics() throws Exception {
        asUser(professorId, "PROFESSOR")
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/survey/analytics/general"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id", is(cohort.getId().toString())));
    }

    @Test
    void adminCanListTemplates() throws Exception {
        UUID adminId = UUID.randomUUID();
        asUser(adminId, "ADMIN")
                .perform(get(BASE + "/survey-templates"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(1))));
    }

    @Test
    void studentCannotListTemplates() throws Exception {
        asUser(studentId, "STUDENT")
                .perform(get(BASE + "/survey-templates"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCannotAssignTemplateToArchivedCohort() throws Exception {
        UUID adminId = UUID.randomUUID();
        SurveyTemplate template = templateRepository.findAllByActiveTrue().getFirst();

        asUser(adminId, "ADMIN")
                .perform(put(BASE + "/course-cohorts/" + cohort.getId() + "/survey/template/" + template.getId()))
                .andExpect(status().isConflict());
    }

    @Test
    void staffCanAccessProfessorAnalytics() throws Exception {
        asUser(professorId, "PROFESSOR")
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/survey/analytics/professors"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.evaluations", hasSize(0)));
    }

    @Test
    void staffCanAccessCommentsAnalytics() throws Exception {
        CohortSurveyQuestion textQuestion = activatedSurvey.getSections().stream()
                .filter(s -> s.isActive() && s.getSectionType() != SurveySectionType.PER_PROFESSOR)
                .flatMap(s -> s.getQuestions().stream())
                .filter(q -> q.isActive() && q.getQuestionType() == SurveyQuestionType.TEXT)
                .findFirst()
                .orElseThrow();
        UUID questionId = textQuestion.getId();

        asUser(professorId, "PROFESSOR")
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/survey/analytics/comments")
                        .param("questionId", questionId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.page").isNumber())
                .andExpect(jsonPath("$.size").isNumber())
                .andExpect(jsonPath("$.total_elements").isNumber())
                .andExpect(jsonPath("$.total_pages").isNumber());
    }

    @Test
    void staffCanAccessCommentsAndGeneralAnalyticsWhenClosedAndThresholdMet() throws Exception {
        CohortSurveyQuestion textQuestion = activatedSurvey.getSections().stream()
                .filter(s -> s.isActive() && s.getSectionType() != SurveySectionType.PER_PROFESSOR)
                .flatMap(s -> s.getQuestions().stream())
                .filter(q -> q.isActive() && q.getQuestionType() == SurveyQuestionType.TEXT)
                .findFirst()
                .orElseThrow();

        for (int i = 0; i < 5; i++) {
            CohortSurveySubmission submission = submissionRepository.save(CohortSurveySubmission.builder()
                    .cohortSurvey(activatedSurvey)
                    .active(true)
                    .build());
            answerRepository.save(CohortSurveyAnswer.builder()
                    .submission(submission)
                    .question(textQuestion)
                    .textValue("Gran experiencia " + i)
                    .active(true)
                    .build());
        }

        activatedSurvey.setClosedAt(LocalDateTime.now(ZoneOffset.UTC));
        surveyRepository.save(activatedSurvey);

        asUser(professorId, "PROFESSOR")
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/survey/analytics/general"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text_questions[0].comments_count", is(5)));

        asUser(professorId, "PROFESSOR")
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/survey/analytics/comments")
                        .param("questionId", textQuestion.getId().toString())
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(5)))
                .andExpect(jsonPath("$.content[0].question_text", is(textQuestion.getQuestionText())))
                .andExpect(jsonPath("$.content[0].text_value", notNullValue()))
                .andExpect(jsonPath("$.content[0].answer_id").doesNotExist())
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.size", is(10)))
                .andExpect(jsonPath("$.total_elements", is(5)))
                .andExpect(jsonPath("$.total_pages", is(1)));
    }

    @Test
    void getSurveyCommentsRejectsInvalidPagination() throws Exception {
        CohortSurveyQuestion textQuestion = activatedSurvey.getSections().stream()
                .filter(s -> s.isActive() && s.getSectionType() != SurveySectionType.PER_PROFESSOR)
                .flatMap(s -> s.getQuestions().stream())
                .filter(q -> q.isActive() && q.getQuestionType() == SurveyQuestionType.TEXT)
                .findFirst()
                .orElseThrow();

        asUser(professorId, "PROFESSOR")
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/survey/analytics/comments")
                        .param("questionId", textQuestion.getId().toString())
                        .param("page", "-1"))
                .andExpect(status().isBadRequest());

        asUser(professorId, "PROFESSOR")
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/survey/analytics/comments")
                        .param("questionId", textQuestion.getId().toString())
                        .param("size", "0"))
                .andExpect(status().isBadRequest());

        asUser(professorId, "PROFESSOR")
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/survey/analytics/comments")
                        .param("questionId", textQuestion.getId().toString())
                        .param("size", "101"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getSurveyCommentsRejectsNonTextQuestion() throws Exception {
        CohortSurveyQuestion nonTextQuestion = activatedSurvey.getSections().stream()
                .flatMap(s -> s.getQuestions().stream())
                .filter(q -> q.getQuestionType() != SurveyQuestionType.TEXT)
                .findFirst()
                .orElseThrow();

        asUser(professorId, "PROFESSOR")
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/survey/analytics/comments")
                        .param("questionId", nonTextQuestion.getId().toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void textAnswerPagesHaveStableOrderWithoutRepeatsOrGaps() {
        CohortSurveyQuestion textQuestion = activatedSurvey.getSections().stream()
                .flatMap(section -> section.getQuestions().stream())
                .filter(question -> question.getQuestionType() == SurveyQuestionType.TEXT)
                .findFirst()
                .orElseThrow();

        for (int i = 0; i < 5; i++) {
            CohortSurveySubmission submission = submissionRepository.save(CohortSurveySubmission.builder()
                    .cohortSurvey(activatedSurvey)
                    .build());
            answerRepository.save(CohortSurveyAnswer.builder()
                    .submission(submission)
                    .question(textQuestion)
                    .textValue("Comentario " + i)
                    .active(true)
                    .build());
        }

        Page<CohortSurveyAnswer> firstPage = answerRepository.findTextAnswersByQuestionId(
                textQuestion.getId(), PageRequest.of(0, 2));
        Page<CohortSurveyAnswer> secondPage = answerRepository.findTextAnswersByQuestionId(
                textQuestion.getId(), PageRequest.of(1, 2));
        Page<CohortSurveyAnswer> allAnswers = answerRepository.findTextAnswersByQuestionId(
                textQuestion.getId(), PageRequest.of(0, 5));

        List<CohortSurveyAnswer> pagedAnswers = new ArrayList<>(firstPage.getContent());
        pagedAnswers.addAll(secondPage.getContent());
        List<UUID> answerIds = pagedAnswers.stream().map(CohortSurveyAnswer::getId).toList();

        assertEquals(2, firstPage.getNumberOfElements());
        assertEquals(2, secondPage.getNumberOfElements());
        assertEquals(5, firstPage.getTotalElements());
        assertEquals(4, answerIds.stream().distinct().count());
        assertEquals(allAnswers.getContent().subList(0, 4).stream().map(CohortSurveyAnswer::getId).toList(),
                answerIds);
        assertTrue(answerIds.get(0).toString().compareTo(answerIds.get(1).toString()) < 0);
        assertTrue(answerIds.get(1).toString().compareTo(answerIds.get(2).toString()) < 0);
        assertTrue(answerIds.get(2).toString().compareTo(answerIds.get(3).toString()) < 0);
    }

    @Test
    void adminCanGetSurveyTemplateById() throws Exception {
        UUID adminId = UUID.randomUUID();
        SurveyTemplate template = templateRepository.findAllByActiveTrue().getFirst();

        asUser(adminId, "ADMIN")
                .perform(get(BASE + "/survey-templates/" + template.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(template.getId().toString())))
                .andExpect(jsonPath("$.title", is(template.getTitle())));
    }

    @Test
    void adminGetSurveyTemplateByIdNotFoundReturns404() throws Exception {
        UUID adminId = UUID.randomUUID();

        asUser(adminId, "ADMIN")
                .perform(get(BASE + "/survey-templates/" + UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void adminCanAssignTemplateToActiveCohort() throws Exception {
        UUID adminId = UUID.randomUUID();
        SurveyTemplate template = templateRepository.findAllByActiveTrue().getFirst();

        CourseCohort activeCohort = new CourseCohort(
                cohort.getCourseBase(), LocalDate.of(2026, 8, 1), LocalDate.of(2026, 12, 1));
        activeCohort.setStatus(CohortStatus.ACTIVE);
        activeCohort = courseCohortRepository.save(activeCohort);

        asUser(adminId, "ADMIN")
                .perform(put(BASE + "/course-cohorts/" + activeCohort.getId() + "/survey/template/" + template.getId()))
                .andExpect(status().isNoContent());
    }

    @Test
    void studentCannotAssignTemplate() throws Exception {
        SurveyTemplate template = templateRepository.findAllByActiveTrue().getFirst();

        asUser(studentId, "STUDENT")
                .perform(put(BASE + "/course-cohorts/" + cohort.getId() + "/survey/template/" + template.getId()))
                .andExpect(status().isForbidden());
    }

    @Test
    void submitSurveyWithEmptyAnswersReturnsBadRequest() throws Exception {
        SubmitSurveyRequestDto emptyRequest = new SubmitSurveyRequestDto().answers(List.of());

        asUser(studentId, "STUDENT")
                .perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/survey/responses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(emptyRequest)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void adminCanPerformFullCrudOnSurveyTemplateAndQuestions() throws Exception {
        UUID adminId = UUID.randomUUID();

        // 1. Create template
        CreateSurveyTemplateRequestDto createReq = new CreateSurveyTemplateRequestDto()
                .title("Encuesta Personalizada 2026")
                .description("Plantilla de prueba para cátedra especial");

        String createRes = asUser(adminId, "ADMIN")
                .perform(post(BASE + "/survey-templates")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title", is("Encuesta Personalizada 2026")))
                .andExpect(jsonPath("$.system_default", is(false)))
                .andReturn().getResponse().getContentAsString();

        UUID templateId = UUID.fromString(objectMapper.readTree(createRes).get("id").asText());

        // 2. Clone template
        asUser(adminId, "ADMIN")
                .perform(post(BASE + "/survey-templates/" + templateId + "/clone"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title", is("Copia de Encuesta Personalizada 2026")));

        // 3. Update template metadata
        UpdateSurveyTemplateRequestDto updateReq = new UpdateSurveyTemplateRequestDto()
                .title("Encuesta Personalizada Modificada")
                .description("Descripción actualizada");

        asUser(adminId, "ADMIN")
                .perform(put(BASE + "/survey-templates/" + templateId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title", is("Encuesta Personalizada Modificada")));

        // 4. Add section
        CreateTemplateSectionRequestDto createSec = new CreateTemplateSectionRequestDto()
                .title("Sección Extra")
                .description("Instrucciones")
                .sectionType(SurveySectionTypeDto.GENERAL)
                .orderIndex(1);

        String secRes = asUser(adminId, "ADMIN")
                .perform(post(BASE + "/survey-templates/" + templateId + "/sections")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createSec)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title", is("Sección Extra")))
                .andReturn().getResponse().getContentAsString();

        UUID sectionId = UUID.fromString(objectMapper.readTree(secRes).get("section_id").asText());

        // 5. Add question to section
        CreateQuestionRequestDto createQ = new CreateQuestionRequestDto()
                .questionText("¿Qué te pareció el laboratorio?")
                .questionType(SurveyQuestionTypeDto.SCALE_UTN_STANDARD)
                .required(true)
                .orderIndex(1);

        String qRes = asUser(adminId, "ADMIN")
                .perform(post(BASE + "/survey-templates/" + templateId + "/sections/" + sectionId + "/questions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createQ)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.question_text", is("¿Qué te pareció el laboratorio?")))
                .andReturn().getResponse().getContentAsString();

        UUID questionId = UUID.fromString(objectMapper.readTree(qRes).get("question_id").asText());

        // 6. Update question
        UpdateQuestionRequestDto updateQ = new UpdateQuestionRequestDto()
                .questionText("¿Qué te parecieron las clases de laboratorio?")
                .questionType(SurveyQuestionTypeDto.SCALE_NPS_1_10)
                .required(false)
                .orderIndex(2);

        asUser(adminId, "ADMIN")
                .perform(put(BASE + "/survey-templates/" + templateId + "/sections/" + sectionId + "/questions/" + questionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateQ)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.question_text", is("¿Qué te parecieron las clases de laboratorio?")))
                .andExpect(jsonPath("$.required", is(false)));

        // 7. Delete question
        asUser(adminId, "ADMIN")
                .perform(delete(BASE + "/survey-templates/" + templateId + "/sections/" + sectionId + "/questions/" + questionId))
                .andExpect(status().isNoContent());

        // 8. Delete section
        asUser(adminId, "ADMIN")
                .perform(delete(BASE + "/survey-templates/" + templateId + "/sections/" + sectionId))
                .andExpect(status().isNoContent());

        // 9. Delete template
        asUser(adminId, "ADMIN")
                .perform(delete(BASE + "/survey-templates/" + templateId))
                .andExpect(status().isNoContent());
    }

    @Test
    void adminCannotModifyOrDeleteSystemDefaultTemplate() throws Exception {
        UUID adminId = UUID.randomUUID();
        SurveyTemplate defaultTemplate = templateRepository.findBySystemDefaultTrueAndActiveTrue().orElseThrow();

        // Attempting to delete default template must return 409 Conflict
        asUser(adminId, "ADMIN")
                .perform(delete(BASE + "/survey-templates/" + defaultTemplate.getId()))
                .andExpect(status().isConflict());

        // Attempting to update default template must return 409 Conflict
        UpdateSurveyTemplateRequestDto updateReq = new UpdateSurveyTemplateRequestDto()
                .title("Modificando Default");

        asUser(adminId, "ADMIN")
                .perform(put(BASE + "/survey-templates/" + defaultTemplate.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateReq)))
                .andExpect(status().isConflict());
    }

    @Test
    void studentCannotAccessSurveyTemplateCrudEndpoints() throws Exception {
        CreateSurveyTemplateRequestDto createReq = new CreateSurveyTemplateRequestDto()
                .title("Intento de Alumno");

        asUser(studentId, "STUDENT")
                .perform(post(BASE + "/survey-templates")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isForbidden());
    }

    @Test
    void professorOutsideCohortCannotAccessGeneralAnalytics() throws Exception {
        asUser(UUID.randomUUID(), "PROFESSOR")
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/survey/analytics/general"))
                .andExpect(status().isForbidden());
    }

    @Test
    void professorOutsideCohortCannotAccessCommentsAnalytics() throws Exception {
        UUID questionId = activatedSurvey.getSections().getFirst().getQuestions().getFirst().getId();

        asUser(UUID.randomUUID(), "PROFESSOR")
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/survey/analytics/comments")
                        .param("questionId", questionId.toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    void managerCanAccessGeneralAnalyticsWhenAssigned() throws Exception {
        UUID managerId = UUID.randomUUID();
        asUser(managerId, "GESTOR")
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/survey/analytics/general"))
                .andExpect(status().isForbidden());

        professorRepository.save(CourseCohortProfessor.builder()
                .courseCohort(cohort)
                .professorId(managerId)
                .role(CohortProfessorRole.GESTOR)
                .active(true)
                .build());

        asUser(managerId, "GESTOR")
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/survey/analytics/general"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.text_questions").isArray());
    }

    @Test
    void commentsAnalyticsRejectsQuestionFromAnotherSurvey() throws Exception {
        asUser(professorId, "PROFESSOR")
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/survey/analytics/comments")
                        .param("questionId", UUID.randomUUID().toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void submitSurveyWithOutOfRangeNpsReturnsBadRequest() throws Exception {
        List<AnswerSubmissionDto> answers = new ArrayList<>();
        for (CohortSurveySection section : activatedSurvey.getSections()) {
            for (CohortSurveyQuestion question : section.getQuestions()) {
                AnswerSubmissionDto answer = new AnswerSubmissionDto().questionId(question.getId());
                if (section.getSectionType() == SurveySectionType.PER_PROFESSOR) {
                    answer.targetProfessorId(professorId).selectedOption("EXCELENTE");
                } else if (question.getQuestionType() == SurveyQuestionType.SCALE_NPS_1_10) {
                    answer.selectedOption("11");
                } else {
                    answer.selectedOption("EXCELENTE");
                }
                answers.add(answer);
            }
        }
        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(answers);

        asUser(studentId, "STUDENT")
                .perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/survey/responses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void submitSurveyIgnoresDuplicateAnswersInPayload() throws Exception {
        List<AnswerSubmissionDto> answers = buildValidAnswers(activatedSurvey, professorId);
        List<AnswerSubmissionDto> duplicated = new ArrayList<>(answers);
        duplicated.addAll(answers);
        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(duplicated);

        asUser(studentId, "STUDENT")
                .perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/survey/responses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNoContent());

        assertTrue(participantRepository.existsByCohortSurveyIdAndStudentIdAndActiveTrue(
                activatedSurvey.getId(), studentId));
    }

    @Test
    void pendingSurveysExcludesSoftDeletedCohort() throws Exception {
        cohort.deactivate();
        courseCohortRepository.save(cohort);

        asUser(studentId, "STUDENT")
                .perform(get(BASE + "/students/me/pending-surveys"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void pendingSurveysExcludesCohortWithoutActiveSurvey() throws Exception {
        activatedSurvey.setActive(false);
        surveyRepository.save(activatedSurvey);

        asUser(studentId, "STUDENT")
                .perform(get(BASE + "/students/me/pending-surveys"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void adminCanCloseSurveyAndSubsequentCloseOrSubmitFails() throws Exception {
        UUID adminId = UUID.randomUUID();

        // 1. Admin closes the survey
        asUser(adminId, "ADMIN")
                .perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/survey/close"))
                .andExpect(status().isNoContent());

        // 2. Repeated close returns Conflict (409)
        asUser(adminId, "ADMIN")
                .perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/survey/close"))
                .andExpect(status().isConflict());

        // 3. Student attempting to get form or submit answers receives Conflict (409)
        asUser(studentId, "STUDENT")
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/survey"))
                .andExpect(status().isConflict());

        SubmitSurveyRequestDto request = new SubmitSurveyRequestDto().answers(List.of());
        asUser(studentId, "STUDENT")
                .perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/survey/responses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict());

        // 4. Closed survey is no longer returned in pending surveys
        asUser(studentId, "STUDENT")
                .perform(get(BASE + "/students/me/pending-surveys"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void studentCannotCloseSurvey() throws Exception {
        asUser(studentId, "STUDENT")
                .perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/survey/close"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCanResendSurveySummaryWhenClosed() throws Exception {
        UUID adminId = UUID.randomUUID();

        // Before closing: resend returns Bad Request (400)
        asUser(adminId, "ADMIN")
                .perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/survey/resend-summary"))
                .andExpect(status().isBadRequest());

        // Close survey
        asUser(adminId, "ADMIN")
                .perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/survey/close"))
                .andExpect(status().isNoContent());
        List<IntegrationOutboxEvent> closedEvents = surveySummaryEvents();
        assertEquals(1, closedEvents.size());

        // Resend succeeds with 204 No Content
        asUser(adminId, "ADMIN")
                .perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/survey/resend-summary"))
                .andExpect(status().isNoContent());
        List<IntegrationOutboxEvent> resentEvents = surveySummaryEvents();
        assertEquals(2, resentEvents.size());
        assertEquals(2, resentEvents.stream().map(IntegrationOutboxEvent::getEventId).distinct().count());

        // GESTOR or PROFESSOR receives 403 Forbidden
        asUser(UUID.randomUUID(), "GESTOR")
                .perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/survey/resend-summary"))
                .andExpect(status().isForbidden());
        asUser(professorId, "PROFESSOR")
                .perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/survey/resend-summary"))
                .andExpect(status().isForbidden());
    }

    private List<IntegrationOutboxEvent> surveySummaryEvents() {
        return outboxEventRepository.findAll().stream()
                .filter(event -> cohort.getId().toString().equals(event.getMessageKey()))
                .filter(event -> event.getPayload().contains("SURVEY_SUMMARY_CLOSED"))
                .toList();
    }
}
