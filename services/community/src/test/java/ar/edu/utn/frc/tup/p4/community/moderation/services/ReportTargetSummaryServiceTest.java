package ar.edu.utn.frc.tup.p4.community.moderation.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;
import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserDisplayNames;
import ar.edu.utn.frc.tup.p4.community.integration.users.AuthorSummary;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ModerationAuditLogJpaRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentReportEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostVisibilityService;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ReportTargetSummaryServiceTest {

    private PostJpaRepository posts;
    private PostAnswerJpaRepository answers;
    private PostCommentJpaRepository comments;
    private ModerationAuditLogJpaRepository auditLogs;
    private UserDisplayNames displayNames;
    private PostAgentNoteJpaRepository agentNotes;
    private ReportTargetSummaryService service;

    @BeforeEach
    void setUp() {
        posts = mock(PostJpaRepository.class);
        answers = mock(PostAnswerJpaRepository.class);
        comments = mock(PostCommentJpaRepository.class);
        auditLogs = mock(ModerationAuditLogJpaRepository.class);
        displayNames = mock(UserDisplayNames.class);
        agentNotes = mock(PostAgentNoteJpaRepository.class);
        service = new ReportTargetSummaryService(posts, answers, comments, auditLogs,
                displayNames, agentNotes,
                mock(ar.edu.utn.frc.tup.p4.community.posts.services.PostVisibilityService.class));
    }

    @Test
    void targetKeyIsStableAndUnambiguousForTypeAndId() {
        var id = java.util.UUID.randomUUID();

        assertThat(ReportTargetSummaryService.targetKey("POST", id)).isEqualTo("POST:" + id);
        assertThat(ReportTargetSummaryService.targetKey("POST", id))
                .isNotEqualTo(ReportTargetSummaryService.targetKey("ANSWER", id));
    }

    @Test
    void unknownTargetTypeProducesNoResolvedTarget() {
        var report = new ContentReportEntity();
        report.setTargetType("UNKNOWN");
        report.setTargetId(java.util.UUID.randomUUID());

        assertThat(service.resolveTargets(List.of(report))).isEmpty();
    }

    @Test
    void resolvesAgentNoteTargetWithoutAnAuthor() {
        var noteId = java.util.UUID.randomUUID();
        var postId = java.util.UUID.randomUUID();
        var note = new PostAgentNoteEntity();
        note.setId(noteId);
        note.setPostId(postId);
        note.setReplyMarkdown("respuesta del agente");
        note.setHidden(true);
        var report = new ContentReportEntity();
        report.setTargetType("AGENT_NOTE");
        report.setTargetId(noteId);
        when(agentNotes.findAllById(any())).thenReturn(List.of(note));

        var target = service.resolveTargets(List.of(report)).get(
                ReportTargetSummaryService.targetKey("AGENT_NOTE", noteId));

        assertThat(target.authorUserId()).isNull();
        assertThat(target.postId()).isEqualTo(postId);
        assertThat(target.excerpt()).isEqualTo("respuesta del agente");
        assertThat(target.hidden()).isTrue();
    }

    @Test
    void agentNoteWithoutReplyHasNoExcerpt() {
        var noteId = java.util.UUID.randomUUID();
        var note = new PostAgentNoteEntity();
        note.setId(noteId);
        note.setPostId(java.util.UUID.randomUUID());
        note.setReplyMarkdown("   ");
        when(agentNotes.findAllById(any())).thenReturn(List.of(note));

        var target = service.resolveTargets(List.of(reportOf("AGENT_NOTE", noteId))).get(
                ReportTargetSummaryService.targetKey("AGENT_NOTE", noteId));

        assertThat(target.excerpt()).isNull();
    }

    @Test
    void resolvesAnswerAndCommentTargetsWithTheirParentPost() {
        var answerId = java.util.UUID.randomUUID();
        var commentId = java.util.UUID.randomUUID();
        var answerPostId = java.util.UUID.randomUUID();
        var commentPostId = java.util.UUID.randomUUID();
        var answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(answerPostId);
        answer.setAuthorUserId(java.util.UUID.randomUUID());
        answer.setContentMarkdown("respuesta");
        answer.setHidden(true);
        var comment = new PostCommentEntity();
        comment.setId(commentId);
        comment.setPostId(commentPostId);
        comment.setAuthorUserId(java.util.UUID.randomUUID());
        comment.setContentText("comentario");
        comment.setHidden(false);
        var answerReport = reportOf("ANSWER", answerId);
        var commentReport = reportOf("COMMENT", commentId);
        when(answers.findAllById(any())).thenReturn(List.of(answer));
        when(comments.findAllById(any())).thenReturn(List.of(comment));

        var targets = service.resolveTargets(List.of(answerReport, commentReport));

        assertThat(targets.get(ReportTargetSummaryService.targetKey("ANSWER", answerId)))
                .satisfies(target -> {
                    assertThat(target.postId()).isEqualTo(answerPostId);
                    assertThat(target.excerpt()).isEqualTo("respuesta");
                    assertThat(target.hidden()).isTrue();
                });
        assertThat(targets.get(ReportTargetSummaryService.targetKey("COMMENT", commentId)))
                .satisfies(target -> {
                    assertThat(target.postId()).isEqualTo(commentPostId);
                    assertThat(target.excerpt()).isEqualTo("comentario");
                    assertThat(target.hidden()).isFalse();
                });
    }

    private ContentReportEntity reportOf(final String targetType, final java.util.UUID targetId) {
        var report = new ContentReportEntity();
        report.setTargetType(targetType);
        report.setTargetId(targetId);
        return report;
    }

    @Test
    void missingTargetProducesAnItemWithoutTargetDetails() {
        ContentReportEntity report = new ContentReportEntity();
        report.setId(java.util.UUID.randomUUID());
        report.setCohortId(java.util.UUID.randomUUID());
        report.setTargetType("POST");
        report.setTargetId(java.util.UUID.randomUUID());
        report.setReporterUserId(java.util.UUID.randomUUID());
        report.setReason("SPAM");
        report.setStatus(ContentReportEntity.STATUS_PENDING);

        var item = service.toItem(report, null, Map.of());

        assertThat(item.targetPostId()).isNull();
        assertThat(item.targetExcerpt()).isNull();
        assertThat(item.targetAuthorDisplayName()).isNull();
        assertThat(item.targetHidden()).isNull();
    }

    @Test
    void toItemKeepsTargetDataWhenAuthorSummaryIsUnavailable() {
        var report = new ContentReportEntity();
        report.setReporterUserId(java.util.UUID.randomUUID());
        report.setTargetType("POST");
        report.setTargetId(java.util.UUID.randomUUID());
        var target = new ReportTargetSummaryService.TargetSnapshot(
                java.util.UUID.randomUUID(), "excerpt", java.util.UUID.randomUUID(), false, null);

        var item = service.toItem(report, target, Map.of());

        assertThat(item.reporterDisplayName()).isNull();
        assertThat(item.targetAuthorDisplayName()).isNull();
        assertThat(item.targetAuthorUserId()).isEqualTo(target.authorUserId());
        assertThat(item.targetExcerpt()).isEqualTo("excerpt");
        assertThat(item.targetHidden()).isFalse();
    }

    @Test
    void toItemLeavesReporterNameNullWhenReportHasNoReporter() {
        var report = reportOf("POST", java.util.UUID.randomUUID());
        report.setReporterUserId(null);

        var item = service.toItem(report, null, Map.of());

        assertThat(item.reporterUserId()).isNull();
        assertThat(item.reporterDisplayName()).isNull();
        assertThat(item.reporterAvatarUrl()).isNull();
    }

    @Test
    void toItemLeavesReviewerFieldsNullWhenReportIsNotReviewed() {
        var report = reportOf("POST", java.util.UUID.randomUUID());
        report.setReviewedByUserId(null);

        var item = service.toItem(report, null, Map.of());

        assertThat(item.reviewedByUserId()).isNull();
        assertThat(item.reviewedByDisplayName()).isNull();
        assertThat(item.reviewedAt()).isNull();
    }

    @Test
    void postExcerptFlattensWhitespaceAndAddsEllipsisAtTheLimit() {
        var postId = java.util.UUID.randomUUID();
        String longContent = "contenido ".repeat(30);
        var post = PostTestFactory.createWithForum(postId, java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "QUESTION", null,
                "Titulo", longContent, false);
        ContentReportEntity report = new ContentReportEntity();
        report.setTargetType("POST");
        report.setTargetId(postId);

        when(posts.findAllById(any())).thenReturn(List.of(post));

        var snapshot = service.resolveTargets(List.of(report)).get(
                ReportTargetSummaryService.targetKey("POST", postId));

        assertThat(snapshot.excerpt()).hasSize(203).endsWith("...").doesNotContain("\n");
    }

    @Test
    void postExcerptCombinesTitleAndBodyWithNormalizedWhitespace() {
        var postId = java.util.UUID.randomUUID();
        var post = PostTestFactory.createWithForum(postId, java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "QUESTION", null,
                "  Titulo  ", "  contenido\ncon saltos  ", false);
        when(posts.findAllById(any())).thenReturn(List.of(post));

        var snapshot = service.resolveTargets(List.of(reportOf("POST", postId))).get(
                ReportTargetSummaryService.targetKey("POST", postId));

        assertThat(snapshot.excerpt()).isEqualTo("Titulo - contenido con saltos");
    }

    @Test
    void marksHiddenPostTargetFromItsVisibilityStatus() {
        var postId = java.util.UUID.randomUUID();
        var post = PostTestFactory.createWithForum(postId, java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "QUESTION", null,
                "Titulo", "contenido", false);
        post.setStatus(PostVisibilityService.STATUS_HIDDEN);
        when(posts.findAllById(any())).thenReturn(List.of(post));

        var target = service.resolveTargets(List.of(reportOf("POST", postId))).get(
                ReportTargetSummaryService.targetKey("POST", postId));

        assertThat(target.hidden()).isTrue();
    }

    @Test
    void postExcerptUsesBodyWhenTitleIsBlank() {
        var postId = java.util.UUID.randomUUID();
        var post = PostTestFactory.createWithForum(postId, java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "QUESTION", null,
                "   ", "contenido", false);
        when(posts.findAllById(any())).thenReturn(List.of(post));

        var target = service.resolveTargets(List.of(reportOf("POST", postId))).get(
                ReportTargetSummaryService.targetKey("POST", postId));

        assertThat(target.excerpt()).isEqualTo("contenido");
    }

    @Test
    void postExcerptIsNullWhenTitleAndBodyAreBlank() {
        var postId = java.util.UUID.randomUUID();
        var post = PostTestFactory.createWithForum(postId, java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "QUESTION", null,
                "   ", "\n\t", false);
        when(posts.findAllById(any())).thenReturn(List.of(post));

        var target = service.resolveTargets(List.of(reportOf("POST", postId))).get(
                ReportTargetSummaryService.targetKey("POST", postId));

        assertThat(target.excerpt()).isNull();
    }

    @Test
    void attachesLatestModerationTimestampToResolvedTarget() {
        var postId = java.util.UUID.randomUUID();
        var post = PostTestFactory.createWithForum(postId, java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "QUESTION", null,
                "Titulo", "contenido", false);
        var report = new ContentReportEntity();
        report.setTargetType("POST");
        report.setTargetId(postId);
        var lastModified = Instant.parse("2026-01-02T03:04:05Z");
        var row = mock(ModerationAuditLogJpaRepository.LastModification.class);
        when(row.getTargetType()).thenReturn("POST");
        when(row.getTargetId()).thenReturn(postId);
        when(row.getLastModifiedAt()).thenReturn(lastModified);
        when(posts.findAllById(any())).thenReturn(List.of(post));
        when(auditLogs.findLastModifications(any())).thenReturn(List.of(row));

        var snapshot = service.resolveTargets(List.of(report)).get(
                ReportTargetSummaryService.targetKey("POST", postId));

        assertThat(snapshot.lastModifiedAt()).isEqualTo(lastModified);
    }

    @Test
    void ignoresAuditRowsForTargetsNotPresentInTheResolvedPage() {
        var postId = java.util.UUID.randomUUID();
        var post = PostTestFactory.createWithForum(postId, java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "QUESTION", null,
                "Titulo", "contenido", false);
        var row = mock(ModerationAuditLogJpaRepository.LastModification.class);
        when(row.getTargetType()).thenReturn("COMMENT");
        when(row.getTargetId()).thenReturn(java.util.UUID.randomUUID());
        when(row.getLastModifiedAt()).thenReturn(Instant.now());
        when(posts.findAllById(any())).thenReturn(List.of(post));
        when(auditLogs.findLastModifications(any())).thenReturn(List.of(row));

        var targets = service.resolveTargets(List.of(reportOf("POST", postId)));

        assertThat(targets).containsOnlyKeys(ReportTargetSummaryService.targetKey("POST", postId));
        assertThat(targets.get(ReportTargetSummaryService.targetKey("POST", postId))
                .lastModifiedAt()).isNull();
    }

    @Test
    void resolvesReporterReviewerAndTargetAuthorInOneDisplayNameLookup() {
        var reporter = java.util.UUID.randomUUID();
        var reviewer = java.util.UUID.randomUUID();
        var targetAuthor = java.util.UUID.randomUUID();
        var report = new ContentReportEntity();
        report.setReporterUserId(reporter);
        report.setReviewedByUserId(reviewer);
        report.setTargetType("POST");
        report.setTargetId(java.util.UUID.randomUUID());
        var target = new ReportTargetSummaryService.TargetSnapshot(targetAuthor, "excerpt",
                java.util.UUID.randomUUID(), false, null);
        when(displayNames.resolve(any())).thenReturn(Map.of(
                reporter, AuthorSummary.named("Reporter"),
                reviewer, AuthorSummary.named("Reviewer"),
                targetAuthor, AuthorSummary.named("Author")));

        var authors = service.resolveAuthors(List.of(report),
                Map.of(ReportTargetSummaryService.targetKey("POST", report.getTargetId()), target));

        assertThat(authors).containsEntry(reporter, AuthorSummary.named("Reporter"))
                .containsEntry(reviewer, AuthorSummary.named("Reviewer"))
                .containsEntry(targetAuthor, AuthorSummary.named("Author"));
        verify(displayNames).resolve(any());
    }

    @Test
    void resolvesOnlyReporterWhenTargetIsMissingAndThereIsNoReviewer() {
        var reporter = java.util.UUID.randomUUID();
        var report = new ContentReportEntity();
        report.setReporterUserId(reporter);
        report.setTargetType("POST");
        report.setTargetId(java.util.UUID.randomUUID());
        when(displayNames.resolve(any())).thenReturn(Map.of());

        service.resolveAuthors(List.of(report), Map.of());

        var ids = ArgumentCaptor.forClass(List.class);
        verify(displayNames).resolve(ids.capture());
        assertThat(ids.getValue()).containsExactly(reporter);
    }

    @Test
    void doesNotRequestAnAuthorForAgentNoteTargets() {
        var reporter = java.util.UUID.randomUUID();
        var report = reportOf("AGENT_NOTE", java.util.UUID.randomUUID());
        report.setReporterUserId(reporter);
        var target = new ReportTargetSummaryService.TargetSnapshot(
                null, "note", java.util.UUID.randomUUID(), false, null);
        when(displayNames.resolve(any())).thenReturn(Map.of());

        service.resolveAuthors(List.of(report), Map.of(
                ReportTargetSummaryService.targetKey("AGENT_NOTE", report.getTargetId()), target));

        var ids = ArgumentCaptor.forClass(List.class);
        verify(displayNames).resolve(ids.capture());
        assertThat(ids.getValue()).containsExactly(reporter);
    }

    @Test
    void toItemMapsReportAndResolvedAuthorFields() {
        var reporter = java.util.UUID.randomUUID();
        var reviewer = java.util.UUID.randomUUID();
        var targetAuthor = java.util.UUID.randomUUID();
        var report = new ContentReportEntity();
        report.setId(java.util.UUID.randomUUID());
        report.setCohortId(java.util.UUID.randomUUID());
        report.setTargetType("POST");
        report.setTargetId(java.util.UUID.randomUUID());
        report.setReporterUserId(reporter);
        report.setReviewedByUserId(reviewer);
        report.setReason("SPAM");
        report.setDescription("description");
        report.setStatus(ContentReportEntity.STATUS_PENDING);
        var createdAt = java.time.Instant.parse("2026-01-01T00:00:00Z");
        var reviewedAt = java.time.Instant.parse("2026-01-02T00:00:00Z");
        report.setCreatedAt(createdAt);
        report.setReviewedAt(reviewedAt);
        report.setResolutionNotes("resolved");
        var lastModified = java.time.Instant.parse("2026-02-03T04:05:06Z");
        var target = new ReportTargetSummaryService.TargetSnapshot(targetAuthor, "excerpt",
                java.util.UUID.randomUUID(), true, lastModified);

        var item = service.toItem(report, target, Map.of(
                reporter, new AuthorSummary("Reporter", "reporter-avatar"),
                reviewer, AuthorSummary.named("Reviewer"),
                targetAuthor, new AuthorSummary("Author", "author-avatar")));

        assertThat(item.reporterDisplayName()).isEqualTo("Reporter");
        assertThat(item.reporterAvatarUrl()).isEqualTo("reporter-avatar");
        assertThat(item.id()).isEqualTo(report.getId());
        assertThat(item.cohortId()).isEqualTo(report.getCohortId());
        assertThat(item.reason()).isEqualTo("SPAM");
        assertThat(item.description()).isEqualTo("description");
        assertThat(item.status()).isEqualTo(ContentReportEntity.STATUS_PENDING);
        assertThat(item.targetType()).isEqualTo("POST");
        assertThat(item.targetId()).isEqualTo(report.getTargetId());
        assertThat(item.createdAt()).isEqualTo(createdAt);
        assertThat(item.reviewedByDisplayName()).isEqualTo("Reviewer");
        assertThat(item.reviewedByUserId()).isEqualTo(reviewer);
        assertThat(item.reviewedAt()).isEqualTo(reviewedAt);
        assertThat(item.resolutionNotes()).isEqualTo("resolved");
        assertThat(item.targetAuthorDisplayName()).isEqualTo("Author");
        assertThat(item.targetAuthorUserId()).isEqualTo(targetAuthor);
        assertThat(item.targetAuthorAvatarUrl()).isEqualTo("author-avatar");
        assertThat(item.targetPostId()).isEqualTo(target.postId());
        assertThat(item.targetExcerpt()).isEqualTo("excerpt");
        assertThat(item.targetHidden()).isTrue();
        assertThat(item.lastModifiedAt()).isEqualTo(lastModified);
    }

    @Test
    void htmlContentLosesItsTagsBeforeTheExcerptIsCut() {
        var answerId = java.util.UUID.randomUUID();
        var commentId = java.util.UUID.randomUUID();
        var answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(java.util.UUID.randomUUID());
        answer.setAuthorUserId(java.util.UUID.randomUUID());
        answer.setContentMarkdown("<p>Hola <b>mundo</b></p><script>alert(1)</script>");
        answer.setContentFormat("HTML");
        var comment = new PostCommentEntity();
        comment.setId(commentId);
        comment.setPostId(java.util.UUID.randomUUID());
        comment.setAuthorUserId(java.util.UUID.randomUUID());
        comment.setContentText("<b>no es etiqueta</b>");
        comment.setContentFormat("MARKDOWN");
        when(answers.findAllById(any())).thenReturn(List.of(answer));
        when(comments.findAllById(any())).thenReturn(List.of(comment));

        var targets = service.resolveTargets(List.of(reportOf("ANSWER", answerId), reportOf("COMMENT", commentId)));

        assertThat(targets.get(ReportTargetSummaryService.targetKey("ANSWER", answerId)).excerpt())
                .isEqualTo("Hola mundo");
        assertThat(targets.get(ReportTargetSummaryService.targetKey("COMMENT", commentId)).excerpt())
                .isEqualTo("<b>no es etiqueta</b>");
    }

    @Test
    void longHtmlExcerptIsCutAfterTheTagsAreGone() {
        var answerId = java.util.UUID.randomUUID();
        var answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(java.util.UUID.randomUUID());
        answer.setAuthorUserId(java.util.UUID.randomUUID());
        answer.setContentMarkdown("<div class=\"" + "x".repeat(300) + "\">" + "a".repeat(250) + "</div>");
        answer.setContentFormat("HTML");
        when(answers.findAllById(any())).thenReturn(List.of(answer));

        var excerpt = service.resolveTargets(List.of(reportOf("ANSWER", answerId)))
                .get(ReportTargetSummaryService.targetKey("ANSWER", answerId)).excerpt();

        assertThat(excerpt).isEqualTo("a".repeat(200) + "...");
    }

    @Test
    void resolveContentResolvesPairsOfEveryContentTypeInOneLookupPerKind() {
        var postId = java.util.UUID.randomUUID();
        var answerId = java.util.UUID.randomUUID();
        var commentId = java.util.UUID.randomUUID();
        var noteId = java.util.UUID.randomUUID();
        var answerPostId = java.util.UUID.randomUUID();
        var commentPostId = java.util.UUID.randomUUID();
        var notePostId = java.util.UUID.randomUUID();
        var post = PostTestFactory.createWithForum(postId, java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "QUESTION", null,
                "Titulo", "contenido", false);
        var answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(answerPostId);
        answer.setContentMarkdown("respuesta");
        var comment = new PostCommentEntity();
        comment.setId(commentId);
        comment.setPostId(commentPostId);
        comment.setContentText("comentario");
        var note = new PostAgentNoteEntity();
        note.setId(noteId);
        note.setPostId(notePostId);
        note.setReplyMarkdown("nota");
        when(posts.findAllById(any())).thenReturn(List.of(post));
        when(answers.findAllById(any())).thenReturn(List.of(answer));
        when(comments.findAllById(any())).thenReturn(List.of(comment));
        when(agentNotes.findAllById(any())).thenReturn(List.of(note));

        var targets = service.resolveContent(List.of(
                new ReportTargetSummaryService.TargetRef("POST", postId),
                new ReportTargetSummaryService.TargetRef("ANSWER", answerId),
                new ReportTargetSummaryService.TargetRef("COMMENT", commentId),
                new ReportTargetSummaryService.TargetRef("AGENT_NOTE", noteId)));

        assertThat(targets).containsOnlyKeys(
                ReportTargetSummaryService.targetKey("POST", postId),
                ReportTargetSummaryService.targetKey("ANSWER", answerId),
                ReportTargetSummaryService.targetKey("COMMENT", commentId),
                ReportTargetSummaryService.targetKey("AGENT_NOTE", noteId));
        assertThat(targets.get(ReportTargetSummaryService.targetKey("POST", postId)).postId()).isEqualTo(postId);
        assertThat(targets.get(ReportTargetSummaryService.targetKey("POST", postId)).excerpt())
                .isEqualTo("Titulo - contenido");
        assertThat(targets.get(ReportTargetSummaryService.targetKey("ANSWER", answerId)).postId())
                .isEqualTo(answerPostId);
        assertThat(targets.get(ReportTargetSummaryService.targetKey("ANSWER", answerId)).excerpt())
                .isEqualTo("respuesta");
        assertThat(targets.get(ReportTargetSummaryService.targetKey("COMMENT", commentId)).postId())
                .isEqualTo(commentPostId);
        assertThat(targets.get(ReportTargetSummaryService.targetKey("AGENT_NOTE", noteId)).postId())
                .isEqualTo(notePostId);
        verify(posts).findAllById(java.util.Set.of(postId));
        verify(answers).findAllById(java.util.Set.of(answerId));
        verify(comments).findAllById(java.util.Set.of(commentId));
        verify(agentNotes).findAllById(java.util.Set.of(noteId));
    }

    @Test
    void resolveContentDoesNotQueryTheAuditLog() {
        var postId = java.util.UUID.randomUUID();
        var post = PostTestFactory.createWithForum(postId, java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "QUESTION", null,
                "Titulo", "contenido", false);
        when(posts.findAllById(any())).thenReturn(List.of(post));

        var targets = service.resolveContent(List.of(new ReportTargetSummaryService.TargetRef("POST", postId)));

        assertThat(targets.get(ReportTargetSummaryService.targetKey("POST", postId)).lastModifiedAt()).isNull();
        verify(auditLogs, never()).findLastModifications(any());
    }

    @Test
    void resolveContentIgnoresTypesThatAreNotContentAndMissingTargets() {
        var missingId = java.util.UUID.randomUUID();

        var targets = service.resolveContent(List.of(
                new ReportTargetSummaryService.TargetRef("COMMUNITY", java.util.UUID.randomUUID()),
                new ReportTargetSummaryService.TargetRef("ANSWER", missingId)));

        assertThat(targets).isEmpty();
        verify(answers).findAllById(java.util.Set.of(missingId));
    }

    @Test
    void resolveContentLeavesOutSoftDeletedTargetsOfEveryKindAndKeepsTheirLiveSiblings() {
        var postId = java.util.UUID.randomUUID();
        var livePostId = java.util.UUID.randomUUID();
        var answerId = java.util.UUID.randomUUID();
        var liveAnswerId = java.util.UUID.randomUUID();
        var commentId = java.util.UUID.randomUUID();
        var liveCommentId = java.util.UUID.randomUUID();
        var noteId = java.util.UUID.randomUUID();
        var liveNoteId = java.util.UUID.randomUUID();
        when(posts.findAllById(any())).thenReturn(List.of(postOf(postId, true), postOf(livePostId, false)));
        when(answers.findAllById(any())).thenReturn(List.of(answerOf(answerId, true), answerOf(liveAnswerId, false)));
        when(comments.findAllById(any()))
                .thenReturn(List.of(commentOf(commentId, true), commentOf(liveCommentId, false)));
        when(agentNotes.findAllById(any())).thenReturn(List.of(noteOf(noteId, true), noteOf(liveNoteId, false)));

        var targets = service.resolveContent(List.of(
                new ReportTargetSummaryService.TargetRef("POST", postId),
                new ReportTargetSummaryService.TargetRef("POST", livePostId),
                new ReportTargetSummaryService.TargetRef("ANSWER", answerId),
                new ReportTargetSummaryService.TargetRef("ANSWER", liveAnswerId),
                new ReportTargetSummaryService.TargetRef("COMMENT", commentId),
                new ReportTargetSummaryService.TargetRef("COMMENT", liveCommentId),
                new ReportTargetSummaryService.TargetRef("AGENT_NOTE", noteId),
                new ReportTargetSummaryService.TargetRef("AGENT_NOTE", liveNoteId)));

        assertThat(targets).containsOnlyKeys(
                ReportTargetSummaryService.targetKey("POST", livePostId),
                ReportTargetSummaryService.targetKey("ANSWER", liveAnswerId),
                ReportTargetSummaryService.targetKey("COMMENT", liveCommentId),
                ReportTargetSummaryService.targetKey("AGENT_NOTE", liveNoteId));
        assertThat(targets.get(ReportTargetSummaryService.targetKey("POST", livePostId)).excerpt())
                .isEqualTo("Titulo - contenido");
        assertThat(targets.get(ReportTargetSummaryService.targetKey("POST", livePostId)).postId())
                .isEqualTo(livePostId);
        assertThat(targets.get(ReportTargetSummaryService.targetKey("ANSWER", liveAnswerId)).excerpt())
                .isEqualTo("respuesta");
        assertThat(targets.get(ReportTargetSummaryService.targetKey("COMMENT", liveCommentId)).excerpt())
                .isEqualTo("comentario");
        assertThat(targets.get(ReportTargetSummaryService.targetKey("AGENT_NOTE", liveNoteId)).excerpt())
                .isEqualTo("nota");
    }

    @Test
    void resolveTargetsStillReturnsSoftDeletedTargetsForTheReportInbox() {
        var postId = java.util.UUID.randomUUID();
        var answerId = java.util.UUID.randomUUID();
        var commentId = java.util.UUID.randomUUID();
        var noteId = java.util.UUID.randomUUID();
        when(posts.findAllById(any())).thenReturn(List.of(postOf(postId, true)));
        when(answers.findAllById(any())).thenReturn(List.of(answerOf(answerId, true)));
        when(comments.findAllById(any())).thenReturn(List.of(commentOf(commentId, true)));
        when(agentNotes.findAllById(any())).thenReturn(List.of(noteOf(noteId, true)));

        var targets = service.resolveTargets(List.of(
                reportOf("POST", postId), reportOf("ANSWER", answerId),
                reportOf("COMMENT", commentId), reportOf("AGENT_NOTE", noteId)));

        assertThat(targets).containsOnlyKeys(
                ReportTargetSummaryService.targetKey("POST", postId),
                ReportTargetSummaryService.targetKey("ANSWER", answerId),
                ReportTargetSummaryService.targetKey("COMMENT", commentId),
                ReportTargetSummaryService.targetKey("AGENT_NOTE", noteId));
        assertThat(targets.get(ReportTargetSummaryService.targetKey("POST", postId)).excerpt())
                .isEqualTo("Titulo - contenido");
        assertThat(targets.get(ReportTargetSummaryService.targetKey("ANSWER", answerId)).excerpt())
                .isEqualTo("respuesta");
    }

    private static ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity postOf(
            final java.util.UUID id, final boolean deleted) {
        var post = PostTestFactory.createWithForum(id, java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "QUESTION", null,
                "Titulo", "contenido", false);
        post.setDeleted(deleted);
        return post;
    }

    private static PostAnswerEntity answerOf(final java.util.UUID id, final boolean deleted) {
        var answer = new PostAnswerEntity();
        answer.setId(id);
        answer.setPostId(java.util.UUID.randomUUID());
        answer.setContentMarkdown("respuesta");
        answer.setDeleted(deleted);
        return answer;
    }

    private static PostCommentEntity commentOf(final java.util.UUID id, final boolean deleted) {
        var comment = new PostCommentEntity();
        comment.setId(id);
        comment.setPostId(java.util.UUID.randomUUID());
        comment.setContentText("comentario");
        comment.setDeleted(deleted);
        return comment;
    }

    private static PostAgentNoteEntity noteOf(final java.util.UUID id, final boolean deleted) {
        var note = new PostAgentNoteEntity();
        note.setId(id);
        note.setPostId(java.util.UUID.randomUUID());
        note.setReplyMarkdown("nota");
        note.setDeleted(deleted);
        return note;
    }
}
