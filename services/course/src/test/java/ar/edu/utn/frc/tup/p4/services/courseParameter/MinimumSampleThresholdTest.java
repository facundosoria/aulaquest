package ar.edu.utn.frc.tup.p4.services.courseParameter;

import ar.edu.utn.frc.tup.p4.clients.BackofficeParameterException;
import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

/** Verifies that PAR-18 is read from the owning organization's effective cache value. */
@ExtendWith(MockitoExtension.class)
class MinimumSampleThresholdTest {

    private static final UUID ORGANIZATION_A = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final UUID ORGANIZATION_B = UUID.fromString("00000000-0000-4000-8000-0000000000b2");

    @Mock
    private BackofficeParameterCache parameters;

    private MinimumSampleThreshold threshold() {
        return new MinimumSampleThreshold(parameters);
    }

    private static BackofficeParameterResponse parameter(Object value) {
        BackofficeParameterResponse response = new BackofficeParameterResponse();
        response.setValue(value);
        return response;
    }

    @Test
    void readsTheOrganizationEffectiveThreshold() {
        when(parameters.getEffective(ORGANIZATION_A, "PAR-18")).thenReturn(Optional.of(parameter(5)));

        assertFalse(threshold().isReachedBy(ORGANIZATION_A, 4));
        assertTrue(threshold().isReachedBy(ORGANIZATION_A, 5));
        verify(parameters, times(2)).getEffective(ORGANIZATION_A, "PAR-18");
    }

    @Test
    void doesNotReuseOneOrganizationsThresholdForAnother() {
        when(parameters.getEffective(ORGANIZATION_A, "PAR-18")).thenReturn(Optional.of(parameter(5)));
        when(parameters.getEffective(ORGANIZATION_B, "PAR-18")).thenReturn(Optional.of(parameter(7)));

        assertTrue(threshold().isReachedBy(ORGANIZATION_A, 5));
        assertFalse(threshold().isReachedBy(ORGANIZATION_B, 5));
        verify(parameters).getEffective(ORGANIZATION_A, "PAR-18");
        verify(parameters).getEffective(ORGANIZATION_B, "PAR-18");
    }

    @Test
    void acceptsAnObjectWithOneNumericField() {
        when(parameters.getEffective(ORGANIZATION_A, "PAR-18"))
                .thenReturn(Optional.of(parameter(Map.of("min_responses", 7))));

        assertTrue(threshold().isReachedBy(ORGANIZATION_A, 7));
    }

    @Test
    void hidesAveragesWhenTheOrganizationOrValueIsUnavailable() {
        when(parameters.getEffective(ORGANIZATION_A, "PAR-18")).thenReturn(Optional.of(parameter("cinco")));
        when(parameters.getEffective(ORGANIZATION_B, "PAR-18")).thenThrow(
                new BackofficeParameterException("Backoffice is not available", HttpStatus.SERVICE_UNAVAILABLE));

        assertFalse(threshold().isReachedBy(null, 1));
        assertFalse(threshold().isReachedBy(ORGANIZATION_A, 1));
        assertFalse(threshold().isReachedBy(ORGANIZATION_B, 1));
    }
}
