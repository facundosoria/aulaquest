package ar.edu.utn.frc.tup.p4.controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.exceptions.CourseImportRateLimitedException;
import ar.edu.utn.frc.tup.p4.repositories.CohortImportRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.services.content.CourseContentService;
import ar.edu.utn.frc.tup.p4.services.courseimport.CourseContentImportService;
import ar.edu.utn.frc.tup.p4.services.kafka.KafkaEventPublisher;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * End-to-end course import over HTTP with the real transaction (H2).
 */
@SpringBootTest
class CourseImportApiTest {

    private static final String API = "/api/course/course-imports";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private InstitutionRepository institutions;

    @Autowired
    private CourseBaseRepository bases;

    @Autowired
    private CohortImportRepository imports;

    @Autowired
    private CourseCohortRepository cohorts;

    @Autowired
    private CourseSectionRepository sections;

    @MockitoSpyBean
    private CourseContentService contents;

    @MockitoSpyBean
    private CourseContentImportService importContents;

    @MockitoBean
    private KafkaEventPublisher eventPublisher;

    private final UUID professor = UUID.randomUUID();

    private CourseBase base;

    @BeforeEach
    void setUp() {
        Institution institution = institutions.save(new Institution("UTN " + UUID.randomUUID(), true));
        base = bases.save(TestOrganization.courseBase(institution, "Prog " + UUID.randomUUID(), null));
    }

    private String body(UUID importId, String displayName) {
        String start = LocalDate.now().plusDays(10).toString();
        String end = LocalDate.now().plusDays(90).toString();
        return "{\"import_id\":\"" + importId + "\",\"payload\":{\"format\":\"tpi.course-create/v1\","
                + "\"subject\":{\"id\":\"" + base.getId() + "\"},\"cohort\":{\"display_name\":\"" + displayName
                + "\",\"start_date\":\"" + start + "\",\"end_date\":\"" + end + "\",\"modality\":\"VIRTUAL\"},"
                + "\"units\":[{\"ref\":\"u1\",\"name\":\"Unit one\",\"sections\":[{\"ref\":\"u1s1\",\"name\":\"Basics\","
                + "\"materials\":[{\"ref\":\"m1\",\"type\":\"LINK\",\"title\":\"Guide\",\"url\":\"https://spring.io\"},"
                + "{\"ref\":\"m2\",\"type\":\"GITHUB_REPO\",\"title\":\"Repo\",\"url\":\"https://github.com/a/b\"}]}]}]}}";
    }

    private ResultActions as(UUID user, MockHttpServletRequestBuilder request) throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", user.toString())
                .header("X-User-Roles", "PROFESSOR")
                .header("X-Organization-Id", TestOrganization.ID.toString()));
    }

    @Test
    void createsReplaysAndCompletesAnImport() throws Exception {
        UUID importId = UUID.randomUUID();
        String name = "Import " + importId.toString().substring(0, 8);

        as(professor, post(API + "?dryRun=true").content(body(importId, name)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid", is(true)));
        assertThat(imports.findById(importId)).isEmpty();

        as(professor, post(API).content(body(importId, name)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.cohort_id", notNullValue()))
                .andExpect(jsonPath("$.section_ids.u1s1", notNullValue()))
                .andExpect(jsonPath("$.material_ids.m1", notNullValue()))
                .andExpect(jsonPath("$.status", is("IN_PROGRESS")));
        UUID cohortId = imports.findById(importId).orElseThrow().getCohortId();
        assertThat(sections.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId)).hasSize(2);

        as(professor, post(API).content(body(importId, name)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id", is(cohortId.toString())));
        as(professor, post(API).content(body(importId, name + " changed")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("COURSE_IMPORT_IDEMPOTENCY_CONFLICT")));

        as(UUID.randomUUID(), get(API + "/" + importId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code", is("COURSE_IMPORT_FORBIDDEN")));
        as(professor, put(API + "/" + importId + "/steps/challenge:zz").content("{\"status\":\"COMPLETED\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("COURSE_IMPORT_UNKNOWN_STEP")));
        as(professor, put(API + "/" + importId + "/steps/material:m1").content("{\"status\":\"SKIPPED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("COURSE_IMPORT_STEP_SERVER_OWNED")));
        as(professor, post(API + "/" + importId + "/complete"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("COURSE_IMPORT_STEPS_INCOMPLETE")));
        as(professor, get(API + "/" + importId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("INCOMPLETE")));
        as(professor, put(API + "/" + importId + "/steps/github:m2").content("{\"status\":\"SKIPPED\"}"))
                .andExpect(status().isOk());
        as(professor, post(API + "/" + importId + "/complete"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("COMPLETED")));
    }

    @Test
    void concurrentCreatesOfTheSameImportReplayOrConflictNeverFailWith500() throws Exception {
        UUID importId = UUID.randomUUID();
        String name = "Race " + importId.toString().substring(0, 8);
        long cohortsBefore = cohorts.count();

        List<MvcResult> same = concurrently(body(importId, name), body(importId, name));
        // One request creates the import (201); the other one finds it and replays it (200).
        assertThat(same.stream().map(result -> result.getResponse().getStatus()).sorted().toList())
                .containsExactly(200, 201);
        String cohortId = imports.findById(importId).orElseThrow().getCohortId().toString();
        assertThat(cohorts.count()).isEqualTo(cohortsBefore + 1);
        for (MvcResult result : same) {
            assertThat(result.getResponse().getContentAsString()).contains("\"cohort_id\":\"" + cohortId + "\"");
        }

        UUID otherImport = UUID.randomUUID();
        List<MvcResult> different = concurrently(body(otherImport, name + " a"), body(otherImport, name + " b"));
        List<Integer> statuses = different.stream().map(result -> result.getResponse().getStatus()).sorted().toList();
        assertThat(statuses).containsExactly(201, 409);
        MvcResult conflict = different.stream().filter(result -> result.getResponse().getStatus() == 409)
                .findFirst().orElseThrow();
        assertThat(conflict.getResponse().getContentAsString()).contains("COURSE_IMPORT_IDEMPOTENCY_CONFLICT");
        assertThat(imports.findAllByCohortIdOrderByCreatedAtAsc(
                imports.findById(otherImport).orElseThrow().getCohortId())).hasSize(1);
    }

    /** Sends the bodies as POST creates at the same moment, each on its own thread and transaction. */
    private List<MvcResult> concurrently(String... bodies) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(bodies.length);
        try {
            List<Future<MvcResult>> calls = new ArrayList<>();
            for (String body : bodies) {
                calls.add(pool.submit(() -> {
                    go.await(10, TimeUnit.SECONDS);
                    return as(professor, post(API).content(body)).andReturn();
                }));
            }
            go.countDown();
            List<MvcResult> results = new ArrayList<>();
            for (Future<MvcResult> call : calls) {
                results.add(call.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void completeNeedsOnlyTheStepsTheFrontReportsAndListsByCohort() throws Exception {
        UUID importId = UUID.randomUUID();
        as(professor, post(API).content(body(importId, "Steps " + importId.toString().substring(0, 8))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.steps[?(@.step_key == 'material:m1')].status", contains("COMPLETED")));
        UUID cohortId = imports.findById(importId).orElseThrow().getCohortId();

        as(professor, get(API + "?cohortId=" + cohortId + "&status=IN_PROGRESS,INCOMPLETE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", is(1)))
                .andExpect(jsonPath("$[0].import_id", is(importId.toString())))
                .andExpect(jsonPath("$[0].steps", notNullValue()));
        as(UUID.randomUUID(), get(API + "?cohortId=" + cohortId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", is(0)));
        as(professor, get(API + "?cohortId=" + UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", is(0)));

        // Practical ids are strings and Theory item ids numbers: resource_id is text.
        as(professor, put(API + "/" + importId + "/steps/github:m2")
                .content("{\"status\":\"COMPLETED\",\"resource_id\":\"12345\"}"))
                .andExpect(status().isOk());
        as(professor, post(API + "/" + importId + "/complete"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("COMPLETED")))
                .andExpect(jsonPath("$.steps[?(@.step_key == 'github:m2')].resource_id", contains("12345")));
        as(professor, get(API + "?cohortId=" + cohortId + "&status=IN_PROGRESS"))
                .andExpect(jsonPath("$.length()", is(0)));
    }

    @Test
    void aFailureRollsBackTheWholeImport() throws Exception {
        UUID importId = UUID.randomUUID();
        long before = cohorts.count();
        doThrow(new IllegalStateException("boom")).when(contents).create(any(), any());

        as(professor, post(API).content(body(importId, "Rollback " + importId.toString().substring(0, 8))))
                .andExpect(status().is5xxServerError());

        assertThat(imports.findById(importId)).isEmpty();
        assertThat(cohorts.count()).isEqualTo(before);
    }

    @Test
    void invalidDocumentsAnswerAStructuredCode() throws Exception {
        UUID importId = UUID.randomUUID();
        as(professor, post(API).content(body(importId, "X").replace("\"title\":\"Repo\"",
                "\"title\":\"Repo\",\"repository_token\":\"ghp\"")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("COURSE_IMPORT_FORBIDDEN_FIELD")))
                .andExpect(jsonPath("$.params.path", is("payload.units[0].sections[0].materials[1].repository_token")));
        as(professor, post(API).content(body(importId, "X").replace("\"name\":\"Unit one\"",
                "\"name\":\" \"")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("COURSE_IMPORT_REQUIRED")))
                .andExpect(jsonPath("$.params.path", is("units[0].name")));
    }

    @Test
    void aRepeatedDryRunParameterIsRefusedAndNothingIsCreated() throws Exception {
        UUID importId = UUID.randomUUID();
        String name = "Import " + importId.toString().substring(0, 8);
        long cohortsBefore = cohorts.count();

        as(professor, post(API + "?dryRun=false&dryRun=true").content(body(importId, name)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("COURSE_IMPORT_INVALID")))
                .andExpect(jsonPath("$.params.path", is("dryRun")));
        assertThat(imports.findById(importId)).isEmpty();
        assertThat(cohorts.count()).isEqualTo(cohortsBefore);

        as(professor, post(API + "?dryRun=true").content(body(importId, name)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid", is(true)));
        assertThat(imports.findById(importId)).isEmpty();
    }

    @Test
    void aDryRunReportsACohortNameThatAlreadyExists() throws Exception {
        UUID importId = UUID.randomUUID();
        String name = "Taken " + importId.toString().substring(0, 8);
        as(professor, post(API).content(body(importId, name)))
                .andExpect(status().isCreated());

        as(professor, post(API + "?dryRun=true").content(body(UUID.randomUUID(), name)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid", is(false)))
                .andExpect(jsonPath("$.violations[0].code", is("COURSE_IMPORT_NAME_TAKEN")))
                .andExpect(jsonPath("$.violations[0].path", is("cohort.display_name")));
    }

    @Test
    void githubRateLimitReachesTheClientWithRetryAfter() throws Exception {
        UUID cohort = UUID.randomUUID();
        doThrow(new CourseImportRateLimitedException(42, "limited", null))
                .when(importContents).create(any(), any(), any(), any());

        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(post("/api/course/course-cohorts/" + cohort + "/contents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", professor.toString())
                        .header("X-User-Roles", "PROFESSOR")
                        .header("X-Course-Import-Id", UUID.randomUUID().toString())
                        .header("X-Course-Import-Material-Ref", "m2")
                        .content("{\"type\":\"GITHUB_REPO\",\"title\":\"Repo\",\"external_url\":\"https://github.com/a/b\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "42"))
                .andExpect(jsonPath("$.code", is("COURSE_IMPORT_GITHUB_RATE_LIMITED")))
                .andExpect(jsonPath("$.params.retry_after_seconds", is(42)));
    }
}
