package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import org.mockito.Mockito;
import org.springframework.core.Ordered;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.TestExecutionListener;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;

/**
 * Lets every mocked {@link CohortOwnershipClient} report test cohorts as part of the test organization.
 *
 * <p>Test requests carry the test organization, and the course organization
 * guard asks Courses whether the cohort belongs to it. An unstubbed mock answers {@code false}, so the
 * route turns into {@code 404 roadmap.not-found}. This listener applies the same default as
 * {@code RoadmapTestSupport.allowTestOrganization} before each test; a test that needs another answer
 * stubs it again and wins, because its stubbing runs later.</p>
 */
public final class TestOrganizationOwnershipListener implements TestExecutionListener, Ordered {

    @Override
    public void beforeTestMethod(TestContext testContext) {
        if (!testContext.hasApplicationContext()) {
            return;
        }
        testContext.getApplicationContext().getBeansOfType(CohortOwnershipClient.class).values().stream()
                .filter(TestOrganizationOwnershipListener::isPlainMock)
                .forEach(ownership -> lenient().doReturn(true).when(ownership)
                        .isInOrganization(any(UUID.class), eq(TestOrganization.ID)));
    }

    @Override
    public int getOrder() {
        // After Spring's Mockito reset listener, so the reset does not drop this default.
        return Ordered.LOWEST_PRECEDENCE;
    }

    private static boolean isPlainMock(Object bean) {
        var details = Mockito.mockingDetails(bean);
        return details.isMock() && !details.isSpy();
    }
}
