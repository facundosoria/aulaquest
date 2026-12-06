package ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * How the DTOs of the saved templates are read from a request body. Spring MVC
 * reads bodies with Jackson 3, which would build an object with the all-args
 * constructor and pass null for every omitted field: a client that leaves out
 * the favorite flag (a primitive boolean) failed with 400, and the empty lists
 * of the configuration came out null. The no-args constructor is the creator.
 */
@Tag("unit")
class ReportTemplateDtoJsonTest {

    private static final String WITHOUT_OPTIONALS = """
            {"name": "Weekly", "course_id": "C-1", "config": {"metrics": ["APPROVAL_RATE"]}}""";

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    @DisplayName("A body that omits the favorite flag is read with false instead of failing")
    void readValue_templateWithoutFavorite_defaultsToFalse() {
        // GIVEN: a body without the favorite flag

        // WHEN
        ReportTemplateDto template = mapper.readValue(WITHOUT_OPTIONALS, ReportTemplateDto.class);

        // THEN
        assertFalse(template.isFavorite());
        assertEquals("Weekly", template.getName());
        assertEquals("C-1", template.getCourseId());
    }

    @Test
    @DisplayName("The optional lists of the configuration are empty, not null, when the body omits them")
    void readValue_configWithoutOptionalLists_usesTheEmptyDefaults() {
        // GIVEN: a body with only the metrics

        // WHEN
        ReportTemplateDto template = mapper.readValue(WITHOUT_OPTIONALS, ReportTemplateDto.class);

        // THEN
        assertTrue(template.getConfig().getGroupBy().isEmpty());
        assertTrue(template.getConfig().getRiskLevels().isEmpty());
        assertEquals(1, template.getConfig().getMetrics().size());
    }

    @Test
    @DisplayName("The period is read as ISO dates")
    void readValue_configWithPeriod_readsTheDates() {
        // GIVEN
        String body = """
                {"metrics": ["APPROVAL_RATE"], "from": "2026-09-01", "to": "2026-09-30"}""";

        // WHEN
        ReportConfigDto config = mapper.readValue(body, ReportConfigDto.class);

        // THEN
        assertEquals(LocalDate.of(2026, 9, 1), config.getFrom());
        assertEquals(LocalDate.of(2026, 9, 30), config.getTo());
    }

    @Test
    @DisplayName("The favorite flag, when sent, is kept")
    void readValue_templateWithFavorite_keepsIt() {
        // GIVEN
        String body = """
                {"name": "Weekly", "favorite": true, "config": {"metrics": ["APPROVAL_RATE"]}}""";

        // WHEN
        ReportTemplateDto template = mapper.readValue(body, ReportTemplateDto.class);

        // THEN
        assertTrue(template.isFavorite());
    }

    @Test
    @DisplayName("A metric outside the allow-list cannot be read")
    void readValue_unknownMetric_isRejected() {
        // GIVEN
        String body = """
                {"name": "Bad", "config": {"metrics": ["NOT_A_METRIC"]}}""";

        // WHEN
        Executable reading = () -> mapper.readValue(body, ReportTemplateDto.class);

        // THEN
        assertThrows(JacksonException.class, reading);
    }
}
