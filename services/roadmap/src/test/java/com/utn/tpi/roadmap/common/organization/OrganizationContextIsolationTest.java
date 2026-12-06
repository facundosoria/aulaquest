package com.utn.tpi.roadmap.common.organization;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.common.web.RoadmapAuthzErrorResponder;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Tenant context must not leak across nested operations, failures, or reused request threads. */
class OrganizationContextIsolationTest {

    private static final UUID OUTER = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private static final UUID INNER = UUID.fromString("33333333-3333-4333-8333-333333333333");

    @AfterEach
    void contextRemainsUnbound() {
        assertThat(OrganizationContext.current()).isEmpty();
    }

    @Test
    void runnableFailureRestoresTheOuterOrganization() {
        IllegalStateException failure = new IllegalStateException("operation failed");
        Runnable operation = () -> {
            assertThat(OrganizationContext.requireCurrent()).isEqualTo(INNER);
            throw failure;
        };

        OrganizationContext.withOrganization(OUTER, () -> {
            assertThatThrownBy(() -> OrganizationContext.withOrganization(INNER, operation)).isSameAs(failure);
            assertThat(OrganizationContext.requireCurrent()).isEqualTo(OUTER);
        });
    }

    @Test
    void supplierFailureDoesNotLeaveAnOrganizationBound() {
        IllegalStateException failure = new IllegalStateException("read failed");
        Supplier<String> operation = () -> {
            assertThat(OrganizationContext.requireCurrent()).isEqualTo(INNER);
            throw failure;
        };

        assertThatThrownBy(() -> OrganizationContext.withOrganization(INNER, operation)).isSameAs(failure);
        assertThat(OrganizationContext.current()).isEmpty();
    }

    @Test
    void nestedSupplierReturnsItsValueAndRestoresTheOuterOrganization() {
        OrganizationContext.withOrganization(OUTER, () -> {
            Supplier<UUID> readCurrent = OrganizationContext::requireCurrent;
            UUID observed = OrganizationContext.withOrganization(INNER, readCurrent);
            assertThat(observed).isEqualTo(INNER);
            assertThat(OrganizationContext.requireCurrent()).isEqualTo(OUTER);
        });
    }

    @Test
    void requestFailureRestoresAnExistingOrganization() {
        OrganizationContextFilter filter = filter();
        ServletException failure = new ServletException("request failed");

        OrganizationContext.withOrganization(OUTER, () -> {
            assertThatThrownBy(() -> filter.doFilter(request(INNER), new MockHttpServletResponse(), (req, res) -> {
                assertThat(OrganizationContext.requireCurrent()).isEqualTo(INNER);
                throw failure;
            })).isSameAs(failure);
            assertThat(OrganizationContext.requireCurrent()).isEqualTo(OUTER);
        });
    }

    @Test
    void successiveRequestsOnOneThreadDoNotReuseThePreviousOrganization() throws Exception {
        OrganizationContextFilter filter = filter();
        AtomicReference<UUID> observed = new AtomicReference<>();
        filter.doFilter(request(OUTER), new MockHttpServletResponse(),
                (req, res) -> observed.set(OrganizationContext.requireCurrent()));
        assertThat(observed).hasValue(OUTER);
        assertThat(OrganizationContext.current()).isEmpty();

        filter.doFilter(request(INNER), new MockHttpServletResponse(),
                (req, res) -> observed.set(OrganizationContext.requireCurrent()));
        assertThat(observed).hasValue(INNER);
        assertThat(OrganizationContext.current()).isEmpty();
    }

    private static OrganizationContextFilter filter() {
        return new OrganizationContextFilter(new RoadmapAuthzErrorResponder(), new ObjectMapper());
    }

    private static MockHttpServletRequest request(UUID organization) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/roadmap/courses");
        request.addHeader("X-Principal-Type", "user");
        request.addHeader("X-Organization-Id", organization.toString());
        return request;
    }
}
