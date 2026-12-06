package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteQueryService;
import ar.edu.utn.frc.tup.p4.community.agentnotes.dtos.AgentNoteResponse;
import ar.edu.utn.frc.tup.p4.community.attachments.entities.AttachmentEntity;
import ar.edu.utn.frc.tup.p4.community.attachments.repositories.AttachmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.entities.TagEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.TagJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.storage.AttachmentPreviewUrls;
import java.util.List;
import java.util.UUID;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PostSupplementalDataServiceTest {

    private static final UUID POST_ID = UUID.randomUUID();
    private TagJpaRepository tags;
    private AttachmentJpaRepository attachments;
    private AgentNoteQueryService agentNotes;
    private AttachmentPreviewUrls previewUrls;
    private PostSupplementalDataService service;

    @BeforeEach
    void setUp() {
        tags = mock(TagJpaRepository.class);
        attachments = mock(AttachmentJpaRepository.class);
        agentNotes = mock(AgentNoteQueryService.class);
        previewUrls = mock(AttachmentPreviewUrls.class);
        service = new PostSupplementalDataService(tags, attachments, agentNotes, previewUrls);
    }

    @Test
    void mapsTagsToPublicResponses() {
        TagEntity tag = new TagEntity();
        UUID tagId = UUID.randomUUID();
        tag.setId(tagId);
        tag.setName("Java");
        tag.setNormalizedName("java");
        tag.setUsageCount(Integer.MAX_VALUE);
        when(tags.findByPostId(POST_ID)).thenReturn(List.of(tag));

        assertThat(service.findTags(POST_ID)).containsExactly(
                new ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse(
                        tagId, "Java", "java", Integer.MAX_VALUE));
        verify(tags).findByPostId(POST_ID);
    }

    @Test
    void returnsEmptyTagsWithoutCreatingResponses() {
        when(tags.findByPostId(POST_ID)).thenReturn(List.of());

        assertThat(service.findTags(POST_ID)).isEmpty();

        verify(tags).findByPostId(POST_ID);
        verifyNoMoreInteractions(tags);
        verifyNoMoreInteractions(attachments, agentNotes);
    }

    @Test
    void propagatesTagRepositoryFailure() {
        RuntimeException failure = new RuntimeException("tags unavailable");
        when(tags.findByPostId(POST_ID)).thenThrow(failure);

        assertThatThrownBy(() -> service.findTags(POST_ID)).isSameAs(failure);
        verify(tags).findByPostId(POST_ID);
        verifyNoMoreInteractions(tags);
        verifyNoMoreInteractions(attachments, agentNotes);
    }

    @Test
    void mapsMultipleTagsInRepositoryOrderIncludingZeroUsage() {
        TagEntity first = new TagEntity();
        first.setId(UUID.randomUUID());
        first.setName("Java");
        first.setNormalizedName("java");
        first.setUsageCount(0);
        TagEntity second = new TagEntity();
        second.setId(UUID.randomUUID());
        second.setName("Spring Boot");
        second.setNormalizedName("spring-boot");
        second.setUsageCount(12);
        when(tags.findByPostId(POST_ID)).thenReturn(List.of(first, second));

        assertThat(service.findTags(POST_ID)).extracting("name", "normalizedName", "usageCount")
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("Java", "java", 0),
                        org.assertj.core.groups.Tuple.tuple("Spring Boot", "spring-boot", 12));
        verify(tags).findByPostId(POST_ID);
    }

    @Test
    void deletedPostDoesNotQueryOrExposeAttachments() {
        assertThat(service.findAttachments(POST_ID, true)).isEmpty();

        verify(attachments, never()).findByPostId(POST_ID);
    }

    @Test
    void returnsEmptyAttachmentsWhenVisiblePostHasNoAttachments() {
        when(attachments.findByPostId(POST_ID)).thenReturn(List.of());

        assertThat(service.findAttachments(POST_ID, false)).isEmpty();

        verify(attachments).findByPostIdAndAnswerIdIsNullAndCommentIdIsNull(POST_ID);
        verify(attachments).findByPostId(POST_ID);
        verifyNoMoreInteractions(attachments);
    }

    @Test
    void propagatesAttachmentRepositoryFailure() {
        RuntimeException failure = new RuntimeException("attachments unavailable");
        when(attachments.findByPostId(POST_ID)).thenThrow(failure);

        assertThatThrownBy(() -> service.findAttachments(POST_ID, false)).isSameAs(failure);
        verify(attachments).findByPostIdAndAnswerIdIsNullAndCommentIdIsNull(POST_ID);
        verify(attachments).findByPostId(POST_ID);
        verifyNoMoreInteractions(attachments);
        verifyNoMoreInteractions(tags, agentNotes);
    }

    @Test
    void mapsAttachmentMetadataForVisiblePost() {
        UUID attachmentId = UUID.randomUUID();
        UUID uploaderId = UUID.randomUUID();
        AttachmentEntity attachment = new AttachmentEntity(attachmentId, POST_ID, "guide.pdf", 42L,
                "application/pdf", "objects/guide", uploaderId);
        Instant createdAt = Instant.parse("2026-10-29T10:00:00Z");
        attachment.setCreatedAt(createdAt);
        when(attachments.findByPostId(POST_ID)).thenReturn(List.of(attachment));

        assertThat(service.findAttachments(POST_ID, false)).singleElement().satisfies(response -> {
            assertThat(response.id()).isEqualTo(attachmentId);
            assertThat(response.postId()).isEqualTo(POST_ID);
            assertThat(response.filename()).isEqualTo("guide.pdf");
            assertThat(response.fileSize()).isEqualTo(42L);
            assertThat(response.uploadedByUserId()).isEqualTo(uploaderId);
            assertThat(response.createdAt()).isEqualTo(createdAt);
        });
    }

    @Test
    void mapsAllFieldsForMultipleAttachmentsAndPreservesOrder() {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        UUID firstUploader = UUID.randomUUID();
        UUID secondUploader = UUID.randomUUID();
        Instant firstCreated = Instant.parse("2026-10-28T10:00:00Z");
        Instant secondCreated = Instant.parse("2026-10-28T11:00:00Z");
        AttachmentEntity first = new AttachmentEntity(firstId, POST_ID, "a.txt", 0L,
                "text/plain", "objects/a", firstUploader);
        first.setCreatedAt(firstCreated);
        AttachmentEntity second = new AttachmentEntity(secondId, POST_ID, "b.png", 2048L,
                "image/png", "objects/b", secondUploader);
        second.setCreatedAt(secondCreated);
        when(attachments.findByPostId(POST_ID)).thenReturn(List.of(first, second));

        assertThat(service.findAttachments(POST_ID, false)).containsExactly(
                new ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAttachmentResponse(
                        firstId, POST_ID, "a.txt", 0L, "text/plain", firstUploader, firstCreated, null),
                new ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAttachmentResponse(
                        secondId, POST_ID, "b.png", 2048L, "image/png", secondUploader, secondCreated, null));
        verify(attachments).findByPostId(POST_ID);
    }

    @Test
    void mapsAttachmentsWithoutMutatingTheOriginalEntities() {
        UUID attachmentId = UUID.randomUUID();
        UUID uploaderId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-10-28T12:00:00Z");
        AttachmentEntity attachment = new AttachmentEntity(attachmentId, POST_ID, "archive.zip", 0L,
                "application/zip", "objects/archive", uploaderId);
        attachment.setCreatedAt(createdAt);
        when(attachments.findByPostId(POST_ID)).thenReturn(List.of(attachment));

        assertThat(service.findAttachments(POST_ID, false)).containsExactly(
                new ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAttachmentResponse(
                        attachmentId, POST_ID, "archive.zip", 0L, "application/zip", uploaderId, createdAt, null));

        assertThat(attachment.getId()).isEqualTo(attachmentId);
        assertThat(attachment.getPostId()).isEqualTo(POST_ID);
        assertThat(attachment.getFilename()).isEqualTo("archive.zip");
        assertThat(attachment.getFileSize()).isZero();
        assertThat(attachment.getContentType()).isEqualTo("application/zip");
        assertThat(attachment.getUploadedByUserId()).isEqualTo(uploaderId);
        assertThat(attachment.getCreatedAt()).isEqualTo(createdAt);
        verify(attachments).findByPostId(POST_ID);
    }

    @Test
    void delegatesAgentNoteLookupWithoutReimplementingVisibilityRules() {
        PostEntity post = new PostEntity();
        UserIdentity viewer = new UserIdentity(UUID.randomUUID(), java.util.Set.of("STUDENT"));
        List<AgentNoteResponse> expected = List.of(mock(AgentNoteResponse.class));
        when(agentNotes.notesFor(post, viewer)).thenReturn(expected);

        assertThat(service.findAgentNotes(post, viewer)).isSameAs(expected);

        verify(agentNotes).notesFor(post, viewer);
    }

    @Test
    void delegatesEmptyAgentNoteResultAndPreservesArguments() {
        PostEntity post = new PostEntity();
        UserIdentity viewer = new UserIdentity(UUID.randomUUID(), java.util.Set.of("MODERATOR"));
        when(agentNotes.notesFor(post, viewer)).thenReturn(List.of());

        assertThat(service.findAgentNotes(post, viewer)).isEmpty();

        verify(agentNotes).notesFor(post, viewer);
    }

    @Test
    void delegatesNullViewerWithoutApplyingLocalVisibilityRules() {
        PostEntity post = new PostEntity();
        List<AgentNoteResponse> expected = List.of(mock(AgentNoteResponse.class));
        when(agentNotes.notesFor(post, null)).thenReturn(expected);

        assertThat(service.findAgentNotes(post, null)).isSameAs(expected);

        verify(agentNotes).notesFor(post, null);
    }

    @Test
    void delegatesMultipleAgentNotesPreservingOrderAndListIdentity() {
        PostEntity post = new PostEntity();
        UserIdentity viewer = new UserIdentity(UUID.randomUUID(), java.util.Set.of("PROFESSOR"));
        List<AgentNoteResponse> expected = List.of(mock(AgentNoteResponse.class), mock(AgentNoteResponse.class));
        when(agentNotes.notesFor(post, viewer)).thenReturn(expected);

        assertThat(service.findAgentNotes(post, viewer)).isSameAs(expected)
                .containsExactlyElementsOf(expected);

        verify(agentNotes).notesFor(post, viewer);
        verifyNoMoreInteractions(agentNotes);
        verifyNoMoreInteractions(tags, attachments);
    }

    @Test
    void propagatesAgentNoteQueryFailuresWithoutCallingRepositories() {
        PostEntity post = new PostEntity();
        UserIdentity viewer = new UserIdentity(UUID.randomUUID(), java.util.Set.of("PROFESSOR"));
        RuntimeException failure = new RuntimeException("agent notes unavailable");
        when(agentNotes.notesFor(post, viewer)).thenThrow(failure);

        assertThatThrownBy(() -> service.findAgentNotes(post, viewer)).isSameAs(failure);

        verify(agentNotes).notesFor(post, viewer);
        verifyNoMoreInteractions(agentNotes);
        verifyNoMoreInteractions(tags, attachments);
    }

    @Test
    void keepsSupplementalSourcesIndependentWhenLoadedTogether() {
        TagEntity tag = new TagEntity();
        tag.setId(UUID.randomUUID());
        tag.setName("Testing");
        tag.setNormalizedName("testing");
        tag.setUsageCount(3);
        AttachmentEntity attachment = new AttachmentEntity(UUID.randomUUID(), POST_ID, "notes.txt", 8L,
                "text/plain", "objects/notes", UUID.randomUUID());
        PostEntity post = new PostEntity();
        UserIdentity viewer = new UserIdentity(UUID.randomUUID(), java.util.Set.of("STUDENT"));
        AgentNoteResponse note = mock(AgentNoteResponse.class);
        when(tags.findByPostId(POST_ID)).thenReturn(List.of(tag));
        when(attachments.findByPostId(POST_ID)).thenReturn(List.of(attachment));
        when(agentNotes.notesFor(post, viewer)).thenReturn(List.of(note));

        assertThat(service.findTags(POST_ID)).containsExactly(
                new ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse(
                        tag.getId(), "Testing", "testing", 3));
        assertThat(service.findAttachments(POST_ID, false)).containsExactly(
                new ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAttachmentResponse(
                        attachment.getId(), POST_ID, "notes.txt", 8L, "text/plain",
                        attachment.getUploadedByUserId(), attachment.getCreatedAt(), null));
        assertThat(service.findAgentNotes(post, viewer)).containsExactly(note);

        verify(tags).findByPostId(POST_ID);
        verify(attachments).findByPostId(POST_ID);
        verify(agentNotes).notesFor(post, viewer);
    }

    @Test
    void deletedPostStillAllowsIndependentTagsAndAgentNotesButSkipsAttachments() {
        TagEntity tag = new TagEntity();
        UUID tagId = UUID.randomUUID();
        tag.setId(tagId);
        tag.setName("Testing");
        tag.setNormalizedName("testing");
        tag.setUsageCount(1);
        PostEntity post = new PostEntity();
        UserIdentity viewer = new UserIdentity(UUID.randomUUID(), java.util.Set.of("STUDENT"));
        AgentNoteResponse note = mock(AgentNoteResponse.class);
        when(tags.findByPostId(POST_ID)).thenReturn(List.of(tag));
        when(agentNotes.notesFor(post, viewer)).thenReturn(List.of(note));

        assertThat(service.findTags(POST_ID)).containsExactly(
                new ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse(
                        tagId, "Testing", "testing", 1));
        assertThat(service.findAttachments(POST_ID, true)).isEmpty();
        assertThat(service.findAgentNotes(post, viewer)).containsExactly(note);

        verify(tags).findByPostId(POST_ID);
        verify(agentNotes).notesFor(post, viewer);
        verifyNoMoreInteractions(tags, agentNotes);
        verifyNoMoreInteractions(attachments);
    }
}
