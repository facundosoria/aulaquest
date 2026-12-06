package ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * How the request to run a report is read from a body. Spring MVC reads bodies
 * with Jackson 3, which would build the object with the all-args constructor
 * and fail on the omitted primitives: a client that left out page or size got
 * a 400 although both have a documented default. The no-args constructor is
 * the creator (see ReportTemplateDtoJsonTest).
 */
@Tag("unit")
class ReportRunRequestDtoJsonTest {

    private static final String INLINE_WITHOUT_PAGING = """
            {"config": {"metrics": ["APPROVAL_RATE"]}}""";

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    @DisplayName("A body without page nor size is read with the documented defaults instead of failing")
    void readValue_bodyWithoutPaging_usesTheDefaults() {
        // GIVEN: an inline run that leaves the paging out

        // WHEN
        ReportRunRequestDto request = mapper.readValue(INLINE_WITHOUT_PAGING, ReportRunRequestDto.class);

        // THEN
        assertEquals(0, request.getPage());
        assertEquals(ReportRunRequestDto.DEFAULT_PAGE_SIZE, request.getSize());
        assertNull(request.getTemplateId());
        assertNotNull(request.getConfig());
    }

    @Test
    @DisplayName("A template run without paging is read too, with no inline config")
    void readValue_templateRunWithoutPaging_usesTheDefaults() {
        // GIVEN: a run by template id only
        String body = """
                {"template_id": 7}""";

        // WHEN
        ReportRunRequestDto request = mapper.readValue(body, ReportRunRequestDto.class);

        // THEN
        assertEquals(7L, request.getTemplateId());
        assertNull(request.getConfig());
        assertEquals(0, request.getPage());
        assertEquals(ReportRunRequestDto.DEFAULT_PAGE_SIZE, request.getSize());
    }

    @Test
    @DisplayName("The paging the client sends is kept")
    void readValue_bodyWithPaging_keepsIt() {
        // GIVEN: a run that asks for the third page of ten rows
        String body = """
                {"config": {"metrics": ["APPROVAL_RATE"]}, "page": 2, "size": 10}""";

        // WHEN
        ReportRunRequestDto request = mapper.readValue(body, ReportRunRequestDto.class);

        // THEN
        assertEquals(2, request.getPage());
        assertEquals(10, request.getSize());
    }
}
