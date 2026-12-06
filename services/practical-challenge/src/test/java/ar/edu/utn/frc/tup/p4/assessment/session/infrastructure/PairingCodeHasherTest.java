package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingPepperNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.SecretStore;

import ar.edu.utn.frc.tup.p4.support.SessionPropertiesFixture;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class PairingCodeHasherTest {

    private static final AssessmentProperties PROPERTIES = new AssessmentProperties(Duration.ofMinutes(5),
            "tpi-assessment", "env:PEPPER", 10, Duration.ofHours(1),
            new AssessmentProperties.Mock(false, Set.of(), Duration.ofHours(2)),
            SessionPropertiesFixture.defaults());

    private static PairingCodeHasher hasherWith(String pepper) {
        SecretStore store = reference -> Optional.ofNullable(pepper);
        return new PairingCodeHasher(store, PROPERTIES);
    }

    @Test
    void hashesToAHexEncodedHmacSha256() {
        assertThat(hasherWith("pepper").hash("ABCD2345")).matches("[0-9a-f]{64}");
    }

    @Test
    void theSameCodeAndPepperGiveTheSameHash() {
        assertThat(hasherWith("pepper").hash("ABCD2345")).isEqualTo(hasherWith("pepper").hash("ABCD2345"));
    }

    @Test
    void anotherPepperGivesAnotherHash() {
        assertThat(hasherWith("pepper").hash("ABCD2345")).isNotEqualTo(hasherWith("other").hash("ABCD2345"));
    }

    @Test
    void anotherCodeGivesAnotherHash() {
        assertThat(hasherWith("pepper").hash("ABCD2345")).isNotEqualTo(hasherWith("pepper").hash("ABCD2346"));
    }

    @Test
    void theHashNeverContainsTheCode() {
        assertThat(hasherWith("pepper").hash("ABCD2345")).doesNotContainIgnoringCase("ABCD2345");
    }

    @Test
    void refusesToHashWithoutAPepper() {
        assertThatThrownBy(() -> hasherWith(null).hash("ABCD2345"))
                .isInstanceOf(PairingPepperNotConfiguredException.class);
        assertThatThrownBy(() -> hasherWith("  ").hash("ABCD2345"))
                .isInstanceOf(PairingPepperNotConfiguredException.class);
    }

    @Test
    void theMissingPepperMessageDoesNotRevealTheReference() {
        assertThatThrownBy(() -> hasherWith(null).hash("ABCD2345"))
                .hasMessageNotContaining("env:PEPPER");
    }

    @Test
    void aSecretStoreFailureEndsAsTheSameConfigurationErrorAndIsLogged(CapturedOutput output) {
        SecretStore failing = reference -> {
            throw new WorkspaceException("cannot read /secret/path/pepper.txt");
        };
        PairingCodeHasher hasher = new PairingCodeHasher(failing, PROPERTIES);

        assertThatThrownBy(() -> hasher.hash("ABCD2345")).isInstanceOf(PairingPepperNotConfiguredException.class)
                .hasNoCause();
        assertThat(output.getAll()).contains("ERROR").contains("could not be read from the secret store")
                .contains("WorkspaceException").doesNotContain("env:PEPPER").doesNotContain("/secret/path");
    }

    @Test
    void aVaultThatIsNotConfiguredAlsoEndsAsTheConfigurationError() {
        SecretStore vault = reference -> {
            throw new WorkspaceNotConfiguredException("vault is not configured");
        };

        assertThatThrownBy(() -> new PairingCodeHasher(vault, PROPERTIES).hash("ABCD2345"))
                .isInstanceOf(PairingPepperNotConfiguredException.class);
    }

    @Test
    void aMissingPepperIsLoggedWithoutTheReference(CapturedOutput output) {
        assertThatThrownBy(() -> hasherWith(null).hash("ABCD2345"))
                .isInstanceOf(PairingPepperNotConfiguredException.class);

        assertThat(output.getAll()).contains("ERROR").contains("pepper is not configured")
                .doesNotContain("env:PEPPER");
    }
}
