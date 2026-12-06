package ar.edu.utn.frc.tup.p4.community.integration.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AssignModeratorRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.UpdateModeratorRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.RevokeModeratorRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortModeratorService;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportStatus;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuthorization;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ResolveReportRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ReportModerationService;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdatePostRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateAnswerRequest;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostEditService;
import ar.edu.utn.frc.tup.p4.community.posts.services.AnswerService;
import ar.edu.utn.frc.tup.p4.community.posts.services.TeacherValidationService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class NotificationsLifecycleIT extends AbstractIntegrationTest {

    @Autowired private TeacherValidationService validations;
    @Autowired private CohortModeratorService moderators;
    @Autowired private ReportModerationService reports;
    @Autowired private PostEditService postEdits;
    @Autowired private AnswerService answers;
    @Autowired private TransactionTemplate transactions;
    @Autowired private CommunityEventPublisher publisher;

    private UUID cohort;
    private UUID post;
    private UUID answer;
    private UUID author;
    private GatewayPrincipal teacher;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        cohort = UUID.randomUUID();
        post = UUID.randomUUID();
        answer = UUID.randomUUID();
        author = UUID.randomUUID();
        teacher = GatewayPrincipal.person(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, Set.of("PROFESSOR"));
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(teacher, null, List.of()));
        UUID forum = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohort, UUID.randomUUID(), "Community", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forum, cohort, "General", teacher.userId());
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown) "
                + "VALUES (?, ?, ?, ?, ?, ?)", post, cohort, forum, author, "Records en Java", "Consulta original");
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) VALUES (?, ?, ?, ?)",
                answer, post, author, "Respuesta original");
        when(cohortMembershipPort.findRole(any(), any())).thenAnswer(invocation ->
                Optional.of(invocation.getArgument(1).equals(teacher.userId()) ? "PROFESSOR" : "STUDENT"));
    }

    private List<JsonNode> notices(final String type) {
        return jdbc.query("SELECT payload::text FROM outbox_events WHERE event_type = ? ORDER BY created_at, id",
                (rs, row) -> {
                    try {
                        JsonNode envelope = mapper.readTree(rs.getString(1));
                        assertThat(envelope.get("organization_id").asText())
                                .isEqualTo(TestOrganizations.ORGANIZATION_ID.toString());
                        return envelope.get("payload");
                    } catch (java.io.IOException exception) {
                        throw new IllegalStateException(exception);
                    }
                }, type);
    }

    @Test
    void teacherValidationNotifiesOnlyActualTransitionsForPostsAndAnswers() {
        validations.applyPostValidation(post, true, teacher);
        validations.applyPostValidation(post, true, teacher);
        validations.applyPostValidation(post, false, teacher);
        validations.applyAnswerValidation(answer, true, teacher);
        validations.applyAnswerValidation(answer, false, teacher);
        List<JsonNode> events = notices("COMMUNITY_TEACHER_VALIDATION_CHANGED");
        assertThat(events).hasSize(4);
        assertThat(events).allSatisfy(payload -> {
            assertThat(payload.get("recipient_user_id").asText()).isEqualTo(author.toString());
            assertThat(payload.get("actor_user_id").asText()).isEqualTo(teacher.userId().toString());
        });
        assertThat(events.stream().filter(e -> e.get("validated").asBoolean()).count()).isEqualTo(2);
    }

    @Test
    void teacherDoesNotReceiveTheirOwnValidation() {
        jdbc.update("UPDATE posts SET author_user_id = ? WHERE id = ?", teacher.userId(), post);
        validations.applyPostValidation(post, true, teacher);
        assertThat(notices("COMMUNITY_TEACHER_VALIDATION_CHANGED")).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = ReportStatus.class, names = {"RESOLVED", "DISMISSED"})
    void resolvingATargetNotifiesEveryReporterWithoutInternalData(final ReportStatus outcome) {
        UUID first = report(author);
        UUID secondReporter = UUID.randomUUID();
        report(secondReporter);
        reports.resolve(first, new ResolveReportRequest(outcome, "Nota interna confidencial"), teacher);
        List<JsonNode> events = notices("COMMUNITY_REPORT_REVIEWED");
        assertThat(events).hasSize(2);
        assertThat(events).allSatisfy(payload -> {
            assertThat(payload.get("status").asText()).isEqualTo(outcome.name());
            assertThat(payload.toString()).doesNotContain("Nota interna", teacher.userId().toString(),
                    "resolution_notes", "reviewed_by", "reason");
        });
        assertThatThrownBy(() -> reports.resolve(first, new ResolveReportRequest(outcome, "Repetido"), teacher))
                .isInstanceOf(RuntimeException.class);
        assertThat(notices("COMMUNITY_REPORT_REVIEWED")).hasSize(2);
    }

    private UUID report(final UUID reporter) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO content_reports (id, cohort_id, target_type, target_id, reporter_user_id, reason) "
                + "VALUES (?, ?, 'POST', ?, ?, 'SPAM')", id, cohort, post, reporter);
        return id;
    }

    @Test
    void designationChangesNotifyOnceAndUnchangedExpirationIsSilent() {
        Instant first = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        moderators.assign(cohort, new AssignModeratorRequest(author, "Colaboración", first), teacher);
        moderators.update(cohort, author, new UpdateModeratorRequest(first, "Otro motivo"), teacher);
        moderators.update(cohort, author, new UpdateModeratorRequest(first.plus(1, ChronoUnit.DAYS), null), teacher);
        moderators.revoke(cohort, author, new RevokeModeratorRequest("Fin de tarea"), teacher);
        List<JsonNode> events = notices("COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED");
        assertThat(events).hasSize(3);
        assertThat(events.stream().map(e -> e.get("action").asText())).containsExactly("ASSIGNED", "EXPIRATION_CHANGED", "REVOKED");
        assertThat(events).allSatisfy(e ->
                assertThat(e.get("recipient_user_id").asText()).isEqualTo(author.toString()));
    }

    @Test
    void foreignEditCombinesTitleBodyAndTagsAndIgnoresNoOpAndSelfEdit() {
        UpdatePostRequest change = new UpdatePostRequest("Titulo corregido en Java", List.of("java"),
                "Consulta corregida", "Corrección docente");
        postEdits.updatePost(post, change, UserIdentity.from(teacher));
        postEdits.updatePost(post, change, UserIdentity.from(teacher));
        postEdits.updatePost(post, new UpdatePostRequest(null, null, "Mi propia corrección"),
                new UserIdentity(author, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT")));
        assertThat(notices("COMMUNITY_CONTENT_EDITED")).hasSize(1);
        assertThat(notices("COMMUNITY_CONTENT_EDITED").getFirst().get("changed_fields"))
                .isEqualTo(mapper.valueToTree(List.of("title", "body", "tags")));
    }

    @Test
    void foreignAnswerEditNotifiesOnlyWhenBodyChanges() {
        UpdateAnswerRequest change = new UpdateAnswerRequest("Respuesta corregida", "Corrección docente");
        answers.updateAnswer(answer, change, UserIdentity.from(teacher));
        answers.updateAnswer(answer, change, UserIdentity.from(teacher));
        assertThat(notices("COMMUNITY_CONTENT_EDITED")).hasSize(1);
        assertThat(notices("COMMUNITY_CONTENT_EDITED").getFirst().get("target_id").asText()).isEqualTo(answer.toString());
    }

    @Test
    void rollbackRemovesBothValidationAndNotice() {
        transactions.executeWithoutResult(status -> {
            validations.applyPostValidation(post, true, teacher);
            assertThat(notices("COMMUNITY_TEACHER_VALIDATION_CHANGED")).hasSize(1);
            status.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("SELECT is_teacher_validated FROM posts WHERE id = ?", Boolean.class, post)).isFalse();
        assertThat(notices("COMMUNITY_TEACHER_VALIDATION_CHANGED")).isEmpty();
    }

    @Test
    void existingNoticesIncludeThreadTitleAndExactAnswerOrCommentLink() {
        transactions.executeWithoutResult(tx -> {
            publisher.contentModerated(new CommunityEventTarget(cohort, CommunityEventTargetType.ANSWER,
                    answer, author, null), "HIDE", "Motivo público");
        });
        JsonNode payload = notices("COMMUNITY_CONTENT_MODERATED").getFirst();
        assertThat(payload.get("post_title")).isNotNull();
        assertThat(payload.get("post_title").asText()).isEqualTo("Records en Java");
        assertThat(payload.get("link").asText())
                .isEqualTo("/courses/" + cohort + "/community/posts/" + post + "#answer-" + answer);
        assertThat(payload.get("action_label").asText()).isEqualTo("Ocultamos tu contenido");
    }

    @Test
    void duplicateNoticeKeepsOriginalContextButOpensCanonicalPost() {
        UUID canonical = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown) "
                + "SELECT ?, cohort_id, forum_id, author_user_id, 'Publicación original', 'Contenido' FROM posts WHERE id = ?",
                canonical, post);
        jdbc.update("UPDATE posts SET canonical_post_id = ?, status = 'DUPLICATE' WHERE id = ?", canonical, post);
        transactions.executeWithoutResult(tx -> publisher.contentModerated(
                new CommunityEventTarget(cohort, CommunityEventTargetType.POST, post, author, null), "DUPLICATE", "Repetida"));
        JsonNode payload = notices("COMMUNITY_CONTENT_MODERATED").getFirst();
        assertThat(payload.get("canonical_post_id")).isNotNull();
        assertThat(payload.get("post_id").asText()).isEqualTo(post.toString());
        assertThat(payload.get("canonical_post_id").asText()).isEqualTo(canonical.toString());
        assertThat(payload.get("link").asText())
                .isEqualTo("/courses/" + cohort + "/community/posts/" + canonical);
    }

    @Test
    void moderationResolutionNotifiesOtherReportersAndSkipsTheReviewerOwnReport() {
        UUID own = report(teacher.userId());
        report(author);
        transactions.executeWithoutResult(tx -> reports.resolveFromModeration(own, ReportTargetType.POST, post,
                new ModerationAuthorization(cohort, CommunityRole.PROFESSOR), "Notas internas",
                ReportStatus.RESOLVED, teacher));
        List<JsonNode> events = notices("COMMUNITY_REPORT_REVIEWED");
        assertThat(events).hasSize(1);
        assertThat(events.getFirst().get("recipient_user_id").asText()).isEqualTo(author.toString());
        transactions.executeWithoutResult(tx -> reports.resolveFromModeration(own, ReportTargetType.POST, post,
                new ModerationAuthorization(cohort, CommunityRole.PROFESSOR), "Repetida",
                ReportStatus.RESOLVED, teacher));
        assertThat(notices("COMMUNITY_REPORT_REVIEWED")).hasSize(1);
    }

    @Test
    void newCommentNoticeOpensTheCommentInsteadOfItsParentAnswer() {
        var comment = new ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity();
        comment.setId(UUID.randomUUID());
        comment.setCohortId(cohort);
        comment.setPostId(post);
        comment.setAuthorUserId(teacher.userId());
        transactions.executeWithoutResult(tx -> publisher.commentReceived(comment,
                new CommunityEventTarget(cohort, CommunityEventTargetType.ANSWER, answer, author, null)));
        JsonNode payload = notices("COMMUNITY_COMMENT_RECEIVED").getFirst();
        assertThat(payload.get("link").asText())
                .endsWith("/posts/" + post + "#comment-" + comment.getId());
        assertThat(payload.get("post_title").asText()).isEqualTo("Records en Java");
    }

    @Test
    void replayingTheSameFractionalExpirationDoesNotSendADateChangeNotice() {
        Instant expires = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).plusNanos(123456789);
        moderators.assign(cohort, new AssignModeratorRequest(author, null, expires), teacher);
        moderators.update(cohort, author, new UpdateModeratorRequest(expires, null), teacher);
        assertThat(notices("COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED")).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"post", "answer"})
    void identicalConcurrentEditsProduceOnlyOneChangeNotice(final String target) throws Exception {
        try (var executor = Executors.newFixedThreadPool(2)) {
            List<Future<?>> requests = new ArrayList<>();
            transactions.executeWithoutResult(tx -> {
                // Hold both writers after their initial read; no timing-based race is required.
                jdbc.queryForObject("SELECT id FROM forums WHERE id = "
                        + "(SELECT forum_id FROM posts WHERE id = ?) FOR UPDATE", UUID.class, post);
                for (int i = 0; i < 2; i++) {
                    requests.add(executor.submit(() -> {
                        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                        teacher, null, List.of()));
                        try {
                            if ("post".equals(target)) {
                                postEdits.updatePost(post, new UpdatePostRequest(null, null, "Contenido corregido",
                                        "Corrección docente"), UserIdentity.from(teacher));
                            } else {
                                answers.updateAnswer(answer, new UpdateAnswerRequest("Contenido corregido",
                                        "Corrección docente"), UserIdentity.from(teacher));
                            }
                        } finally {
                            org.springframework.security.core.context.SecurityContextHolder.clearContext();
                        }
                    }));
                }
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                int blocked = 0;
                while (blocked < 2 && System.nanoTime() < deadline) {
                    jdbc.execute("SELECT pg_stat_clear_snapshot()");
                    blocked = jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity "
                            + "WHERE datname = current_database() AND wait_event_type = 'Lock' "
                            + "AND pid <> pg_backend_pid()", Integer.class);
                    if (blocked < 2) {
                        java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(20));
                    }
                }
                assertThat(blocked).as("both edits reached a database lock").isEqualTo(2);
            });
            for (Future<?> request : requests) {
                request.get(10, TimeUnit.SECONDS);
            }
        }
        assertThat(notices("COMMUNITY_CONTENT_EDITED")).hasSize(1);
    }

    @Test
    void hiddenPostNoticeOmitsTitleAndUsesAccessibleCommunityDestination() {
        jdbc.update("UPDATE posts SET status = 'HIDDEN' WHERE id = ?", post);
        transactions.executeWithoutResult(tx -> publisher.contentModerated(
                new CommunityEventTarget(cohort, CommunityEventTargetType.POST, post, author, null), "HIDE", "Motivo"));
        JsonNode payload = notices("COMMUNITY_CONTENT_MODERATED").getFirst();
        assertThat(payload.has("post_title")).isFalse();
        assertThat(payload.has("post_id")).isFalse();
        assertThat(payload.get("link").asText()).isEqualTo("/courses/" + cohort + "/community");
    }

    @ParameterizedTest
    @ValueSource(strings = {"hidden", "deleted"})
    void reviewedReportOnUnavailablePostUsesCommunityDestination(final String state) {
        UUID reportId = report(author);
        if ("hidden".equals(state)) {
            jdbc.update("UPDATE posts SET status = 'HIDDEN' WHERE id = ?", post);
        } else {
            jdbc.update("UPDATE posts SET is_deleted = true WHERE id = ?", post);
        }
        reports.resolve(reportId, new ResolveReportRequest(ReportStatus.RESOLVED, "Privado"), teacher);
        assertThat(notices("COMMUNITY_REPORT_REVIEWED").getFirst().get("link").asText())
                .isEqualTo("/courses/" + cohort + "/community");
    }

    @ParameterizedTest
    @ValueSource(strings = {"hidden", "deleted"})
    void duplicateNoticeDoesNotLinkToUnavailableCanonicalPost(final String state) {
        UUID canonical = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, status, is_deleted) "
                + "SELECT ?, cohort_id, forum_id, author_user_id, 'Original', 'Contenido', ?, ? FROM posts WHERE id = ?",
                canonical, "hidden".equals(state) ? "HIDDEN" : "OPEN", "deleted".equals(state), post);
        jdbc.update("UPDATE posts SET canonical_post_id = ?, status = 'DUPLICATE' WHERE id = ?", canonical, post);
        transactions.executeWithoutResult(tx -> publisher.contentModerated(
                new CommunityEventTarget(cohort, CommunityEventTargetType.POST, post, author, null), "DUPLICATE", "Repetida"));
        assertThat(notices("COMMUNITY_CONTENT_MODERATED").getFirst().get("link").asText())
                .isEqualTo("/courses/" + cohort + "/community");
    }

    @ParameterizedTest
    @ValueSource(strings = {"validation", "report", "assignment", "edit"})
    void anActualOutboxFailureRollsBackTheDomainChange(final String operation) {
        UUID reportId = report(author);
        jdbc.execute("ALTER TABLE outbox_events ADD CONSTRAINT test_activity_rejected "
                + "CHECK (event_type NOT IN ('COMMUNITY_TEACHER_VALIDATION_CHANGED','COMMUNITY_REPORT_REVIEWED',"
                + "'COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED','COMMUNITY_CONTENT_EDITED'))");
        try {
            assertThatThrownBy(() -> {
                switch (operation) {
                    case "validation" -> validations.applyPostValidation(post, true, teacher);
                    case "report" -> reports.resolve(reportId,
                            new ResolveReportRequest(ReportStatus.RESOLVED, "Confidencial"), teacher);
                    case "assignment" -> moderators.assign(cohort, new AssignModeratorRequest(author, null, null), teacher);
                    case "edit" -> postEdits.updatePost(post,
                            new UpdatePostRequest("Título modificado", null, null, "Corrección"), UserIdentity.from(teacher));
                    default -> throw new IllegalArgumentException(operation);
                }
            }).isInstanceOf(RuntimeException.class);
        } finally {
            jdbc.execute("ALTER TABLE outbox_events DROP CONSTRAINT test_activity_rejected");
        }
        assertThat(jdbc.queryForObject("SELECT is_teacher_validated FROM posts WHERE id = ?", Boolean.class, post)).isFalse();
        assertThat(jdbc.queryForObject("SELECT title FROM posts WHERE id = ?", String.class, post)).isEqualTo("Records en Java");
        assertThat(jdbc.queryForObject("SELECT status FROM content_reports WHERE id = ?", String.class, reportId))
                .isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cohort_moderator_assignments", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class)).isZero();
    }

    @AfterEach
    void clearIdentity() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }
}
