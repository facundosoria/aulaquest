package ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
class ReportRunRequestDtoValidationTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    @BeforeAll
    static void createValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        validatorFactory.close();
    }

    private ReportConfigDto validConfig() {
        return ReportConfigDto.builder()
                .courseId("course-1")
                .metrics(List.of(ReportMetric.APPROVAL_RATE))
                .groupBy(List.of(ReportDimension.WEEK))
                .from(LocalDate.of(2026, 9, 1))
                .to(LocalDate.of(2026, 10, 1))
                .build();
    }

    private ReportRunRequestDto requestWithConfig() {
        return ReportRunRequestDto.builder()
                .config(validConfig())
                .page(0)
                .size(50)
                .build();
    }

    private boolean hasViolationOn(Set<ConstraintViolation<ReportRunRequestDto>> violations, String path) {
        return violations.stream().anyMatch(violation -> violation.getPropertyPath().toString().equals(path));
    }

    @Test
    @DisplayName("A request with only an inline config is valid")
    void validate_onlyConfig_hasNoViolations() {
        // GIVEN
        ReportRunRequestDto request = requestWithConfig();

        // WHEN
        Set<ConstraintViolation<ReportRunRequestDto>> violations = validator.validate(request);

        // THEN
        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("A request with only a template id is valid")
    void validate_onlyTemplateId_hasNoViolations() {
        // GIVEN
        ReportRunRequestDto request = ReportRunRequestDto.builder().templateId(7L).page(0).size(50).build();

        // WHEN
        Set<ConstraintViolation<ReportRunRequestDto>> violations = validator.validate(request);

        // THEN
        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("A request with both a template id and a config is rejected")
    void validate_templateIdAndConfig_hasViolation() {
        // GIVEN
        ReportRunRequestDto request = requestWithConfig();
        request.setTemplateId(7L);

        // WHEN
        Set<ConstraintViolation<ReportRunRequestDto>> violations = validator.validate(request);

        // THEN
        assertTrue(hasViolationOn(violations, "templateXorConfig"));
    }

    @Test
    @DisplayName("A request with neither a template id nor a config is rejected")
    void validate_noTemplateIdNorConfig_hasViolation() {
        // GIVEN
        ReportRunRequestDto request = ReportRunRequestDto.builder().page(0).size(50).build();

        // WHEN
        Set<ConstraintViolation<ReportRunRequestDto>> violations = validator.validate(request);

        // THEN
        assertTrue(hasViolationOn(violations, "templateXorConfig"));
    }

    @Test
    @DisplayName("A negative page is rejected")
    void validate_negativePage_hasViolation() {
        // GIVEN
        ReportRunRequestDto request = requestWithConfig();
        request.setPage(-1);

        // WHEN
        Set<ConstraintViolation<ReportRunRequestDto>> violations = validator.validate(request);

        // THEN
        assertTrue(hasViolationOn(violations, "page"));
    }

    @Test
    @DisplayName("Page 0 is the lowest valid page")
    void validate_pageZero_hasNoViolationOnPage() {
        // GIVEN
        ReportRunRequestDto request = requestWithConfig();
        request.setPage(0);

        // WHEN
        Set<ConstraintViolation<ReportRunRequestDto>> violations = validator.validate(request);

        // THEN
        assertTrue(!hasViolationOn(violations, "page"));
    }

    @Test
    @DisplayName("A page size of 0 is rejected")
    void validate_sizeZero_hasViolation() {
        // GIVEN
        ReportRunRequestDto request = requestWithConfig();
        request.setSize(0);

        // WHEN
        Set<ConstraintViolation<ReportRunRequestDto>> violations = validator.validate(request);

        // THEN
        assertTrue(hasViolationOn(violations, "size"));
    }

    @Test
    @DisplayName("A page size above the maximum is rejected")
    void validate_sizeAboveMaximum_hasViolation() {
        // GIVEN
        ReportRunRequestDto request = requestWithConfig();
        request.setSize(ReportRunRequestDto.MAX_PAGE_SIZE + 1);

        // WHEN
        Set<ConstraintViolation<ReportRunRequestDto>> violations = validator.validate(request);

        // THEN
        assertTrue(hasViolationOn(violations, "size"));
    }

    @Test
    @DisplayName("The smallest and the largest page sizes are accepted")
    void validate_sizeAtTheLimits_hasNoViolationOnSize() {
        // GIVEN
        ReportRunRequestDto smallest = requestWithConfig();
        smallest.setSize(ReportRunRequestDto.MIN_PAGE_SIZE);
        ReportRunRequestDto largest = requestWithConfig();
        largest.setSize(ReportRunRequestDto.MAX_PAGE_SIZE);

        // WHEN
        Set<ConstraintViolation<ReportRunRequestDto>> smallestViolations = validator.validate(smallest);
        Set<ConstraintViolation<ReportRunRequestDto>> largestViolations = validator.validate(largest);

        // THEN
        assertTrue(!hasViolationOn(smallestViolations, "size"));
        assertTrue(!hasViolationOn(largestViolations, "size"));
    }

    @Test
    @DisplayName("A config without metrics is rejected through the nested validation")
    void validate_configWithoutMetrics_hasViolationOnMetrics() {
        // GIVEN
        ReportRunRequestDto request = requestWithConfig();
        request.getConfig().setMetrics(List.of());

        // WHEN
        Set<ConstraintViolation<ReportRunRequestDto>> violations = validator.validate(request);

        // THEN
        assertTrue(hasViolationOn(violations, "config.metrics"));
    }

    @Test
    @DisplayName("A period that ends before it starts is rejected")
    void validate_toBeforeFrom_hasViolation() {
        // GIVEN
        ReportRunRequestDto request = requestWithConfig();
        request.getConfig().setFrom(LocalDate.of(2026, 10, 1));
        request.getConfig().setTo(LocalDate.of(2026, 9, 1));

        // WHEN
        Set<ConstraintViolation<ReportRunRequestDto>> violations = validator.validate(request);

        // THEN
        assertTrue(hasViolationOn(violations, "config.periodOrdered"));
    }

    @Test
    @DisplayName("A one-day period (from equals to) is valid")
    void validate_sameDayPeriod_hasNoViolation() {
        // GIVEN
        ReportRunRequestDto request = requestWithConfig();
        request.getConfig().setFrom(LocalDate.of(2026, 10, 1));
        request.getConfig().setTo(LocalDate.of(2026, 10, 1));

        // WHEN
        Set<ConstraintViolation<ReportRunRequestDto>> violations = validator.validate(request);

        // THEN
        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("A config without period dates is valid, the period is optional")
    void validate_configWithoutPeriod_hasNoViolation() {
        // GIVEN
        ReportRunRequestDto request = requestWithConfig();
        request.getConfig().setFrom(null);
        request.getConfig().setTo(null);

        // WHEN
        Set<ConstraintViolation<ReportRunRequestDto>> violations = validator.validate(request);

        // THEN
        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("A new request defaults to the first page with the default page size")
    void newRequest_withoutValues_usesTheDefaultPaging() {
        // GIVEN / WHEN
        ReportRunRequestDto request = new ReportRunRequestDto();

        // THEN
        assertEquals(0, request.getPage());
        assertEquals(ReportRunRequestDto.DEFAULT_PAGE_SIZE, request.getSize());
    }

    @Test
    @DisplayName("The validation helpers are not part of the JSON of a request nor of a config")
    void serialize_requestAndConfig_hidesTheValidationHelpers() throws Exception {
        // GIVEN
        ObjectMapper mapper = new ObjectMapper();
        ReportRunRequestDto request = ReportRunRequestDto.builder()
                .config(ReportConfigDto.builder().metrics(List.of(ReportMetric.APPROVAL_RATE)).build())
                .build();

        // WHEN
        JsonNode json = mapper.readTree(mapper.writeValueAsString(request));

        // THEN
        assertFalse(json.has("templateXorConfig"));
        assertFalse(json.get("config").has("periodOrdered"));
    }

    @Test
    @DisplayName("A JSON without page nor size keeps the default paging")
    void deserialize_jsonWithoutPaging_usesTheDefaultPaging() throws Exception {
        // GIVEN
        ObjectMapper mapper = new ObjectMapper();

        // WHEN
        ReportRunRequestDto request = mapper.readValue("{\"template_id\": 3}", ReportRunRequestDto.class);

        // THEN
        assertEquals(3L, request.getTemplateId());
        assertEquals(0, request.getPage());
        assertEquals(ReportRunRequestDto.DEFAULT_PAGE_SIZE, request.getSize());
    }
}
