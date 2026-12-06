package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.UnsupportedContractVersionException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.support.SessionPropertiesFixture;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContractVersionPolicyTest {

    private final ContractVersionPolicy policy = new ContractVersionPolicy(new AssessmentProperties(
            Duration.ofMinutes(5), "tpi-assessment", "env:X", 10, Duration.ofHours(1),
            new AssessmentProperties.Mock(false, Set.of(), Duration.ofHours(2)),
            SessionPropertiesFixture.defaults()));

    @ParameterizedTest
    @ValueSource(strings = {"1.0", "1.7", " 1.0 "})
    void acceptsTheSupportedMajor(String header) {
        assertThatCode(() -> policy.require(header)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"2.0", "0.9", "1", "1.", "v1.0", "1.0.0", "1.x", "abc"})
    void refusesAnythingElse(String header) {
        assertThatThrownBy(() -> policy.require(header)).isInstanceOf(UnsupportedContractVersionException.class);
    }

    @Test
    void theMessageDoesNotEchoTheHeader() {
        assertThatThrownBy(() -> policy.require("9.9")).hasMessageNotContaining("9.9");
    }
}
