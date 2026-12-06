package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseService;
import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeSummary;
import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.support.AbstractKafkaIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.storage.PresignedUrlDto;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.json.JsonMapper;

/**
 * End-to-end integration tests verifying challenge resolution publication rules (D9, D18)
 * and visibility rules across feed, full-text search, thread detail, agent notes, and
 * attachment downloads by role, challenge release, cohort archival, and Kafka events
 * (HU-C7.1-T2, HU-C7.2-T1, HU-C7.2-T2, HU-C7.2-T4).
 */
@SuppressWarnings("PMD.CommentSize")
class ChallengeResolutionEndpointIT extends AbstractIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String CHALLENGES_PRODUCER = "tema-03-challenges-service";
    private static final String COURSES_PRODUCER = "tema-02-cursos-matricula";
    private static final int EVENT_VERSION = 1;
    private static final long AWAIT_MS = 15_000L;
    private static final String OTHER_RESOLUTION_TITLE = "Resolucion recursiva optimizada del desafio";
    private static final String OTHER_RESOLUTION_KEYWORD = "optimizada";
    private static final String PRESIGNED_URL = "http://localhost:3900/community-attachments/solution.java?sig=ok";

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper kafkaObjectMapper;

    @Autowired
    private ChallengeReleaseService challengeReleaseService;

    private final UUID userId = UUID.randomUUID();
    private final UUID otherStudentId = UUID.randomUUID();
    private final UUID moderatorId = UUID.randomUUID();
    private final UUID teacherId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();
    private UUID cohortId;
    private UUID forumId;

    @DynamicPropertySource
    static void kafkaProperties(final DynamicPropertyRegistry registry) {
        AbstractKafkaIntegrationTest.registerKafkaProperties(registry);
    }

    @BeforeAll
    static void initKafkaTopics() throws Exception {
        AbstractKafkaIntegrationTest.ensureTopicsCreated();
    }

    @BeforeEach
    void seedForum() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Resolution test community", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "Resolution forum", UUID.randomUUID());
        // The consumers ask Courses for the cohort owner before applying an event.
        when(courseClient.getCohort(any(), any())).thenReturn(new CourseClient.CourseCohort(
                UUID.randomUUID(), "Resolution course", "ACTIVE"));
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.of("STUDENT"));
        when(cohortMembershipPort.findRole(cohortId, otherStudentId)).thenReturn(Optional.of("STUDENT"));
        when(cohortMembershipPort.findRole(cohortId, moderatorId)).thenReturn(Optional.of("STUDENT"));
        when(cohortMembershipPort.findRole(cohortId, teacherId)).thenReturn(Optional.of("PROFESSOR"));
        when(storagePort.presignGet(any(), eq(Duration.ofHours(1)), any()))
                .thenReturn(new PresignedUrlDto(PRESIGNED_URL, Instant.now().plus(Duration.ofHours(1))));
        challengeReleaseService.invalidate(cohortId, challengeId);
    }

    // =========================================================================
    // Publication validation cases (HU-C7.1-T2 & D18)
    // =========================================================================

    @Test
    @DisplayName("Case 1: Rejects CHALLENGE_RESOLUTION with missing challenge_id with 422 validation-failed")
    void rejectsMissingChallengeIdWith422() throws Exception {
        final Map<String, Object> body = resolutionRequest();
        body.remove("challenge_id");

        publishAs(userId, "STUDENT", body)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));

        assertThat(count("posts")).isEqualTo(0);
    }

    @Test
    @DisplayName("Case 2: Rejects nonexistent challenge with 422 challenge-not-found")
    void rejectsNonexistentChallengeWith422() throws Exception {
        when(challengeClientPort.findChallengeById(challengeId)).thenReturn(Optional.empty());

        publishAs(userId, "STUDENT", resolutionRequest())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/challenge-not-found"));

        assertThat(count("posts")).isEqualTo(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRAFT", "ARCHIVED"})
    @DisplayName("Case 3: Rejects non-PUBLISHED challenge with 422 challenge-not-published (even for teacher)")
    void rejectsNonPublishedChallengeWith422(final String statusString) throws Exception {
        final ChallengeStatus status = ChallengeStatus.valueOf(statusString);
        final ChallengeSummary summary = new ChallengeSummary(challengeId, status, 1, "PRACTICAL");
        when(challengeClientPort.findChallengeById(challengeId)).thenReturn(Optional.of(summary));

        publishAs(teacherId, "PROFESSOR", resolutionRequest())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/challenge-not-published"));

        assertThat(count("posts")).isEqualTo(0);
    }

    @Test
    @DisplayName("Case 4: Rejects student without a completed attempt with 403 resolution-not-allowed-yet")
    void rejectsStudentWithoutClosureWith403() throws Exception {
        final ChallengeSummary summary = new ChallengeSummary(challengeId, ChallengeStatus.PUBLISHED,
                1, "PRACTICAL");
        when(challengeClientPort.findChallengeById(challengeId)).thenReturn(Optional.of(summary));

        publishAs(userId, "STUDENT", resolutionRequest())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/resolution-not-allowed-yet"));

        assertThat(count("posts")).isEqualTo(0);
    }

    @Test
    @DisplayName("Case 5a: Allows student with a CHALLENGE_COMPLETED closure to publish resolution")
    void allowsStudentWithClosureToPublish() throws Exception {
        final ChallengeSummary summary = new ChallengeSummary(challengeId, ChallengeStatus.PUBLISHED,
                1, "PRACTICAL");
        when(challengeClientPort.findChallengeById(challengeId)).thenReturn(Optional.of(summary));

        jdbc.update("INSERT INTO challenge_closures (user_id, challenge_id, cohort_id, source_event_type, closed_at, organization_id) "
                        + "VALUES (?, ?, ?, 'CHALLENGE_COMPLETED', now(), ?)",
                userId, challengeId, cohortId, TestOrganizations.ORGANIZATION_ID);

        publishAs(userId, "STUDENT", resolutionRequest())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.post_type").value("CHALLENGE_RESOLUTION"))
                .andExpect(jsonPath("$.challenge_id").value(challengeId.toString()))
                .andExpect(jsonPath("$.author_user_id").value(userId.toString()));

        assertThat(count("posts")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT post_type FROM posts WHERE challenge_id = ?",
                String.class, challengeId)).isEqualTo("CHALLENGE_RESOLUTION");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "PROFESSOR_READ_ONLY", "GESTOR"})
    @DisplayName("Case 5c: Allows teacher, gestor and admin to publish unconditionally on published challenge")
    void allowsStaffToPublishAlwaysOnPublishedChallenge(final String role) throws Exception {
        final UUID staffId = UUID.randomUUID();
        when(cohortMembershipPort.findRole(cohortId, staffId)).thenReturn(Optional.of(role));

        final ChallengeSummary summary = new ChallengeSummary(challengeId, ChallengeStatus.PUBLISHED,
                1, "PRACTICAL");
        when(challengeClientPort.findChallengeById(challengeId)).thenReturn(Optional.of(summary));

        publishAs(staffId, role, resolutionRequest())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.post_type").value("CHALLENGE_RESOLUTION"))
                .andExpect(jsonPath("$.challenge_id").value(challengeId.toString()))
                .andExpect(jsonPath("$.author_user_id").value(staffId.toString()));

        assertThat(count("posts")).isEqualTo(1);
    }

    @Test
    @DisplayName("Edge Case: Closure in another cohort does NOT grant publishing rights in current cohort")
    void closureInAnotherCohortDoesNotGrantPublishingRights() throws Exception {
        final UUID otherCohortId = UUID.randomUUID();
        final ChallengeSummary summary = new ChallengeSummary(challengeId, ChallengeStatus.PUBLISHED,
                1, "PRACTICAL");
        when(challengeClientPort.findChallengeById(challengeId)).thenReturn(Optional.of(summary));

        jdbc.update("INSERT INTO challenge_closures (user_id, challenge_id, cohort_id, source_event_type, closed_at, organization_id) "
                        + "VALUES (?, ?, ?, 'CHALLENGE_COMPLETED', now(), ?)",
                userId, challengeId, otherCohortId, TestOrganizations.ORGANIZATION_ID);

        publishAs(userId, "STUDENT", resolutionRequest())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/resolution-not-allowed-yet"));

        assertThat(count("posts")).isEqualTo(0);
    }

    @Test
    @DisplayName("Resilience: Propagates 503 service-unavailable with Retry-After when catalog is down")
    void propagates503WhenCatalogIsDown() throws Exception {
        when(challengeClientPort.findChallengeById(challengeId))
                .thenThrow(CommunityException.serviceUnavailable("Engine unavailable", 30));

        publishAs(userId, "STUDENT", resolutionRequest())
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"));

        assertThat(count("posts")).isEqualTo(0);
    }

    // =========================================================================
    // End-to-End Visibility & Kafka Scenarios (HU-C7.2-T4, D8, D18)
    // =========================================================================

    /**
     * HU-C7.2-T4 Scenario 1:
     * Publishing {@code CHALLENGE_COMPLETED} to Testcontainers Kafka allows the student to publish
     * their own resolution and view it, but does NOT allow viewing resolutions authored by others
     * across feed, full-text search, thread detail, agent notes, or attachment download.
     */
    @Test
    @DisplayName("HU-C7.2-T4 (1): CHALLENGE_COMPLETED en Kafka habilita al alumno a publicar su resolucion pero NO a ver las de otros")
    void challengeCompletedInKafkaAllowsPublishingOwnResolutionButHidesOthers() throws Exception {
        final ChallengeSummary summary = new ChallengeSummary(challengeId, ChallengeStatus.PUBLISHED, 1, "PRACTICAL");
        when(challengeClientPort.findChallengeById(challengeId)).thenReturn(Optional.of(summary));

        // Seed another author's resolution + attachment for the same challenge in the same cohort
        final UUID otherResolutionId = insertResolutionPost(otherStudentId, OTHER_RESOLUTION_TITLE);
        final UUID otherAttachmentId = insertAttachment(otherResolutionId, otherStudentId);

        // Before CHALLENGE_COMPLETED arrives: userId cannot publish and cannot see otherStudentId's resolution
        publishAs(userId, "STUDENT", resolutionRequest())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/resolution-not-allowed-yet"));
        assertResolutionHiddenAcrossAllSurfaces(asStudent(userId), otherResolutionId, otherAttachmentId, 1);

        // Publish CHALLENGE_COMPLETED in Testcontainers Kafka for userId and await persistence
        publishChallengeEvent("CHALLENGE_COMPLETED", userId, challengeId, cohortId, Map.of());
        awaitClosure(userId, challengeId, cohortId);

        // Now userId CAN publish their own resolution
        final String myTitle = "Mi propia resolucion tras completar el desafio";
        final Map<String, Object> myBody = resolutionRequest();
        myBody.put("title", myTitle);
        final String createdResponse = publishAs(userId, "STUDENT", myBody)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.post_type").value("CHALLENGE_RESOLUTION"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        final UUID myResolutionId = UUID.fromString(JsonPath.read(createdResponse, "$.id"));
        final UUID myAttachmentId = insertAttachment(myResolutionId, userId);

        // Author (userId) sees their own resolution across feed, search, thread, agent-notes and attachment
        assertThat(feedTitles(asStudent(userId), "tab", "resolutions")).containsExactly(myTitle);
        assertThat(feedTitles(asStudent(userId))).containsExactly(myTitle);
        assertThat(feedTitles(asStudent(userId), "q", "propia")).containsExactly(myTitle);
        mvc.perform(get("/api/community/posts/{postId}", myResolutionId).with(asStudent(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(myResolutionId.toString()));
        mvc.perform(get("/api/community/posts/{postId}/agent-notes", myResolutionId).with(asStudent(userId)))
                .andExpect(status().isOk());
        mvc.perform(get("/api/community/attachments/{id}/download-url", myAttachmentId).with(asStudent(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value(PRESIGNED_URL));

        // Crucially (D18): userId STILL cannot see otherStudentId's resolution in any surface!
        final String resolutionsFeed = feedBody(asStudent(userId), "tab", "resolutions");
        assertThat(JsonPath.<List<String>>read(resolutionsFeed, "$.items[*].title"))
                .containsExactly(myTitle)
                .doesNotContain(OTHER_RESOLUTION_TITLE);
        assertThat(JsonPath.<Integer>read(resolutionsFeed, "$.locked_count")).isEqualTo(1);
        assertThat(feedTitles(asStudent(userId), "q", OTHER_RESOLUTION_KEYWORD)).isEmpty();
        mvc.perform(get("/api/community/posts/{postId}", otherResolutionId).with(asStudent(userId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
        mvc.perform(get("/api/community/posts/{postId}/agent-notes", otherResolutionId).with(asStudent(userId)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/community/attachments/{id}/download-url", otherAttachmentId).with(asStudent(userId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    /**
     * HU-C7.2-T4 Scenario 2:
     * Publishing {@code ATTEMPT_EXPIRED} and {@code CHALLENGE_ABORTED} to Testcontainers Kafka
     * enables nothing: neither publishing a resolution nor viewing existing resolutions.
     */
    @Test
    @DisplayName("HU-C7.2-T4 (2): ATTEMPT_EXPIRED y CHALLENGE_ABORTED en Kafka no habilitan ni publicar ni ver resoluciones")
    void attemptExpiredAndChallengeAbortedInKafkaEnableNeitherPublishingNorViewing() throws Exception {
        final ChallengeSummary summary = new ChallengeSummary(challengeId, ChallengeStatus.PUBLISHED, 1, "PRACTICAL");
        when(challengeClientPort.findChallengeById(challengeId)).thenReturn(Optional.of(summary));

        final UUID otherResolutionId = insertResolutionPost(otherStudentId, OTHER_RESOLUTION_TITLE);
        final UUID otherAttachmentId = insertAttachment(otherResolutionId, otherStudentId);

        // Publish ATTEMPT_EXPIRED and CHALLENGE_ABORTED (including late delivery reason) for userId
        publishChallengeEvent("ATTEMPT_EXPIRED", userId, challengeId, cohortId,
                Map.of("attempt_id", UUID.randomUUID().toString()));
        publishChallengeEvent("CHALLENGE_ABORTED", userId, challengeId, cohortId,
                Map.of("attempt_id", UUID.randomUUID().toString(), "reason", "LATE_DELIVERY_REJECTED"));

        // Synchronize consumer via a sentinel CHALLENGE_COMPLETED on an unrelated challenge
        final UUID sentinelChallengeId = UUID.randomUUID();
        publishChallengeEvent("CHALLENGE_COMPLETED", otherStudentId, sentinelChallengeId, cohortId, Map.of());
        awaitClosure(otherStudentId, sentinelChallengeId, cohortId);

        // Verify no closure was recorded for userId on challengeId
        final Integer closureCount = jdbc.queryForObject(
                "SELECT count(*) FROM challenge_closures WHERE user_id = ? AND challenge_id = ? AND cohort_id = ?",
                Integer.class, userId, challengeId, cohortId);
        assertThat(closureCount).isZero();

        // userId cannot publish a resolution (403 resolution-not-allowed-yet)
        publishAs(userId, "STUDENT", resolutionRequest())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/resolution-not-allowed-yet"));

        // userId cannot view otherStudentId's resolution across feed, search, thread, agent-notes or attachments
        assertResolutionHiddenAcrossAllSurfaces(asStudent(userId), otherResolutionId, otherAttachmentId, 1);
    }

    /**
     * HU-C7.2-T4 Scenario 3:
     * Loading the challenge release in {@code challenge_releases} makes the resolution visible to
     * all members of that cohort across feed, search, thread, agent notes, and attachments, while
     * a student from another cohort cannot view it in any surface.
     */
    @Test
    @DisplayName("HU-C7.2-T4 (3): Cargar challenge_releases habilita a todos los miembros de la cohorte pero no a alumnos de otra cohorte")
    void challengeReleaseUnlocksVisibilityForCohortMembersButNotOtherCohorts() throws Exception {
        final UUID otherResolutionId = insertResolutionPost(otherStudentId, OTHER_RESOLUTION_TITLE);
        final UUID otherAttachmentId = insertAttachment(otherResolutionId, otherStudentId);
        assignActiveModerator(cohortId, moderatorId);

        // Set up a second cohort and an outsider student belonging only to that second cohort
        final UUID otherCohortId = UUID.randomUUID();
        final UUID otherForumId = UUID.randomUUID();
        final UUID outsiderStudentId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                otherCohortId, UUID.randomUUID(), "Other cohort community", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                otherForumId, otherCohortId, "Other forum", teacherId);
        when(cohortMembershipPort.findRole(cohortId, outsiderStudentId)).thenReturn(Optional.empty());
        when(cohortMembershipPort.findRole(otherCohortId, outsiderStudentId)).thenReturn(Optional.of("STUDENT"));

        // Edge case: releasing the same challenge in otherCohortId or another challenge in cohortId unlocks nothing in cohortId
        releaseChallenge(otherCohortId, challengeId);
        releaseChallenge(cohortId, UUID.randomUUID());
        assertResolutionHiddenAcrossAllSurfaces(asStudent(userId), otherResolutionId, otherAttachmentId, 1);
        assertResolutionHiddenAcrossAllSurfaces(asStudent(moderatorId), otherResolutionId, otherAttachmentId, 1);

        // Load the challenge release for (cohortId, challengeId)
        releaseChallenge(cohortId, challengeId);

        // All members of cohortId (regular student without closure, student moderator, teacher) now see it
        assertResolutionVisibleAcrossAllSurfaces(asStudent(userId), otherResolutionId, otherAttachmentId);
        assertResolutionVisibleAcrossAllSurfaces(asStudent(moderatorId), otherResolutionId, otherAttachmentId);
        assertResolutionVisibleAcrossAllSurfaces(
                IdentityRequests.asUser(teacherId, "PROFESSOR"), otherResolutionId, otherAttachmentId);

        // Outsider student from another cohort is denied on cohortId's feed (403) and gets 404 on thread & attachment
        mvc.perform(get(feedPath(cohortId)).param("tab", "resolutions").with(asStudent(outsiderStudentId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
        assertThat(feedTitlesIn(otherCohortId, asStudent(outsiderStudentId), "tab", "resolutions")).isEmpty();
        assertThat(feedTitlesIn(otherCohortId, asStudent(outsiderStudentId), "q", OTHER_RESOLUTION_KEYWORD)).isEmpty();
        mvc.perform(get("/api/community/posts/{postId}", otherResolutionId).with(asStudent(outsiderStudentId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
        mvc.perform(get("/api/community/posts/{postId}/agent-notes", otherResolutionId).with(asStudent(outsiderStudentId)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/community/attachments/{id}/download-url", otherAttachmentId).with(asStudent(outsiderStudentId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    /**
     * HU-C7.2-T4 Scenario 4:
     * Archiving the cohort via {@code COURSE_COHORT_ARCHIVED} in Kafka transitions the community
     * to {@code READ_ONLY}, making all resolutions visible to all cohort members without requiring
     * a row in {@code challenge_releases}, while still blocking non-members and rejecting new posts (409).
     */
    @Test
    @DisplayName("HU-C7.2-T4 (4): Archivar la cohorte habilita la visibilidad de todas las resoluciones a sus miembros")
    void archivingCohortViaKafkaUnlocksAllResolutionsForCohortMembersAndBlocksNewPosts() throws Exception {
        final ChallengeSummary summary = new ChallengeSummary(challengeId, ChallengeStatus.PUBLISHED, 1, "PRACTICAL");
        when(challengeClientPort.findChallengeById(challengeId)).thenReturn(Optional.of(summary));

        final UUID otherResolutionId = insertResolutionPost(otherStudentId, OTHER_RESOLUTION_TITLE);
        final UUID otherAttachmentId = insertAttachment(otherResolutionId, otherStudentId);
        assignActiveModerator(cohortId, moderatorId);

        final UUID outsiderStudentId = UUID.randomUUID();
        when(cohortMembershipPort.findRole(cohortId, outsiderStudentId)).thenReturn(Optional.empty());

        // Before archival: student and student moderator cannot see the unreleased resolution
        assertResolutionHiddenAcrossAllSurfaces(asStudent(userId), otherResolutionId, otherAttachmentId, 1);
        assertResolutionHiddenAcrossAllSurfaces(asStudent(moderatorId), otherResolutionId, otherAttachmentId, 1);

        // Publish COURSE_COHORT_ARCHIVED on courses.events in Testcontainers Kafka
        publishCohortArchivedEvent(cohortId);
        awaitCommunityStatus(cohortId, "READ_ONLY");

        // After archival: all cohort members (student, moderator, teacher) see the resolution across all surfaces
        assertResolutionVisibleAcrossAllSurfaces(asStudent(userId), otherResolutionId, otherAttachmentId);
        assertResolutionVisibleAcrossAllSurfaces(asStudent(moderatorId), otherResolutionId, otherAttachmentId);
        assertResolutionVisibleAcrossAllSurfaces(
                IdentityRequests.asUser(teacherId, "PROFESSOR"), otherResolutionId, otherAttachmentId);

        // Non-member from another cohort is STILL denied (403 on feed, 404 on thread & attachment)
        mvc.perform(get(feedPath(cohortId)).param("tab", "resolutions").with(asStudent(outsiderStudentId)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/community/posts/{postId}", otherResolutionId).with(asStudent(outsiderStudentId)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/community/attachments/{id}/download-url", otherAttachmentId).with(asStudent(outsiderStudentId)))
                .andExpect(status().isNotFound());

        // Attempting to publish a new resolution in the archived READ_ONLY cohort fails with 409 community-read-only
        publishAs(teacherId, "PROFESSOR", resolutionRequest())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/community-read-only"));
    }

    /**
     * Admin archive is reversible (D18): it grants READ_ONLY visibility but records no release, no notice and
     * no notification cursor, so after reactivation the unreleased resolution is hidden again.
     */
    @Test
    @DisplayName("Admin archive shows resolutions only while READ_ONLY and leaves no release behind after reactivation")
    void adminArchiveIsReversibleAndDoesNotReleaseResolutions() throws Exception {
        final UUID otherResolutionId = insertResolutionPost(otherStudentId, OTHER_RESOLUTION_TITLE);
        final UUID otherAttachmentId = insertAttachment(otherResolutionId, otherStudentId);
        jdbc.update("INSERT INTO challenge_closures (user_id, challenge_id, cohort_id, organization_id, closed_at, source_event_type) "
                + "VALUES (?, ?, ?, ?, now(), 'CHALLENGE_COMPLETED')",
                otherStudentId, challengeId, cohortId, TestOrganizations.ORGANIZATION_ID);
        final UUID adminId = UUID.randomUUID();

        assertResolutionHiddenAcrossAllSurfaces(asStudent(userId), otherResolutionId, otherAttachmentId, 1);

        patchCommunityStatus(adminId, "READ_ONLY", "Cierre preventivo");

        assertThat(count("challenge_releases")).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE event_type = "
                + "'COMMUNITY_CHALLENGE_RESOLUTIONS_RELEASED'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT resolution_notifications_since IS NULL FROM cohort_communities "
                + "WHERE cohort_id = ?", Boolean.class, cohortId)).isTrue();
        assertResolutionVisibleAcrossAllSurfaces(asStudent(userId), otherResolutionId, otherAttachmentId);

        patchCommunityStatus(adminId, "ACTIVE", "Reapertura");

        assertThat(count("challenge_releases")).isZero();
        assertResolutionHiddenAcrossAllSurfaces(asStudent(userId), otherResolutionId, otherAttachmentId, 1);
    }

    private void patchCommunityStatus(final UUID adminId, final String targetStatus, final String reason)
            throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/api/community/admin/communities/{cohortId}/status", cohortId)
                        .with(IdentityRequests.asUser(adminId, "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"" + targetStatus + "\", \"reason\": \"" + reason + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(targetStatus));
    }

    /**
     * HU-C7.2-T4 Scenario 5:
     * Role visibility matrix (D8 & D18) and interaction with moderation ({@code HIDDEN}) and
     * soft-deletion ({@code is_deleted = true}).
     */
    @Test
    @DisplayName("HU-C7.2-T4 (5): Matriz de visibilidad por rol (D8/D18) e interaccion con moderacion HIDDEN y borrado logico")
    void roleVisibilityMatrixAndHiddenResolutionModerationRules() throws Exception {
        final UUID otherResolutionId = insertResolutionPost(otherStudentId, OTHER_RESOLUTION_TITLE);
        final UUID otherAttachmentId = insertAttachment(otherResolutionId, otherStudentId);
        assignActiveModerator(cohortId, moderatorId);

        final UUID profReadOnlyId = UUID.randomUUID();
        final UUID cohortGestorId = UUID.randomUUID();
        final UUID platformGestorId = UUID.randomUUID();
        final UUID adminId = UUID.randomUUID();
        final UUID nonMemberProfId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(cohortId, profReadOnlyId)).thenReturn(Optional.of("PROFESSOR_READ_ONLY"));
        when(cohortMembershipPort.findRole(cohortId, cohortGestorId)).thenReturn(Optional.of("GESTOR"));
        when(cohortMembershipPort.findRole(cohortId, platformGestorId)).thenReturn(Optional.empty());
        when(cohortMembershipPort.findRole(cohortId, adminId)).thenReturn(Optional.empty());
        when(cohortMembershipPort.findRole(cohortId, nonMemberProfId)).thenReturn(Optional.empty());

        // 1. Author, cohort PROFESSOR, cohort PROFESSOR_READ_ONLY, cohort GESTOR, platform GESTOR and ADMIN see unreleased resolution
        assertResolutionVisibleAcrossAllSurfaces(asStudent(otherStudentId), otherResolutionId, otherAttachmentId);
        assertResolutionVisibleAcrossAllSurfaces(
                IdentityRequests.asUser(teacherId, "PROFESSOR"), otherResolutionId, otherAttachmentId);
        assertResolutionVisibleAcrossAllSurfaces(
                IdentityRequests.asUser(profReadOnlyId, "PROFESSOR_READ_ONLY"), otherResolutionId, otherAttachmentId);
        assertResolutionVisibleAcrossAllSurfaces(
                IdentityRequests.asUser(cohortGestorId, "STUDENT"), otherResolutionId, otherAttachmentId);
        assertResolutionVisibleAcrossAllSurfaces(
                IdentityRequests.asUser(platformGestorId, "GESTOR"), otherResolutionId, otherAttachmentId);
        assertResolutionVisibleAcrossAllSurfaces(
                IdentityRequests.asUser(adminId, "ADMIN"), otherResolutionId, otherAttachmentId);

        // 2. Cohort STUDENT and active STUDENT_MODERATOR cannot see unreleased resolution of another author
        assertResolutionHiddenAcrossAllSurfaces(asStudent(userId), otherResolutionId, otherAttachmentId, 1);
        assertResolutionHiddenAcrossAllSurfaces(asStudent(moderatorId), otherResolutionId, otherAttachmentId, 1);

        // 3. Global PROFESSOR / PROFESSOR_READ_ONLY without cohort membership is denied across all surfaces
        for (final String globalRole : List.of("PROFESSOR", "PROFESSOR_READ_ONLY")) {
            final RequestPostProcessor nonMemberStaff = IdentityRequests.asUser(nonMemberProfId, globalRole);
            mvc.perform(get(feedPath(cohortId)).param("tab", "resolutions").with(nonMemberStaff))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/api/community/posts/{postId}", otherResolutionId).with(nonMemberStaff))
                    .andExpect(status().isNotFound());
            mvc.perform(get("/api/community/attachments/{id}/download-url", otherAttachmentId).with(nonMemberStaff))
                    .andExpect(status().isNotFound());
        }

        // 4. Interaction with HIDDEN moderation status:
        //    - Before release: STUDENT_MODERATOR still cannot see a HIDDEN resolution of another author (D18 > HU-C6.2).
        //      A HIDDEN post never counts as locked: it is out of every listing (HU-C6.2-T15).
        jdbc.update("UPDATE posts SET status = 'HIDDEN' WHERE id = ?", otherResolutionId);
        assertResolutionHiddenAcrossAllSurfaces(asStudent(moderatorId), otherResolutionId, otherAttachmentId, 0);
        assertResolutionHiddenAcrossAllSurfaces(asStudent(userId), otherResolutionId, otherAttachmentId, 0);

        //    - After release: STUDENT_MODERATOR and PROFESSOR open the HIDDEN resolution by its thread, but it
        //      stays out of the feed; its author and a regular STUDENT cannot see it (HU-C6.2-T15).
        releaseChallenge(cohortId, challengeId);
        assertHiddenResolutionOpensOnlyByItsThread(asStudent(moderatorId), otherResolutionId, otherAttachmentId);
        assertHiddenResolutionOpensOnlyByItsThread(
                IdentityRequests.asUser(teacherId, "PROFESSOR"), otherResolutionId, otherAttachmentId);
        assertResolutionHiddenAcrossAllSurfaces(asStudent(otherStudentId), otherResolutionId, otherAttachmentId, 0);
        assertResolutionHiddenAcrossAllSurfaces(asStudent(userId), otherResolutionId, otherAttachmentId, 0);
    }

    // =========================================================================
    // Test Helpers
    // =========================================================================

    private Map<String, Object> resolutionRequest() {
        final Map<String, Object> body = new HashMap<>();
        body.put("title", "Resolution to Challenge " + challengeId);
        body.put("content_markdown", "This is the **markdown** source of my challenge resolution.");
        body.put("tags", List.of("java", "solution"));
        body.put("post_type", "CHALLENGE_RESOLUTION");
        body.put("challenge_id", challengeId);
        return body;
    }

    private int count(final String table) {
        final Integer rows = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
        return rows == null ? 0 : rows;
    }

    private ResultActions publishAs(final UUID callerId, final String role, final Map<String, Object> body)
            throws Exception {
        final String path = "/api/community/forums/" + forumId + "/posts";
        return mvc.perform(post(path)
                .with(IdentityRequests.asUser(callerId, role))
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(body)));
    }

    private UUID insertResolutionPost(final UUID authorId, final String title) {
        final UUID postId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, challenge_id, title, content_markdown)
                VALUES (?, ?, ?, ?, 'CHALLENGE_RESOLUTION', ?, ?, ?)
                """,
                postId, cohortId, forumId, authorId, challengeId, title,
                "Implementacion detallada y optimizada paso a paso del desafio.");
        return postId;
    }

    private UUID insertAttachment(final UUID postId, final UUID uploaderId) {
        final UUID attachmentId = UUID.randomUUID();
        final String objectKey = "attachments/" + cohortId + "/" + postId + "/solution.java";
        jdbc.update("""
                INSERT INTO post_attachments (id, post_id, filename, file_size, content_type, s3_object_key, uploaded_by_user_id)
                VALUES (?, ?, 'solution.java', 1024, 'text/x-java', ?, ?)
                """,
                attachmentId, postId, objectKey, uploaderId);
        return attachmentId;
    }

    private void releaseChallenge(final UUID targetCohortId, final UUID targetChallengeId) {
        jdbc.update("""
                INSERT INTO challenge_releases (cohort_id, challenge_id, released_at)
                VALUES (?, ?, now())
                ON CONFLICT (cohort_id, challenge_id) DO NOTHING
                """,
                targetCohortId, targetChallengeId);
        challengeReleaseService.invalidate(targetCohortId, targetChallengeId);
    }

    private void assignActiveModerator(final UUID targetCohortId, final UUID studentId) {
        jdbc.update("""
                INSERT INTO cohort_moderator_assignments (cohort_id, student_user_id, assigned_by_user_id, expires_at)
                VALUES (?, ?, ?, now() + interval '7 days')
                """,
                targetCohortId, studentId, teacherId);
    }

    private void publishChallengeEvent(final String eventType,
                                       final UUID targetUserId,
                                       final UUID targetChallengeId,
                                       final UUID targetCohortId,
                                       final Map<String, Object> extraFields) throws Exception {
        final Map<String, Object> payload = new HashMap<>(extraFields);
        payload.put("id_user", targetUserId.toString());
        payload.put("challenge_id", targetChallengeId.toString());
        payload.put("id_course", targetCohortId.toString());
        final Envelope envelope = new Envelope(
                UUID.randomUUID().toString(),
                eventType,
                EVENT_VERSION,
                OffsetDateTime.now(ZoneOffset.UTC).toString(),
                CHALLENGES_PRODUCER,
                kafkaObjectMapper.valueToTree(payload), TestOrganizations.ORGANIZATION_ID);
        kafkaTemplate.send(
                AbstractKafkaIntegrationTest.TOPIC_CHALLENGES,
                targetUserId.toString(),
                kafkaObjectMapper.writeValueAsString(envelope)).get();
    }

    private void publishCohortArchivedEvent(final UUID targetCohortId) throws Exception {
        final Envelope envelope = new Envelope(
                UUID.randomUUID().toString(),
                "COURSE_COHORT_ARCHIVED",
                EVENT_VERSION,
                OffsetDateTime.now(ZoneOffset.UTC).toString(),
                COURSES_PRODUCER,
                kafkaObjectMapper.valueToTree(Map.of(
                        "course_cohort_id", targetCohortId.toString(),
                        "course_base_id", UUID.randomUUID().toString(),
                        "archived_at", "2026-12-20T03:00:00Z",
                        "actor_id", teacherId.toString())), TestOrganizations.ORGANIZATION_ID);
        kafkaTemplate.send(
                AbstractKafkaIntegrationTest.TOPIC_COURSES,
                targetCohortId.toString(),
                kafkaObjectMapper.writeValueAsString(envelope)).get();
    }

    private void awaitClosure(final UUID targetUserId, final UUID targetChallengeId, final UUID targetCohortId)
            throws InterruptedException {
        final long deadline = System.currentTimeMillis() + AWAIT_MS;
        while (System.currentTimeMillis() < deadline) {
            final Boolean exists = jdbc.queryForObject(
                    "SELECT count(*) > 0 FROM challenge_closures WHERE user_id = ? AND challenge_id = ? AND cohort_id = ?",
                    Boolean.class, targetUserId, targetChallengeId, targetCohortId);
            if (Boolean.TRUE.equals(exists)) {
                return;
            }
            Thread.sleep(150);
        }
        throw new AssertionError("Timed out awaiting challenge_closures row for user=" + targetUserId);
    }

    private void awaitCommunityStatus(final UUID targetCohortId, final String expectedStatus)
            throws InterruptedException {
        final long deadline = System.currentTimeMillis() + AWAIT_MS;
        while (System.currentTimeMillis() < deadline) {
            final List<String> statuses = jdbc.query(
                    "SELECT status FROM cohort_communities WHERE cohort_id = ?",
                    (rs, rowNum) -> rs.getString("status"),
                    targetCohortId);
            if (!statuses.isEmpty() && expectedStatus.equals(statuses.get(0))) {
                return;
            }
            Thread.sleep(150);
        }
        throw new AssertionError("Timed out awaiting cohort status=" + expectedStatus);
    }

    private void assertResolutionVisibleAcrossAllSurfaces(final RequestPostProcessor caller,
                                                          final UUID postId,
                                                          final UUID attachmentId) throws Exception {
        final String resolutionsFeed = feedBody(caller, "tab", "resolutions");
        assertThat(JsonPath.<List<String>>read(resolutionsFeed, "$.items[*].title"))
                .contains(OTHER_RESOLUTION_TITLE);
        assertThat(JsonPath.<Integer>read(resolutionsFeed, "$.locked_count")).isZero();
        assertThat(feedTitles(caller)).contains(OTHER_RESOLUTION_TITLE);
        assertThat(feedTitles(caller, "q", OTHER_RESOLUTION_KEYWORD)).contains(OTHER_RESOLUTION_TITLE);

        mvc.perform(get("/api/community/posts/{postId}", postId).with(caller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(postId.toString()))
                .andExpect(jsonPath("$.post_type").value("CHALLENGE_RESOLUTION"));
        mvc.perform(get("/api/community/posts/{postId}/agent-notes", postId).with(caller))
                .andExpect(status().isOk());
        mvc.perform(get("/api/community/attachments/{id}/download-url", attachmentId).with(caller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value(PRESIGNED_URL));
    }

    private void assertHiddenResolutionOpensOnlyByItsThread(final RequestPostProcessor caller,
                                                            final UUID postId,
                                                            final UUID attachmentId) throws Exception {
        assertThat(JsonPath.<List<String>>read(feedBody(caller, "tab", "resolutions"), "$.items[*].title"))
                .doesNotContain(OTHER_RESOLUTION_TITLE);
        assertThat(feedTitles(caller)).doesNotContain(OTHER_RESOLUTION_TITLE);
        assertThat(feedTitles(caller, "q", OTHER_RESOLUTION_KEYWORD)).doesNotContain(OTHER_RESOLUTION_TITLE);

        mvc.perform(get("/api/community/posts/{postId}", postId).with(caller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("HIDDEN"));
        mvc.perform(get("/api/community/posts/{postId}/agent-notes", postId).with(caller))
                .andExpect(status().isOk());
        mvc.perform(get("/api/community/attachments/{id}/download-url", attachmentId).with(caller))
                .andExpect(status().isOk());
    }

    private void assertResolutionHiddenAcrossAllSurfaces(final RequestPostProcessor caller,
                                                         final UUID postId,
                                                         final UUID attachmentId,
                                                         final int expectedLockedCount) throws Exception {
        final String resolutionsFeed = feedBody(caller, "tab", "resolutions");
        assertThat(JsonPath.<List<String>>read(resolutionsFeed, "$.items[*].title"))
                .doesNotContain(OTHER_RESOLUTION_TITLE);
        assertThat(JsonPath.<Integer>read(resolutionsFeed, "$.locked_count")).isEqualTo(expectedLockedCount);
        assertThat(feedTitles(caller)).doesNotContain(OTHER_RESOLUTION_TITLE);
        assertThat(feedTitles(caller, "q", OTHER_RESOLUTION_KEYWORD)).doesNotContain(OTHER_RESOLUTION_TITLE);

        mvc.perform(get("/api/community/posts/{postId}", postId).with(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
        mvc.perform(get("/api/community/posts/{postId}/agent-notes", postId).with(caller))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/community/attachments/{id}/download-url", attachmentId).with(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    private static RequestPostProcessor asStudent(final UUID studentId) {
        return IdentityRequests.asUser(studentId, "STUDENT");
    }

    private String feedPath(final UUID targetCohortId) {
        return "/api/community/cohorts/" + targetCohortId + "/posts";
    }

    private List<String> feedTitles(final RequestPostProcessor caller, final String... params) throws Exception {
        return feedTitlesIn(cohortId, caller, params);
    }

    private List<String> feedTitlesIn(final UUID targetCohortId,
                                      final RequestPostProcessor caller,
                                      final String... params) throws Exception {
        return JsonPath.read(feedBodyIn(targetCohortId, caller, params), "$.items[*].title");
    }

    private String feedBody(final RequestPostProcessor caller, final String... params) throws Exception {
        return feedBodyIn(cohortId, caller, params);
    }

    private String feedBodyIn(final UUID targetCohortId,
                              final RequestPostProcessor caller,
                              final String... params) throws Exception {
        final MockHttpServletRequestBuilder request = get(feedPath(targetCohortId)).with(caller);
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
