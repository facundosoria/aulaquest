package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link MinimumSampleProviderImpl}.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for MinimumSampleProviderImpl")
class MinimumSampleProviderImplTest {

    @Mock
    private GlobalParameterService globalParameterService;

    private MinimumSampleProviderImpl provider;

    @BeforeEach
    void setUp() {
        provider = new MinimumSampleProviderImpl(globalParameterService);
    }

    @Test
    @DisplayName("getMinimumSample: valid integer parameter returns configured value")
    void getMinimumSample_validValue_returnsValue() {
        // GIVEN
        final ParameterResponseDto dto = new ParameterResponseDto();
        dto.setValue(10);
        when(globalParameterService.findByKey(MinimumSampleProviderImpl.MINIMUM_SAMPLE_PARAMETER_KEY))
                .thenReturn(dto);

        // WHEN
        final int sample = provider.getMinimumSample();

        // THEN
        assertEquals(10, sample);
    }

    @Test
    @DisplayName("getMinimumSample: valid numeric string parameter returns configured value")
    void getMinimumSample_validNumericString_returnsValue() {
        // GIVEN
        final ParameterResponseDto dto = new ParameterResponseDto();
        dto.setValue("15");
        when(globalParameterService.findByKey(MinimumSampleProviderImpl.MINIMUM_SAMPLE_PARAMETER_KEY))
                .thenReturn(dto);

        // WHEN
        final int sample = provider.getMinimumSample();

        // THEN
        assertEquals(15, sample);
    }

    @Test
    @DisplayName("getMinimumSample: parameter not found returns default 5")
    void getMinimumSample_notFound_returnsDefault() {
        // GIVEN
        when(globalParameterService.findByKey(MinimumSampleProviderImpl.MINIMUM_SAMPLE_PARAMETER_KEY))
                .thenThrow(new ParameterNotFoundException("PAR-18 not found"));

        // WHEN
        final int sample = provider.getMinimumSample();

        // THEN
        assertEquals(MinimumSampleProviderImpl.DEFAULT_MINIMUM_SAMPLE, sample);
    }

    @Test
    @DisplayName("getMinimumSample: non-positive value returns default 5")
    void getMinimumSample_nonPositiveValue_returnsDefault() {
        // GIVEN
        final ParameterResponseDto dto = new ParameterResponseDto();
        dto.setValue(0);
        when(globalParameterService.findByKey(MinimumSampleProviderImpl.MINIMUM_SAMPLE_PARAMETER_KEY))
                .thenReturn(dto);

        // WHEN
        final int sample = provider.getMinimumSample();

        // THEN
        assertEquals(MinimumSampleProviderImpl.DEFAULT_MINIMUM_SAMPLE, sample);
    }

    @Test
    @DisplayName("getMinimumSample: non-number value returns default 5")
    void getMinimumSample_nonNumberValue_returnsDefault() {
        // GIVEN
        final ParameterResponseDto dto = new ParameterResponseDto();
        dto.setValue("not-a-number");
        when(globalParameterService.findByKey(MinimumSampleProviderImpl.MINIMUM_SAMPLE_PARAMETER_KEY))
                .thenReturn(dto);

        // WHEN
        final int sample = provider.getMinimumSample();

        // THEN
        assertEquals(MinimumSampleProviderImpl.DEFAULT_MINIMUM_SAMPLE, sample);
    }

    @Test
    @DisplayName("getMinimumSample: missing parameter row returns default 5")
    void getMinimumSample_nullParameter_returnsDefault() {
        // GIVEN
        when(globalParameterService.findByKey(MinimumSampleProviderImpl.MINIMUM_SAMPLE_PARAMETER_KEY))
                .thenReturn(null);

        // WHEN
        final int sample = provider.getMinimumSample();

        // THEN
        assertEquals(MinimumSampleProviderImpl.DEFAULT_MINIMUM_SAMPLE, sample);
    }

    @Test
    @DisplayName("getMinimumSample: zero numeric string returns default 5")
    void getMinimumSample_zeroNumericString_returnsDefault() {
        // GIVEN
        final ParameterResponseDto dto = new ParameterResponseDto();
        dto.setValue("0");
        when(globalParameterService.findByKey(MinimumSampleProviderImpl.MINIMUM_SAMPLE_PARAMETER_KEY))
                .thenReturn(dto);

        // WHEN
        final int sample = provider.getMinimumSample();

        // THEN
        assertEquals(MinimumSampleProviderImpl.DEFAULT_MINIMUM_SAMPLE, sample);
    }

    @Test
    @DisplayName("getMinimumSample: unexpected runtime exception returns default 5")
    void getMinimumSample_unexpectedException_returnsDefault() {
        // GIVEN
        when(globalParameterService.findByKey(MinimumSampleProviderImpl.MINIMUM_SAMPLE_PARAMETER_KEY))
                .thenThrow(new RuntimeException("Database error"));

        // WHEN
        final int sample = provider.getMinimumSample();

        // THEN
        assertEquals(MinimumSampleProviderImpl.DEFAULT_MINIMUM_SAMPLE, sample);
    }

    @Test
    @DisplayName("getMinimumSample: a numeric string with surrounding whitespace is parsed")
    void getMinimumSample_numericStringWithWhitespace_returnsValue() {
        // GIVEN
        final ParameterResponseDto dto = new ParameterResponseDto();
        dto.setValue("  15  ");
        when(globalParameterService.findByKey(MinimumSampleProviderImpl.MINIMUM_SAMPLE_PARAMETER_KEY))
                .thenReturn(dto);

        // WHEN
        final int sample = provider.getMinimumSample();

        // THEN
        assertEquals(15, sample);
    }

    @Test
    @DisplayName("getMinimumSample: a negative number returns default 5")
    void getMinimumSample_negativeNumber_returnsDefault() {
        // GIVEN
        final ParameterResponseDto dto = new ParameterResponseDto();
        dto.setValue(-3);
        when(globalParameterService.findByKey(MinimumSampleProviderImpl.MINIMUM_SAMPLE_PARAMETER_KEY))
                .thenReturn(dto);

        // WHEN
        final int sample = provider.getMinimumSample();

        // THEN
        assertEquals(MinimumSampleProviderImpl.DEFAULT_MINIMUM_SAMPLE, sample);
    }

    @Test
    @DisplayName("getMinimumSample: a decimal string is not an integer and returns default 5")
    void getMinimumSample_decimalString_returnsDefault() {
        // GIVEN
        final ParameterResponseDto dto = new ParameterResponseDto();
        dto.setValue("5.5");
        when(globalParameterService.findByKey(MinimumSampleProviderImpl.MINIMUM_SAMPLE_PARAMETER_KEY))
                .thenReturn(dto);

        // WHEN
        final int sample = provider.getMinimumSample();

        // THEN
        assertEquals(MinimumSampleProviderImpl.DEFAULT_MINIMUM_SAMPLE, sample);
    }

    @Test
    @DisplayName("getMinimumSample(organization): the override of that organization is the minimum")
    void getMinimumSample_forOrganization_returnsTheValueOfThatOrganization() {
        // GIVEN an organization whose PAR-18 is higher than the platform default
        final UUID organizationId = UUID.fromString("22222222-2222-4222-8222-222222222222");
        final ParameterResponseDto dto = new ParameterResponseDto();
        dto.setValue(10);
        when(globalParameterService.findByKeyForOrganization(
                MinimumSampleProviderImpl.MINIMUM_SAMPLE_PARAMETER_KEY, organizationId)).thenReturn(dto);

        // WHEN
        final int sample = provider.getMinimumSample(organizationId);

        // THEN: the value does not come from the request, which a job does not have
        assertEquals(10, sample);
        verify(globalParameterService, never()).findByKey(MinimumSampleProviderImpl.MINIMUM_SAMPLE_PARAMETER_KEY);
    }

    @Test
    @DisplayName("getMinimumSample(organization): a failed read returns default 5, like the one of the request")
    void getMinimumSample_forOrganizationWithFailedRead_returnsDefault() {
        // GIVEN
        final UUID organizationId = UUID.fromString("22222222-2222-4222-8222-222222222222");
        when(globalParameterService.findByKeyForOrganization(
                MinimumSampleProviderImpl.MINIMUM_SAMPLE_PARAMETER_KEY, organizationId))
                .thenThrow(new RuntimeException("Database error"));

        // WHEN
        final int sample = provider.getMinimumSample(organizationId);

        // THEN
        assertEquals(MinimumSampleProviderImpl.DEFAULT_MINIMUM_SAMPLE, sample);
    }

    @Test
    @DisplayName("getMinimumSample: an empty string returns default 5")
    void getMinimumSample_emptyString_returnsDefault() {
        // GIVEN
        final ParameterResponseDto dto = new ParameterResponseDto();
        dto.setValue("");
        when(globalParameterService.findByKey(MinimumSampleProviderImpl.MINIMUM_SAMPLE_PARAMETER_KEY))
                .thenReturn(dto);

        // WHEN
        final int sample = provider.getMinimumSample();

        // THEN
        assertEquals(MinimumSampleProviderImpl.DEFAULT_MINIMUM_SAMPLE, sample);
    }
}
