package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptResponse;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPromptRenderer;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingPromptApprovalEntity;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPromptApprovalException;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingPromptApprovalJpaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;

/**
 * Internal acknowledgements under the application review service's lock.
 */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
@SuppressWarnings("PMD.CommentSize")
public class LlmGradingPromptApprovalService {

    /** Wire state of a matching creator acknowledgement. */
    private static final String APPROVED = "APPROVED";

    /** Shared JSON codec for an unambiguous fingerprint envelope. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Separate append-only acknowledgements; never modify the reviewed rubric. */
    private final LlmGradingPromptApprovalJpaRepository approvals;

    /**
     * Builds a private preview without inference, token requests or writes.
     * @param version authorized saved version
     * @return exact preview and its current acknowledgement state
     */
    public LlmGradingPromptResponse preview(GradingRubricVersion version) {
        var rendered = new GradingPromptRenderer().preview(version);
        String hash = fingerprint(version, rendered);
        var approval = approvals.findById(version.versionId()).filter(saved -> currentTemplate(version)
                && hash.equals(saved.getPreviewSha256())).orElse(null);
        String defaultInstructions = GradingPromptRenderer.defaultEditableInstructions();
        String editableInstructions = version.rubric().platformInstructions() == null ? defaultInstructions
                : GradingPromptRenderer.normalizeEditableInstructions(version.rubric().platformInstructions());
        return new LlmGradingPromptResponse(version.versionId(), version.promptTemplateVersion(), hash,
                rendered.systemInstructions(), rendered.inputJson(), rendered.outputSchemaJson(),
                editableInstructions, defaultInstructions, approval == null ? "PENDING" : APPROVED,
                approval == null ? null : approval.getApprovedBy(), approval == null ? null : approval.getApprovedAt());
    }

    /**
     * Records the first acknowledgement, idempotently, under the challenge write lock.
     * @param version exact authorized saved content, selected or candidate
     * @param callerId authenticated creator
     * @param expectedHash fingerprint actually displayed by the client
     * @return acknowledged preview
     */
    public LlmGradingPromptResponse approve(GradingRubricVersion version, String callerId, String expectedHash) {
        if (!currentTemplate(version)) {
            throw new GradingPromptApprovalException("Save a new rubric version using the current prompt template before approval");
        }
        var preview = preview(version);
        if (!preview.previewSha256().equals(expectedHash)) {
            throw new GradingPromptApprovalException("The grading prompt changed; save and review the current version before approval");
        }
        if (!APPROVED.equals(preview.approvalStatus())) {
            if (approvals.existsById(version.versionId())) {
                throw new GradingPromptApprovalException("The stored approval does not match the current preview; "
                        + "a new rubric or template version is required before approval");
            }
            approvals.saveAndFlush(LlmGradingPromptApprovalEntity.builder().id(version.versionId())
                    .previewSha256(expectedHash).approvedBy(callerId).approvedAt(Instant.now().truncatedTo(ChronoUnit.MICROS)).build());
        }
        return preview(version);
    }

    /**
     * Requires approval for new activation/starts, not existing pinned attempts.
     * @param version current configuration under the challenge lock
     */
    public void requireApproved(GradingRubricVersion version) {
        if (!isApproved(version)) {
            throw new GradingPromptApprovalException("The current grading prompt requires creator approval before starting LLM attempts");
        }
    }

    /**
     * Whether the version has a matching acknowledgement on a supported template.
     * The template is checked first, so an unsupported one is pending, not an error.
     * @param version saved projection
     * @return true only when approved
     */
    public boolean isApproved(GradingRubricVersion version) {
        return currentTemplate(version) && APPROVED.equals(preview(version).approvalStatus());
    }

    /**
     * Copies the approval of a source version onto a copy of its content, such as a pool variant's clone, but only
     * while the source approval is current. The copy has its own identity, so its fingerprint is computed again here;
     * the original approver and approval instant are kept, and the copy records the version it was inherited from.
     * @param source saved version whose approval may be inherited
     * @param copy saved version with the same content and template under a new identity
     * @return true when the approval was inherited, false when the source has no current approval
     */
    public boolean inheritApproval(GradingRubricVersion source, GradingRubricVersion copy) {
        if (!currentTemplate(source)) {
            return false;
        }
        var sourcePreview = preview(source);
        if (!APPROVED.equals(sourcePreview.approvalStatus())) {
            return false;
        }
        String hash = fingerprint(copy, new GradingPromptRenderer().preview(copy));
        approvals.saveAndFlush(LlmGradingPromptApprovalEntity.builder().id(copy.versionId()).previewSha256(hash)
                .approvedBy(sourcePreview.approvedBy()).approvedAt(sourcePreview.approvedAt())
                .inheritedFromLlmGradingVersionId(source.versionId()).build());
        return true;
    }

    private static boolean currentTemplate(GradingRubricVersion version) {
        String template = version.promptTemplateVersion();
        return DefaultGradingRubric.PROMPT_TEMPLATE_VERSION.equals(template)
                || GradingPromptRenderer.SCORING_GUIDANCE_TEMPLATE.equals(template)
                || GradingPromptRenderer.READABLE_TEXT_TEMPLATE.equals(template)
                || DefaultGradingRubric.LEGACY_PROMPT_TEMPLATE_VERSION.equals(template)
                || GradingPromptRenderer.REFACTORING_TEMPLATE.equals(template);
    }

    private static String fingerprint(GradingRubricVersion version, GradingPromptRenderer.PromptPreview preview) {
        String canonical = JSON.writeValueAsString(List.of(version.versionId().toString(),
                version.promptTemplateVersion(), preview.systemInstructions(), preview.inputJson(), preview.outputSchemaJson()));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }
}
