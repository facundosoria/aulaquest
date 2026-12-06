package ar.edu.utn.frc.tup.p4.challenges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengePreviewResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentDescriptorResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import tools.jackson.databind.node.JsonNodeFactory;

/** Preview composition for teaching roles (#302): engine data plus Tema 04 content. */
@DisplayName("ChallengePreview")
class ChallengePreviewTest {

    private static final UUID CHALLENGE_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID AUTHOR = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private ChallengeRepository challenges;
    private AcademicVersions versions;
    private GatewayTheoreticalChallengeClient theoretical;
    private ChallengePreview preview;

    @BeforeEach
    void setUp() {
        challenges = Mockito.mock(ChallengeRepository.class);
        versions = Mockito.mock(AcademicVersions.class);
        theoretical = Mockito.mock(GatewayTheoreticalChallengeClient.class);
        preview = new ChallengePreview(challenges, versions, theoretical);
    }

    private ChallengeVersionEntity version(ChallengeType type) {
        ChallengeVersionEntity version = new ChallengeVersionEntity();
        version.setId(UUID.randomUUID());
        version.setChallengeId(CHALLENGE_ID);
        version.setVersionNumber(3);
        version.setTitle("Binary search");
        version.setDescription("Implement search over a sorted array");
        version.setDifficulty(ChallengeDifficulty.MEDIUM);
        version.setRetries(2);
        version.setApprovalThreshold(60);
        version.setContentReference(type == ChallengeType.PRACTICAL ? "git:repo" : "t04:content");
        return version;
    }

    private ChallengeEntity challenge(ChallengeType type) {
        ChallengeEntity challenge = new ChallengeEntity();
        challenge.setId(CHALLENGE_ID);
        challenge.setOrganizationId(TestOrganizations.TEST_ORGANIZATION);
        challenge.setAuthorId(AUTHOR);
        challenge.setType(type);
        challenge.setStatus(ChallengeStatus.PUBLISHED);
        challenge.setCurrentVersion(3);
        return challenge;
    }

    @Test
    @DisplayName("a theoretical challenge carries the Tema 04 descriptor with its questions")
    void theoreticalPreviewIncludesTheContentDescriptor() {
        ChallengeVersionEntity version = version(ChallengeType.THEORETICAL);
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(ChallengeType.THEORETICAL)));
        when(versions.current(Mockito.any())).thenReturn(version);
        var question = new TheoreticalContentDescriptorResponse.Question(
                1, BigDecimal.TEN, "SINGLE_CHOICE", "Which complexity?",
                        JsonNodeFactory.instance.objectNode().put("answer", "B"));
        when(theoretical.describe(any(), any())).thenReturn(Optional.of(
                new TheoreticalContentDescriptorResponse(CHALLENGE_ID, UUID.randomUUID(), "rev-7",
                        BigDecimal.valueOf(100), "IMMEDIATE", 100, "STANDARD", "CLASSIC", "FREE", "WALKWAY",
                        List.of(question))));

        ChallengePreviewResponse response = preview.preview(CHALLENGE_ID);

        assertThat(response.challengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(response.title()).isEqualTo("Binary search");
        assertThat(response.description()).isEqualTo("Implement search over a sorted array");
        assertThat(response.type()).isEqualTo("THEORETICAL");
        assertThat(response.difficulty()).isEqualTo("MEDIUM");
        assertThat(response.status()).isEqualTo("PUBLISHED");
        assertThat(response.currentVersion()).isEqualTo(3);
        assertThat(response.retries()).isEqualTo(2);
        assertThat(response.contentReference()).isEqualTo("t04:content");
        assertThat(response.settings()).isNotNull();
        assertThat(response.theoreticalContent()).isNotNull();
        assertThat(response.theoreticalContent().totalPoints()).isEqualByComparingTo(BigDecimal.valueOf(100));
        assertThat(response.theoreticalContent().questions()).hasSize(1);
        assertThat(response.theoreticalContent().questions().getFirst().statement())
                .isEqualTo("Which complexity?");
        verify(theoretical).describe(CHALLENGE_ID, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    @DisplayName("a theoretical challenge without content previews with a null descriptor")
    void theoreticalPreviewWithoutContentHasNoDescriptor() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(ChallengeType.THEORETICAL)));
        when(versions.current(Mockito.any())).thenReturn(version(ChallengeType.THEORETICAL));
        when(theoretical.describe(any(), any())).thenReturn(Optional.empty());

        assertThat(preview.preview(CHALLENGE_ID).theoreticalContent()).isNull();
    }

    @Test
    @DisplayName("a practical challenge never asks Tema 04 for content")
    void practicalPreviewSkipsTheoreticalContent() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(ChallengeType.PRACTICAL)));
        when(versions.current(Mockito.any())).thenReturn(version(ChallengeType.PRACTICAL));

        ChallengePreviewResponse response = preview.preview(CHALLENGE_ID);

        assertThat(response.type()).isEqualTo("PRACTICAL");
        assertThat(response.theoreticalContent()).isNull();
        Mockito.verifyNoInteractions(theoretical);
    }

    @Test
    @DisplayName("an unknown challenge is reported as not found")
    void unknownChallengeIsNotFound() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> preview.preview(CHALLENGE_ID))
                .isInstanceOf(ChallengeNotFoundException.class);
    }

    @Test
    @DisplayName("the preview never exposes a JsonNode beyond the question payload")
    void questionPayloadKeepsTheVisibleStudentData() {
        ChallengeVersionEntity version = version(ChallengeType.THEORETICAL);
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge(ChallengeType.THEORETICAL)));
        when(versions.current(Mockito.any())).thenReturn(version);
        var payload = JsonNodeFactory.instance.objectNode().put("options", "A|B");
        when(theoretical.describe(any(), any())).thenReturn(Optional.of(
                new TheoreticalContentDescriptorResponse(CHALLENGE_ID, UUID.randomUUID(), "rev-1",
                        BigDecimal.TEN, "DEFERRED", 100, "STANDARD", "CLASSIC", "FREE", "WALKWAY",
                        List.of(new TheoreticalContentDescriptorResponse.Question(
                                1, BigDecimal.TEN, "SINGLE_CHOICE", "Pick", payload)))));

        assertThat(preview.preview(CHALLENGE_ID).theoreticalContent().questions().getFirst().payload())
                .isEqualTo(payload);
    }
}
