package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengePreviewResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSettingsBody;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentDescriptorResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only challenge preview for teaching and management roles (#302).
 *
 * <p>Deliberately verifies nothing about the caller beyond the role the controller
 * already enforced: no enrolment, no course membership and no ownership. It never
 * opens an attempt, reserves lives or items, or writes anywhere. For theoretical
 * challenges it composes Tema 04's content descriptor, the same read the marketplace
 * preview uses, so the professor sees the questions as a student would.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@SuppressWarnings("PMD.CommentSize")
public class ChallengePreview {
    /** Challenge identity and lifecycle. */
    private final ChallengeRepository challenges;
    /** Current academic version resolution. */
    private final AcademicVersions versions;
    /** Tema 04 authoritative content descriptor. */
    private final GatewayTheoreticalChallengeClient theoretical;

    /** Composes the full preview of a challenge.
     * @param challengeId challenge identity
     * @return challenge detail with its theoretical content when it has any
     */
    public ChallengePreviewResponse preview(UUID challengeId) {
        ChallengeEntity challenge = challenges.findById(challengeId)
                .orElseThrow(() -> new ChallengeNotFoundException(challengeId));
        ChallengeVersionEntity version = versions.current(challenge);
        ChallengeSettingsBody settings = ChallengeViews.settings(version);
        return new ChallengePreviewResponse(challengeId, version.getTitle(), version.getDescription(),
                challenge.getType().name(), version.getDifficulty().name(), challenge.getStatus().name(),
                challenge.getCurrentVersion(), version.getContentReference(), version.getDueDate(),
                version.getApprovalThreshold(), version.getMandatory(), version.getRetries(), settings,
                theoreticalContent(challenge, challengeId));
    }

    private ChallengePreviewResponse.TheoreticalContent theoreticalContent(ChallengeEntity challenge, UUID id) {
        if (challenge.getType() != ChallengeType.THEORETICAL) {
            return null;
        }
        return theoretical.describe(id, challenge.getOrganizationId()).map(ChallengePreview::content).orElse(null);
    }

    private static ChallengePreviewResponse.TheoreticalContent content(TheoreticalContentDescriptorResponse descriptor) {
        List<ChallengePreviewResponse.TheoreticalContent.Question> questions = descriptor.questions() == null
                ? List.of()
                : descriptor.questions().stream()
                        .map(question -> new ChallengePreviewResponse.TheoreticalContent.Question(question.order(),
                                question.points(), question.type(), question.statement(), question.payload()))
                        .toList();
        return new ChallengePreviewResponse.TheoreticalContent(descriptor.contentId(), descriptor.totalPoints(),
                descriptor.correction(), descriptor.gradeScale(), descriptor.quizMode(),
                descriptor.presentationMode(), descriptor.navigation(), descriptor.levelKind(), questions);
    }
}
