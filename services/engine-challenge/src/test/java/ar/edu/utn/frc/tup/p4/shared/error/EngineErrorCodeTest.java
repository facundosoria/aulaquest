package ar.edu.utn.frc.tup.p4.shared.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

/** Verifies the catalog of the platform common error contract (issue #270). */
class EngineErrorCodeTest {

    /** Codes shared by every platform service, without a domain prefix. */
    private static final Set<String> GENERIC_CODES = Set.of("BAD_REQUEST", "VALIDATION_ERROR", "UNAUTHENTICATED",
            "FORBIDDEN", "NOT_FOUND", "ROUTE_NOT_FOUND", "METHOD_NOT_ALLOWED", "NOT_ACCEPTABLE", "CONFLICT",
            "UNSUPPORTED_MEDIA_TYPE", "INTERNAL_ERROR", "BAD_GATEWAY", "SERVICE_UNAVAILABLE",
            "VALIDATION_REQUIRED", "VALIDATION_TOO_SHORT", "VALIDATION_TOO_LONG", "VALIDATION_OUT_OF_RANGE",
            "VALIDATION_INVALID_FORMAT", "VALIDATION_INVALID_VALUE");

    /** Field codes used inside errors[], shared by every platform service. */
    private static final Set<String> FIELD_CODES = Set.of("VALIDATION_REQUIRED", "VALIDATION_TOO_SHORT",
            "VALIDATION_TOO_LONG", "VALIDATION_OUT_OF_RANGE", "VALIDATION_INVALID_FORMAT",
            "VALIDATION_INVALID_VALUE");

    @Test
    void everyCodeIsScreamingSnakeCase() {
        assertThat(EngineErrorCode.values())
                .allSatisfy(code -> assertThat(code.name()).matches("[A-Z][A-Z0-9]*(_[A-Z0-9]+)*"));
    }

    @Test
    void everyNonGenericCodeCarriesItsOwnerPrefix() {
        List<String> business = Arrays.stream(EngineErrorCode.values())
                .map(Enum::name)
                .filter(name -> !GENERIC_CODES.contains(name))
                .toList();

        assertThat(business).isNotEmpty().allSatisfy(name -> assertThat(name)
                .matches("(ENGINE|PRACTICAL)_[A-Z0-9_]+|CHALLENGE_NOT_AVAILABLE_FOR_STUDENT"));
    }

    @Test
    void theAudienceRefusalOfTema04KeepsItsWireValue() {
        // Issue #579: the front words the refusal by the code Tema 04 gave it.
        assertThat(EngineErrorCode.forBusiness("CHALLENGE_NOT_AVAILABLE_FOR_STUDENT", HttpStatus.FORBIDDEN))
                .isEqualTo(EngineErrorCode.CHALLENGE_NOT_AVAILABLE_FOR_STUDENT);
    }

    @Test
    void theGenericCodesAreExactlyTheSharedOnes() {
        Set<String> generic = Arrays.stream(EngineErrorCode.values())
                .map(Enum::name)
                .filter(name -> !name.startsWith("ENGINE_") && !name.startsWith("PRACTICAL_"))
                // The Tema 04 audience refusal is a provider code passed through, not a generic one.
                .filter(name -> !"CHALLENGE_NOT_AVAILABLE_FOR_STUDENT".equals(name))
                .collect(Collectors.toSet());

        assertThat(generic).isEqualTo(GENERIC_CODES);
    }

    @ParameterizedTest
    @CsvSource({
        "BAD_REQUEST, BAD_REQUEST",
        "UNAUTHORIZED, UNAUTHENTICATED",
        "FORBIDDEN, FORBIDDEN",
        "NOT_FOUND, NOT_FOUND",
        "METHOD_NOT_ALLOWED, METHOD_NOT_ALLOWED",
        "NOT_ACCEPTABLE, NOT_ACCEPTABLE",
        "CONFLICT, CONFLICT",
        "UNSUPPORTED_MEDIA_TYPE, UNSUPPORTED_MEDIA_TYPE",
        "BAD_GATEWAY, BAD_GATEWAY",
        "SERVICE_UNAVAILABLE, SERVICE_UNAVAILABLE",
        "INTERNAL_SERVER_ERROR, INTERNAL_ERROR"
    })
    void eachStatusHasItsGenericCode(HttpStatus status, EngineErrorCode expected) {
        assertThat(EngineErrorCode.forStatus(status)).isEqualTo(expected);
    }

    @ParameterizedTest
    @EnumSource(value = HttpStatus.class, names = {"GATEWAY_TIMEOUT", "TOO_MANY_REQUESTS", "GONE", "I_AM_A_TEAPOT"})
    void aStatusWithoutItsOwnCodeIsAnInternalError(HttpStatus status) {
        assertThat(EngineErrorCode.forStatus(status)).isEqualTo(EngineErrorCode.INTERNAL_ERROR);
    }

    @ParameterizedTest
    @CsvSource({
        "ATTEMPTS_EXHAUSTED, CONFLICT, ENGINE_ATTEMPTS_EXHAUSTED",
        "ATTEMPT_NOT_FOUND, NOT_FOUND, ENGINE_ATTEMPT_NOT_FOUND",
        "ATTEMPT_OWNERSHIP_FORBIDDEN, FORBIDDEN, ENGINE_ATTEMPT_OWNERSHIP_FORBIDDEN",
        "CHALLENGE_WRITE_CONTENTION, SERVICE_UNAVAILABLE, ENGINE_CHALLENGE_WRITE_CONTENTION",
        "ARCHIVE_READINESS_UNAVAILABLE, SERVICE_UNAVAILABLE, ENGINE_ARCHIVE_READINESS_UNAVAILABLE",
        "THEORETICAL_COPY_REJECTED, BAD_GATEWAY, ENGINE_THEORETICAL_COPY_REJECTED",
        "PRACTICAL_WORKSPACE_FAILED, SERVICE_UNAVAILABLE, ENGINE_PRACTICAL_WORKSPACE_FAILED",
        "CHALLENGE_NOT_OPEN_YET, CONFLICT, ENGINE_CHALLENGE_NOT_OPEN_YET"
    })
    void aKnownBusinessCodeGainsTheEnginePrefix(String businessCode, HttpStatus status, EngineErrorCode expected) {
        assertThat(EngineErrorCode.forBusiness(businessCode, status)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
        "SOMETHING_NEW, CONFLICT, CONFLICT",
        "SOMETHING_NEW, NOT_FOUND, NOT_FOUND",
        "SOMETHING_NEW, FORBIDDEN, FORBIDDEN"
    })
    void anUnknownBusinessCodeFallsBackToTheGenericCodeOfItsStatus(
            String businessCode, HttpStatus status, EngineErrorCode expected) {
        assertThat(EngineErrorCode.forBusiness(businessCode, status)).isEqualTo(expected);
    }

    @Test
    void aGenericCodeIsNeverReachedThroughTheEnginePrefix() {
        // "ENGINE_" + "CONFLICT" does not exist, so a business code named like a generic one stays generic.
        assertThat(EngineErrorCode.forBusiness("CONFLICT", HttpStatus.CONFLICT)).isEqualTo(EngineErrorCode.CONFLICT);
    }

    @ParameterizedTest
    @CsvSource({
        "ACCOUNTING_RESERVATION_UNAVAILABLE, accounting",
        "ACCOUNTING_RESERVATION_INVALID, accounting",
        "ROADMAP_UNAVAILABLE, roadmap",
        "THEORETICAL_ATTEMPT_UNAVAILABLE, theoretical",
        "THEORETICAL_ATTEMPT_INVALID_RESPONSE, theoretical",
        "THEORETICAL_COPY_UNAVAILABLE, theoretical",
        "THEORETICAL_COPY_INVALID_RESPONSE, theoretical",
        "PRACTICAL_ATTEMPT_UNAVAILABLE, practical",
        "PRACTICAL_ATTEMPT_INVALID_RESPONSE, practical",
        "PRACTICAL_CONTENT_UNAVAILABLE, practical"
    })
    void aDependencyFailureNamesItsDependency(String businessCode, String dependency) {
        assertThat(EngineErrorCode.dependencyOf(businessCode)).contains(dependency);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ATTEMPTS_EXHAUSTED", "CHALLENGE_WRITE_CONTENTION", "ARCHIVE_READINESS_UNAVAILABLE",
        "THEORETICAL_COPY_REJECTED", "UNKNOWN"})
    void aFailureOfTheEngineItselfNamesNoDependency(String businessCode) {
        assertThat(EngineErrorCode.dependencyOf(businessCode)).isEmpty();
    }

    @Test
    void theFieldCodesAreTheSharedValidationOnes() {
        Set<String> fieldCodes = Arrays.stream(EngineErrorCode.values())
                .map(Enum::name)
                .filter(name -> name.startsWith("VALIDATION_") && !"VALIDATION_ERROR".equals(name))
                .collect(Collectors.toSet());

        assertThat(fieldCodes).isEqualTo(FIELD_CODES);
    }

    @Test
    void noStatusMapsToAFieldCode() {
        for (HttpStatus status : HttpStatus.values()) {
            assertThat(FIELD_CODES).doesNotContain(EngineErrorCode.forStatus(status).name());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"ENGINE_SCORE_ABOVE_MAXIMUM", "ENGINE_PRACTICAL_CONTENT_UNCONFIRMED",
        "ENGINE_CHALLENGE_ARCHIVED", "ENGINE_CHALLENGE_STALE_VERSION", "ENGINE_CHALLENGE_NOT_OWNER",
        "ENGINE_COURSE_ACCESS_DENIED"})
    void theCodesTheIssueAsksForAreInTheCatalog(String code) {
        assertThat(Arrays.stream(EngineErrorCode.values()).map(Enum::name)).contains(code);
    }

    @Test
    void aDependencyFailureHasNoEngineCodeOfItsOwn() {
        for (String dependencyCode : List.of("ACCOUNTING_RESERVATION_UNAVAILABLE", "ROADMAP_UNAVAILABLE",
                "THEORETICAL_COPY_INVALID_RESPONSE", "PRACTICAL_CONTENT_UNAVAILABLE")) {
            assertThat(Arrays.stream(EngineErrorCode.values()).map(Enum::name))
                    .doesNotContain("ENGINE_" + dependencyCode);
        }
    }
}
