package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Tag("unit")
@DisplayName("OrganizationContext service assertion Tests")
class OrganizationContextServiceAssertionTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID OTHER_ORGANIZATION_ID = UUID.fromString("20000000-0000-4000-8000-000000000002");

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    private MockHttpServletRequest bindRequest(boolean service) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (service) {
            request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "service");
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        return request;
    }

    private void assertError(Runnable call, HttpStatus status, BackofficeErrorCode code) {
        BackofficeException exception = assertThrows(BackofficeException.class, call::run);
        assertEquals(status, exception.getStatusCode());
        assertEquals(code, exception.getErrorCode());
    }

    @Test
    @DisplayName("requireOrganizationIdOrServiceAssertion returns the header organization of a person")
    void requireOrganizationIdOrServiceAssertion_personWithHeader_returnsHeaderOrganization() {
        // GIVEN
        MockHttpServletRequest request = bindRequest(false);
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString());

        // WHEN
        UUID result = OrganizationContext.requireOrganizationIdOrServiceAssertion();

        // THEN
        assertEquals(ORGANIZATION_ID, result);
    }

    @Test
    @DisplayName("requireOrganizationIdOrServiceAssertion rejects query-only service context")
    void requireOrganizationIdOrServiceAssertion_serviceWithQueryParam_requiresHeader() {
        // GIVEN
        MockHttpServletRequest request = bindRequest(true);
        request.setParameter(OrganizationContext.ORGANIZATION_QUERY_PARAM, ORGANIZATION_ID.toString());

        // WHEN
        assertError(OrganizationContext::requireOrganizationIdOrServiceAssertion, HttpStatus.FORBIDDEN,
                BackofficeErrorCode.ORGANIZATION_REQUIRED);
    }

    @Test
    @DisplayName("requireOrganizationIdOrServiceAssertion accepts a header equal to the asserted organization")
    void requireOrganizationIdOrServiceAssertion_serviceWithMatchingHeader_returnsOrganization() {
        // GIVEN
        MockHttpServletRequest request = bindRequest(true);
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString());
        request.setParameter(OrganizationContext.ORGANIZATION_QUERY_PARAM, ORGANIZATION_ID.toString());

        // WHEN
        UUID result = OrganizationContext.requireOrganizationIdOrServiceAssertion();

        // THEN
        assertEquals(ORGANIZATION_ID, result);
    }

    @Test
    @DisplayName("requireOrganizationIdOrServiceAssertion rejects a service without organization")
    void requireOrganizationIdOrServiceAssertion_serviceWithoutOrganization_isForbidden() {
        // GIVEN
        bindRequest(true);

        // WHEN / THEN
        assertError(OrganizationContext::requireOrganizationIdOrServiceAssertion, HttpStatus.FORBIDDEN,
                BackofficeErrorCode.ORGANIZATION_REQUIRED);
    }

    @Test
    @DisplayName("requireOrganizationIdOrServiceAssertion rejects a blank organization query of a service")
    void requireOrganizationIdOrServiceAssertion_serviceWithBlankQueryParam_isBadRequest() {
        // GIVEN
        MockHttpServletRequest request = bindRequest(true);
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString());
        request.setParameter(OrganizationContext.ORGANIZATION_QUERY_PARAM, "   ");

        // WHEN / THEN
        assertError(OrganizationContext::requireOrganizationIdOrServiceAssertion, HttpStatus.BAD_REQUEST,
                BackofficeErrorCode.VALIDATION_INVALID_FORMAT);
    }

    @Test
    @DisplayName("requireOrganizationIdOrServiceAssertion rejects a repeated query parameter")
    void requireOrganizationIdOrServiceAssertion_serviceWithRepeatedQueryParam_isBadRequest() {
        // GIVEN
        MockHttpServletRequest request = bindRequest(true);
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString());
        request.setParameter(OrganizationContext.ORGANIZATION_QUERY_PARAM,
                ORGANIZATION_ID.toString(), OTHER_ORGANIZATION_ID.toString());

        // WHEN / THEN
        assertError(OrganizationContext::requireOrganizationIdOrServiceAssertion, HttpStatus.BAD_REQUEST,
                BackofficeErrorCode.VALIDATION_INVALID_FORMAT);
    }

    @Test
    @DisplayName("requireOrganizationIdOrServiceAssertion rejects a query that is not a UUID")
    void requireOrganizationIdOrServiceAssertion_serviceWithInvalidUuid_isBadRequest() {
        // GIVEN
        MockHttpServletRequest request = bindRequest(true);
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString());
        request.setParameter(OrganizationContext.ORGANIZATION_QUERY_PARAM, "not-a-uuid");

        // WHEN / THEN
        assertError(OrganizationContext::requireOrganizationIdOrServiceAssertion, HttpStatus.BAD_REQUEST,
                BackofficeErrorCode.VALIDATION_INVALID_FORMAT);
    }

    @Test
    @DisplayName("requireOrganizationIdOrServiceAssertion rejects a query that contradicts the header")
    void requireOrganizationIdOrServiceAssertion_serviceWithContradictingHeader_isForbidden() {
        // GIVEN
        MockHttpServletRequest request = bindRequest(true);
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString());
        request.setParameter(OrganizationContext.ORGANIZATION_QUERY_PARAM, OTHER_ORGANIZATION_ID.toString());

        // WHEN / THEN
        assertError(OrganizationContext::requireOrganizationIdOrServiceAssertion, HttpStatus.FORBIDDEN,
                BackofficeErrorCode.ORGANIZATION_MISMATCH);
    }

    @Test
    @DisplayName("requireOrganizationIdOrServiceAssertion ignores the query of a person")
    void requireOrganizationIdOrServiceAssertion_personWithQueryParamOnly_isForbidden() {
        // GIVEN
        MockHttpServletRequest request = bindRequest(false);
        request.setParameter(OrganizationContext.ORGANIZATION_QUERY_PARAM, ORGANIZATION_ID.toString());

        // WHEN / THEN
        assertError(OrganizationContext::requireOrganizationIdOrServiceAssertion, HttpStatus.FORBIDDEN,
                BackofficeErrorCode.ORGANIZATION_REQUIRED);
    }

    @Test
    @DisplayName("requireOrganizationIdOrServiceAssertion rejects a thread outside any request")
    void requireOrganizationIdOrServiceAssertion_noRequest_isForbidden() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();

        // WHEN / THEN
        assertError(OrganizationContext::requireOrganizationIdOrServiceAssertion, HttpStatus.FORBIDDEN,
                BackofficeErrorCode.ORGANIZATION_REQUIRED);
    }

    @Test
    @DisplayName("currentOrganizationId keeps ignoring the query of a service so platform resources stay open to it")
    void currentOrganizationId_serviceWithQueryParam_staysEmpty() {
        // GIVEN
        MockHttpServletRequest request = bindRequest(true);
        request.setParameter(OrganizationContext.ORGANIZATION_QUERY_PARAM, ORGANIZATION_ID.toString());

        // WHEN
        boolean present = OrganizationContext.currentOrganizationId().isPresent();

        // THEN
        assertEquals(false, present);
    }
}
