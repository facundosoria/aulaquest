package ar.edu.utn.frc.tup.p4.common.dtos;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests of {@link PageQueryDto}: bounds of page and size, exact messages
 * and the default resolution helpers.
 */
@Tag("unit")
@DisplayName("PageQueryDto")
class PageQueryDtoTest {

    private static final String PAGE_MIN_MESSAGE = "page must be greater than or equal to 0";

    private static final String PAGE_MAX_MESSAGE = "page must be between 0 and 1000000";

    private static final String SIZE_MESSAGE = "size must be between 1 and 100";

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

    private static PageQueryDto query(Integer page, Integer size) {
        return PageQueryDto.builder().page(page).size(size).build();
    }

    @Test
    @DisplayName("A negative page is invalid with the page message")
    void validate_pageMinusOne_reportsPageMessage() {
        // GIVEN
        PageQueryDto query = query(-1, null);

        // WHEN
        Set<ConstraintViolation<PageQueryDto>> violations = validator.validate(query);

        // THEN
        assertEquals(1, violations.size());
        assertEquals(PAGE_MIN_MESSAGE, violations.iterator().next().getMessage());
    }

    @Test
    @DisplayName("Page 0 and null page are valid")
    void validate_pageZeroAndNull_areValid() {
        // GIVEN / WHEN / THEN
        assertTrue(validator.validate(query(0, null)).isEmpty());
        assertTrue(validator.validate(query(null, null)).isEmpty());
    }

    @ParameterizedTest(name = "size {0} is invalid")
    @ValueSource(ints = {-1, 0, 101})
    @DisplayName("A size outside 1..100 is invalid with the size message")
    void validate_sizeOutOfRange_reportsSizeMessage(int size) {
        // GIVEN
        PageQueryDto query = query(0, size);

        // WHEN
        Set<ConstraintViolation<PageQueryDto>> violations = validator.validate(query);

        // THEN
        assertEquals(1, violations.size());
        assertEquals(SIZE_MESSAGE, violations.iterator().next().getMessage());
    }

    @ParameterizedTest(name = "size {0} is valid")
    @ValueSource(ints = {1, 50, 100})
    @DisplayName("Sizes inside 1..100 are valid including both boundaries")
    void validate_sizeInRange_isValid(int size) {
        // GIVEN
        PageQueryDto query = query(0, size);

        // WHEN
        Set<ConstraintViolation<PageQueryDto>> violations = validator.validate(query);

        // THEN
        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("A null size is valid because the endpoint default applies")
    void validate_nullSize_isValid() {
        // GIVEN
        PageQueryDto query = query(0, null);

        // WHEN
        Set<ConstraintViolation<PageQueryDto>> violations = validator.validate(query);

        // THEN
        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("Page 1000000 is valid, the upper boundary")
    void validate_pageAtMaximum_isValid() {
        // GIVEN
        PageQueryDto query = query(PageQueryDto.MAX_PAGE, 100);

        // WHEN
        Set<ConstraintViolation<PageQueryDto>> violations = validator.validate(query);

        // THEN
        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("Page 1000001 is invalid with the page range message")
    void validate_pageAboveMaximum_reportsPageRangeMessage() {
        // GIVEN
        PageQueryDto query = query(PageQueryDto.MAX_PAGE + 1, 100);

        // WHEN
        Set<ConstraintViolation<PageQueryDto>> violations = validator.validate(query);

        // THEN
        assertEquals(1, violations.size());
        assertEquals(PAGE_MAX_MESSAGE, violations.iterator().next().getMessage());
    }

    @Test
    @DisplayName("A default instance asks for page 0 and no explicit size")
    void noArgsConstructor_defaults_pageZeroAndNullSize() {
        // GIVEN / WHEN
        PageQueryDto query = new PageQueryDto();

        // THEN
        assertEquals(0, query.getPage());
        assertNull(query.getSize());
    }

    @Test
    @DisplayName("resolvedPage returns 0 when the page is null")
    void resolvedPage_nullPage_returnsZero() {
        // GIVEN
        PageQueryDto query = query(null, null);

        // WHEN / THEN
        assertEquals(0, query.resolvedPage());
    }

    @Test
    @DisplayName("resolvedPage returns the explicit page")
    void resolvedPage_explicitPage_returnsIt() {
        // GIVEN
        PageQueryDto query = query(4, null);

        // WHEN / THEN
        assertEquals(4, query.resolvedPage());
    }

    @Test
    @DisplayName("resolvedSize returns the endpoint default when the size is null")
    void resolvedSize_nullSize_returnsDefault() {
        // GIVEN
        PageQueryDto query = query(0, null);

        // WHEN / THEN
        assertEquals(100, query.resolvedSize(100));
        assertEquals(10, query.resolvedSize(10));
    }

    @Test
    @DisplayName("resolvedSize returns the explicit size over the default")
    void resolvedSize_explicitSize_returnsIt() {
        // GIVEN
        PageQueryDto query = query(0, 25);

        // WHEN / THEN
        assertEquals(25, query.resolvedSize(10));
    }
}
