package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPromptRenderer;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingPromptApprovalEntity;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPromptApprovalException;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingPromptApprovalJpaRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class LlmGradingPromptApprovalServiceTest {

    private final LlmGradingPromptApprovalJpaRepository approvals = mock(LlmGradingPromptApprovalJpaRepository.class);
    private final LlmGradingPromptApprovalService service = new LlmGradingPromptApprovalService(approvals);

    @Test
    void fingerprintIsStableAndBindsIdentityContentAndTemplateWithoutLoggingPrivateData() {
        var version = version(DefaultGradingRubric.PROMPT_TEMPLATE_VERSION);
        var preview = service.preview(version);
        assertThat(service.preview(version)).isEqualTo(preview);
        assertThat(preview.previewSha256()).matches("[a-f0-9]{64}");
        String envelope = tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(List.of(
                version.versionId().toString(), version.promptTemplateVersion(), preview.systemInstructions(),
                preview.inputJson(), preview.outputSchemaJson()));
        assertThat(preview.previewSha256()).isEqualTo(sha256(envelope));
        var anotherId = new GradingRubricVersion(UUID.randomUUID(), "challenge", 2, version.promptTemplateVersion(), version.rubric());
        var changedContent = new GradingRubricVersion(version.versionId(), "challenge", 1, version.promptTemplateVersion(),
                new GradingRubric(version.rubric().criteria(), List.of()));
        var changedTemplate = new GradingRubricVersion(version.versionId(), "challenge", 1,
                GradingPromptRenderer.COMMENT_TEMPLATE, version.rubric());
        assertThat(service.preview(anotherId).previewSha256()).isNotEqualTo(preview.previewSha256());
        assertThat(service.preview(changedContent).previewSha256()).isNotEqualTo(preview.previewSha256());
        assertThat(service.preview(changedTemplate).previewSha256()).isNotEqualTo(preview.previewSha256());
        assertThat(preview.toString()).doesNotContain(preview.systemInstructions(), preview.inputJson());
    }

    @Test
    void previewSeparatesTheEditableRulesFromTheFixedPlatformPolicy() {
        var defaults = service.preview(version(DefaultGradingRubric.PROMPT_TEMPLATE_VERSION));
        assertThat(defaults.defaultInstructions()).isEqualTo(GradingPromptRenderer.defaultEditableInstructions());
        assertThat(defaults.editableInstructions()).isEqualTo(defaults.defaultInstructions());

        var customRubric = new GradingRubric(DefaultGradingRubric.create().criteria(), List.of(),
                "  Grade only the supplied criteria.\r\nNever invent tests.  ");
        var custom = new GradingRubricVersion(UUID.randomUUID(), "challenge", 1,
                DefaultGradingRubric.PROMPT_TEMPLATE_VERSION, customRubric);

        var preview = service.preview(custom);
        assertThat(preview.editableInstructions()).isEqualTo("Grade only the supplied criteria.\nNever invent tests.");
        assertThat(preview.defaultInstructions()).isEqualTo(GradingPromptRenderer.defaultEditableInstructions());
        assertThat(preview.systemInstructions()).startsWith(preview.editableInstructions())
                .contains("Use supplied sandbox aggregates", "Return only the JSON object")
                .doesNotContain(GradingPromptRenderer.defaultEditableInstructions());
    }

    @Test
    void staleStoredFingerprintCannotBeReplacedUnderTheSameVersion() {
        var version = version(DefaultGradingRubric.PROMPT_TEMPLATE_VERSION);
        String actualHash = service.preview(version).previewSha256();
        when(approvals.findById(version.versionId())).thenReturn(Optional.of(LlmGradingPromptApprovalEntity.builder()
                .id(version.versionId()).previewSha256("0".repeat(64)).approvedBy("teacher").approvedAt(Instant.now()).build()));
        when(approvals.existsById(version.versionId())).thenReturn(true);

        assertThat(service.preview(version).approvalStatus()).isEqualTo("PENDING");
        assertThatThrownBy(() -> service.requireApproved(version)).isInstanceOf(GradingPromptApprovalException.class);
        assertThatThrownBy(() -> service.approve(version, "teacher", actualHash)).isInstanceOf(GradingPromptApprovalException.class)
                .hasMessageContaining("stored approval does not match").hasMessageNotContaining("template changed");
        org.mockito.Mockito.verify(approvals, org.mockito.Mockito.atLeastOnce()).findById(version.versionId());
        org.mockito.Mockito.verify(approvals).existsById(version.versionId());
        verifyNoMoreInteractions(approvals);
    }

    @Test
    void supportedButNonCurrentTemplateCannotActivateNewAttemptsEvenWithAMatchingAcknowledgement() {
        var version = version(GradingPromptRenderer.COMMENT_TEMPLATE);
        String hash = service.preview(version).previewSha256();
        when(approvals.findById(version.versionId())).thenReturn(Optional.of(LlmGradingPromptApprovalEntity.builder()
                .id(version.versionId()).previewSha256(hash).approvedBy("teacher").approvedAt(Instant.now()).build()));

        assertThat(service.preview(version).approvalStatus()).isEqualTo("PENDING");
        assertThatThrownBy(() -> service.requireApproved(version)).isInstanceOf(GradingPromptApprovalException.class);
        assertThatThrownBy(() -> service.approve(version, "teacher", hash)).isInstanceOf(GradingPromptApprovalException.class);
    }

    @Test
    void aCurrentApprovalIsInheritedByACopyUnderItsOwnFingerprintKeepingTheOriginalApproval() {
        var source = version(DefaultGradingRubric.PROMPT_TEMPLATE_VERSION);
        var copy = new GradingRubricVersion(UUID.randomUUID(), "variant", 1, source.promptTemplateVersion(), source.rubric());
        String sourceHash = service.preview(source).previewSha256();
        Instant approvedAt = Instant.parse("2026-01-02T03:04:05Z");
        when(approvals.findById(source.versionId())).thenReturn(Optional.of(LlmGradingPromptApprovalEntity.builder()
                .id(source.versionId()).previewSha256(sourceHash).approvedBy("teacher-1").approvedAt(approvedAt).build()));
        when(approvals.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(service.inheritApproval(source, copy)).isTrue();

        var captor = ArgumentCaptor.forClass(LlmGradingPromptApprovalEntity.class);
        verify(approvals).saveAndFlush(captor.capture());
        var inherited = captor.getValue();
        assertThat(inherited.getId()).isEqualTo(copy.versionId());
        assertThat(inherited.getPreviewSha256()).isEqualTo(service.preview(copy).previewSha256()).isNotEqualTo(sourceHash);
        assertThat(inherited.getApprovedBy()).isEqualTo("teacher-1");
        assertThat(inherited.getApprovedAt()).isEqualTo(approvedAt);
        assertThat(inherited.getInheritedFromLlmGradingVersionId()).isEqualTo(source.versionId());
    }

    @Test
    void anApprovedSourceOnAnOutdatedTemplateIsNeverInherited() {
        var source = version(GradingPromptRenderer.COMMENT_TEMPLATE);
        var copy = new GradingRubricVersion(UUID.randomUUID(), "variant", 1, source.promptTemplateVersion(), source.rubric());
        String sourceHash = service.preview(source).previewSha256();
        when(approvals.findById(source.versionId())).thenReturn(Optional.of(LlmGradingPromptApprovalEntity.builder()
                .id(source.versionId()).previewSha256(sourceHash).approvedBy("teacher-1").approvedAt(Instant.now()).build()));

        assertThat(service.inheritApproval(source, copy)).isFalse();
        verify(approvals, never()).saveAndFlush(any());
    }

    @Test
    void aStaleOrMissingApprovalOfTheSourceIsNeverInherited() {
        var source = version(DefaultGradingRubric.PROMPT_TEMPLATE_VERSION);
        var copy = new GradingRubricVersion(UUID.randomUUID(), "variant", 1, source.promptTemplateVersion(), source.rubric());
        when(approvals.findById(source.versionId())).thenReturn(Optional.of(LlmGradingPromptApprovalEntity.builder()
                .id(source.versionId()).previewSha256("0".repeat(64)).approvedBy("teacher-1").approvedAt(Instant.now()).build()));
        assertThat(service.inheritApproval(source, copy)).isFalse();

        when(approvals.findById(source.versionId())).thenReturn(Optional.empty());
        assertThat(service.inheritApproval(source, copy)).isFalse();
        verify(approvals, never()).saveAndFlush(any());
    }

    private static String sha256(String content) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    private static GradingRubricVersion version(String template) {
        return new GradingRubricVersion(UUID.randomUUID(), "challenge", 1, template, DefaultGradingRubric.create());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"practical-grading-v4", "practical-grading-v5",
            "practical-grading-v6"})
    void v4AndV5VersionsStayApprovable(String template) {
        var version = version(template);
        String hash = service.preview(version).previewSha256();
        when(approvals.findById(version.versionId())).thenReturn(Optional.of(LlmGradingPromptApprovalEntity.builder()
                .id(version.versionId()).previewSha256(hash).approvedBy("teacher").approvedAt(Instant.now()).build()));

        assertThat(service.preview(version).approvalStatus()).isEqualTo("APPROVED");
        assertThat(service.isApproved(version)).isTrue();
    }

    @Test
    void unknownTemplateFailsClosedWithAReviewConflictInsteadOfTryingToRenderIt() {
        var version = version("unsupported-template");
        assertThatThrownBy(() -> service.requireApproved(version)).isInstanceOf(GradingPromptApprovalException.class);
        assertThatThrownBy(() -> service.approve(version, "teacher", "0".repeat(64)))
                .isInstanceOf(GradingPromptApprovalException.class);
        org.mockito.Mockito.verifyNoInteractions(approvals);
    }
}
