package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Tag("unit")
@DisplayName("EmailDomainRules tests")
class EmailDomainRulesTest {

    @Test
    @DisplayName("validate accepts an empty list as unrestricted")
    void validate_emptyList_isAccepted() {
        // GIVEN
        List<String> domains = List.of();

        // WHEN / THEN
        assertDoesNotThrow(() -> EmailDomainRules.validate("PAR-26", domains));
    }

    @Test
    @DisplayName("validate rejects duplicate email domains")
    void validate_duplicateDomain_isRejected() {
        // GIVEN
        List<String> domains = List.of("frc.utn.edu.ar", "frc.utn.edu.ar");

        // WHEN / THEN
        assertThrows(InvalidParameterValueException.class, () -> EmailDomainRules.validate("PAR-26", domains));
    }
}
