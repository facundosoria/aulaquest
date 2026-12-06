package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Stable error code of every Git transport failure. */
class GitProxyFailureTest {

    @ParameterizedTest
    @EnumSource(GitProxyFailure.class)
    void everyFailureHasACodeAndAnUnchangedSlug(GitProxyFailure failure) {
        assertThat(failure.code()).isNotNull();
        assertThat(failure.slug()).isNotBlank();
    }

    @ParameterizedTest
    @CsvSource({
            "AUTHENTICATION_REQUIRED, UNAUTHENTICATED",
            "SESSION_TOKEN_INVALID, PRACTICAL_SESSION_TOKEN_INVALID",
            "SESSION_REVOKED, PRACTICAL_SESSION_REVOKED",
            "SESSION_EXPIRED, PRACTICAL_SESSION_EXPIRED",
            "DEVICE_PROOF_INVALID, PRACTICAL_DEVICE_PROOF_INVALID",
            "ACCESS_DENIED, FORBIDDEN",
            "SESSION_NOT_ACTIVE, PRACTICAL_SESSION_NOT_ACTIVE",
            "ATTEMPT_NOT_ACTIVE, PRACTICAL_ATTEMPT_NOT_ACTIVE",
            "ENVIRONMENT_NOT_ELIGIBLE, PRACTICAL_ENVIRONMENT_NOT_ELIGIBLE",
            "PATH_NOT_FOUND, ROUTE_NOT_FOUND",
            "BAD_REQUEST, BAD_REQUEST",
            "PACK_TOO_LARGE, PRACTICAL_GIT_PACK_TOO_LARGE",
            "ASSESSMENT_DISABLED, PRACTICAL_ASSESSMENT_DISABLED",
            "EVIDENCE_BACKEND_UNAVAILABLE, PRACTICAL_EVIDENCE_BACKEND_UNAVAILABLE",
            "EVIDENCE_INDETERMINATE, PRACTICAL_EVIDENCE_INDETERMINATE",
            "NOT_CONFIGURED, PRACTICAL_ASSESSMENT_NOT_CONFIGURED",
            "UPSTREAM_ERROR, BAD_GATEWAY"
    })
    void mapsEachFailureToItsCode(GitProxyFailure failure, PracticalErrorCode code) {
        assertThat(failure.code()).isEqualTo(code);
    }

    @Test
    void theTwoFailuresSharingTheDisabledSlugHaveDifferentCodes() {
        assertThat(GitProxyFailure.ASSESSMENT_DISABLED.slug())
                .isEqualTo(GitProxyFailure.EVIDENCE_BACKEND_UNAVAILABLE.slug());
        assertThat(GitProxyFailure.ASSESSMENT_DISABLED.code())
                .isNotEqualTo(GitProxyFailure.EVIDENCE_BACKEND_UNAVAILABLE.code());
    }
}
