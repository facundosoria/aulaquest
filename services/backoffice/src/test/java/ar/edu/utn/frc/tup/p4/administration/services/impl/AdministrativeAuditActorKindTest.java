package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Verifies the call-site identity policy independently of audit persistence. */
@Tag("unit")
@DisplayName("Administrative audit actor classification")
class AdministrativeAuditActorKindTest {

    /** Prevents trusted request state from leaking to another test. */
    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    /** Covers legacy identity markers without an HTTP request.
     * @param actorId legacy actor identifier
     * @param expected expected audit origin
     */
    @ParameterizedTest
    @CsvSource(value = {"NULL,SYSTEM", "'',SYSTEM", "'   ',SYSTEM", "SYSTEM,SYSTEM",
            "SYSTEM_SEED,SYSTEM", "' SYSTEM_JOB_1 ',SYSTEM", "SYSTEMATIC,PERSON", "admin-1,PERSON"},
            nullValues = "NULL")
    @DisplayName("Background actions classify blank and legacy system identities correctly")
    void resolve_withoutRequest_classifiesLegacyActor(String actorId, AuditActorKind expected) {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        // WHEN
        AuditActorKind actual = AdministrativeAuditActorKind.resolve(actorId);
        // THEN
        assertEquals(expected, actual);
    }

    /** Covers a request without an explicit service principal. */
    @Test
    @DisplayName("An HTTP request without a service header keeps the actor-based classification")
    void resolve_missingPrincipalType_classifiesPerson() {
        // GIVEN
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        // WHEN
        AuditActorKind actual = AdministrativeAuditActorKind.resolve("admin-1");
        // THEN
        assertEquals(AuditActorKind.PERSON, actual);
    }

    /** Covers explicit service principals, including legacy system names.
     * @param actorId identifier supplied by the service principal
     */
    @ParameterizedTest
    @CsvSource({"service-1", "SYSTEM_JOB"})
    @DisplayName("An explicit service principal takes precedence over legacy identity markers")
    void resolve_serviceRequest_classifiesService(String actorId) {
        // GIVEN
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "SERVICE");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        // WHEN
        AuditActorKind actual = AdministrativeAuditActorKind.resolve(actorId);
        // THEN
        assertEquals(AuditActorKind.SERVICE, actual);
    }
}
