package ar.edu.utn.frc.tup.p4.motor;

import ar.edu.utn.frc.tup.p4.enums.Difficulty;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Complete payload verification shares the Gateway context read and stays best-effort. */
class HttpMotorAuthoringVerifierTest {

    private static final String CHALLENGE_ID = "challenge-1";
    private static final UUID ORGANIZATION_ID = UUID.fromString("00000000-0000-4000-8000-0000000000a1");

    private MotorAuthoringContextPort contexts;
    private HttpMotorAuthoringVerifier verifier;

    @BeforeEach
    void setUp() {
        contexts = mock(MotorAuthoringContextPort.class);
        verifier = new HttpMotorAuthoringVerifier(contexts);
    }

    @Test
    void delegatesToTheAuthenticatedContextReader() {
        when(contexts.fetch(CHALLENGE_ID, ORGANIZATION_ID)).thenReturn(Optional.of(MotorAuthoringContextResponse.builder()
                .title("Add two numbers").difficulty(Difficulty.BASIC).build()));

        assertThatCode(() -> verifier.verify(CHALLENGE_ID, ORGANIZATION_ID, "Add two numbers", Difficulty.BASIC))
                .doesNotThrowAnyException();
        verify(contexts).fetch(CHALLENGE_ID, ORGANIZATION_ID);
    }

    @Test
    void aDiscrepancyNeverAbortsCompletePayloadCreation() {
        when(contexts.fetch(CHALLENGE_ID, ORGANIZATION_ID)).thenReturn(Optional.of(MotorAuthoringContextResponse.builder()
                .title("Another title").difficulty(Difficulty.ADVANCED).build()));

        assertThatCode(() -> verifier.verify(CHALLENGE_ID, ORGANIZATION_ID, "Add two numbers", Difficulty.BASIC))
                .doesNotThrowAnyException();
    }

    @Test
    void anUnavailableContextNeverAbortsCompletePayloadCreation() {
        when(contexts.fetch(CHALLENGE_ID, ORGANIZATION_ID)).thenReturn(Optional.empty());

        assertThatCode(() -> verifier.verify(CHALLENGE_ID, ORGANIZATION_ID, "Add two numbers", Difficulty.BASIC))
                .doesNotThrowAnyException();
    }

    @Test
    void aConfigurationFailureNeverAbortsCompletePayloadCreation() {
        when(contexts.fetch(CHALLENGE_ID, ORGANIZATION_ID)).thenThrow(new IllegalStateException("Unavailable credentials"));

        assertThatCode(() -> verifier.verify(CHALLENGE_ID, ORGANIZATION_ID, "Add two numbers", Difficulty.BASIC))
                .doesNotThrowAnyException();
    }
}
