package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.models.AttemptResultStatus;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.services.StudentCorrectionPolicy.StudentCorrection;
import ar.edu.utn.frc.tup.p4.services.StudentCorrectionReleasePort.CorrectionRelease;
import ar.edu.utn.frc.tup.p4.services.StudentCorrectionReleasePort.Decision;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU74 - La regla de la correccion del alumno, sin el cliente real del Motor: lo que la regla misma garantiza aunque
 * otra implementacion del puerto responda mal.
 */
class StudentCorrectionPolicyTest {

    private static final UUID CHALLENGE = UUID.fromString("8f14e45f-ceea-467a-9a36-dedd4b3b7e11");
    private static final UUID CONTENT = UUID.fromString("c0ffee00-0000-4000-8000-000000000001");
    private static final UUID ATTEMPT = UUID.fromString("a7e3b1c2-0000-4000-8000-000000000002");

    private final StudentCorrectionReleasePort releases = mock(StudentCorrectionReleasePort.class);
    private final ContentRepository contents = mock(ContentRepository.class);
    private final InlineReadOnlyTransactions reads = new InlineReadOnlyTransactions();
    private StudentCorrectionPolicy policy;

    @BeforeEach
    void setUp() {
        policy = new StudentCorrectionPolicy(releases, contents, reads);
    }

    @Test
    @DisplayName("NEVER nunca libera la correccion ni muestra las respuestas, aunque el Motor diga visible")
    void neverWinsOverAVisibleDecision() {
        when(releases.decision(any(), any(), any())).thenReturn(new Decision(CorrectionRelease.NEVER, true));

        final StudentCorrection correction = policy.decide(AttemptResultStatus.GRADED, TestOrganizations.PRIMARY,
                CHALLENGE, ATTEMPT);

        assertThat(correction.correctionVisible()).isFalse();
        assertThat(correction.submittedAnswersVisible()).isFalse();
        assertThat(correction.release()).isEqualTo(CorrectionRelease.NEVER);
    }

    @Test
    @DisplayName("Sin respuesta del Motor no se sabe si es NEVER: no hay correccion ni respuestas")
    void anUnknownReleaseShowsOnlyTheGrade() {
        when(releases.decision(any(), any(), any())).thenReturn(Decision.WITHHELD);

        final StudentCorrection correction = policy.decide(AttemptResultStatus.GRADED, TestOrganizations.PRIMARY,
                CHALLENGE, ATTEMPT);

        assertThat(correction.correctionVisible()).isFalse();
        assertThat(correction.submittedAnswersVisible()).isFalse();
        assertThat(correction.release()).isNull();
    }

    @ParameterizedTest
    @EnumSource(value = CorrectionRelease.class, names = {"ON_PASS", "AFTER_NODE_CLOSE"})
    @DisplayName("Retenida con una liberacion conocida que no es NEVER: el alumno ve sus respuestas, sin correccion")
    void aWithheldCorrectionKeepsTheAnswers(final CorrectionRelease release) {
        when(releases.decision(any(), any(), any())).thenReturn(new Decision(release, false));

        final StudentCorrection correction = policy.decide(AttemptResultStatus.GRADED, TestOrganizations.PRIMARY,
                CHALLENGE, ATTEMPT);

        assertThat(correction.correctionVisible()).isFalse();
        assertThat(correction.submittedAnswersVisible()).isTrue();
    }

    @Test
    @DisplayName("Sin nota final la correccion no se libera aunque el Motor diga visible")
    void noFinalGradeNoCorrection() {
        when(releases.decision(any(), any(), any())).thenReturn(new Decision(CorrectionRelease.ON_PASS, true));

        final StudentCorrection correction = policy.decide(AttemptResultStatus.UNDER_REVIEW,
                TestOrganizations.PRIMARY, CHALLENGE, ATTEMPT);

        assertThat(correction.correctionVisible()).isFalse();
        assertThat(correction.submittedAnswersVisible()).isTrue();
    }

    @Test
    @DisplayName("Los puntajes de result y submit no le preguntan al Motor sin nota final")
    void resultItemsDoNotAskTheEngineWithoutAFinalGrade() {
        assertThat(policy.correctionVisibleForContent(AttemptResultStatus.UNDER_REVIEW, CONTENT, ATTEMPT)).isFalse();
        assertThat(policy.correctionVisibleForContent(AttemptResultStatus.NO_ANSWERS, CONTENT, ATTEMPT)).isFalse();

        verifyNoInteractions(releases, contents);
    }

    @Test
    @DisplayName("Un contenido sin desafio del Motor oculta la correccion de result y submit sin preguntar")
    void aContentWithoutChallengeWithholdsWithoutAsking() {
        final ContentEntity content = new ContentEntity();
        content.setOrganizationId(TestOrganizations.PRIMARY);
        when(contents.findById(CONTENT)).thenReturn(Optional.of(content));

        assertThat(policy.correctionVisibleForContent(AttemptResultStatus.GRADED, CONTENT, ATTEMPT)).isFalse();

        verifyNoInteractions(releases);
    }

    @Test
    @DisplayName("Un intento retenido se libera en la lectura siguiente, sin guardar la decision")
    void aWithheldCorrectionIsReleasedOnTheNextRead() {
        final ContentEntity content = new ContentEntity();
        content.setOrganizationId(TestOrganizations.PRIMARY);
        content.setChallengeId(CHALLENGE);
        when(contents.findById(CONTENT)).thenReturn(Optional.of(content));
        when(releases.decision(TestOrganizations.PRIMARY, CHALLENGE, ATTEMPT))
                .thenReturn(new Decision(CorrectionRelease.ON_PASS, false))
                .thenReturn(new Decision(CorrectionRelease.ON_PASS, true));

        assertThat(policy.correctionVisibleForContent(AttemptResultStatus.GRADED, CONTENT, ATTEMPT)).isFalse();
        assertThat(policy.correctionVisibleForContent(AttemptResultStatus.GRADED, CONTENT, ATTEMPT)).isTrue();
    }
}
