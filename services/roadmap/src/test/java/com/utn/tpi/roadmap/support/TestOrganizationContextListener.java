package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import org.springframework.core.Ordered;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.TestExecutionListener;

/**
 * Binds {@link TestOrganization#ID} around every test that runs inside a Spring application context.
 *
 * <p>The service has no built-in organization, so a Hibernate session opened without one is rejected.
 * Real requests, events and jobs bind the organization they carry; this listener plays that role for
 * tests that call services or repositories directly. Tests that need another answer open their own
 * scope, which restores this one when closed.</p>
 */
public final class TestOrganizationContextListener implements TestExecutionListener, Ordered {

    private static final String SCOPE = TestOrganizationContextListener.class.getName() + ".scope";

    @Override
    public void beforeTestMethod(TestContext testContext) {
        if (testContext.hasApplicationContext() && OrganizationContext.current().isEmpty()) {
            testContext.setAttribute(SCOPE, OrganizationContext.open(TestOrganization.ID));
        }
    }

    @Override
    public void afterTestMethod(TestContext testContext) {
        Object scope = testContext.removeAttribute(SCOPE);
        if (scope instanceof OrganizationContext.Scope bound) {
            bound.close();
        }
    }

    @Override
    public int getOrder() {
        // After dependency injection loads the context and before the transactional listener opens the
        // test transaction, which already needs the organization to open its Hibernate session.
        return 3000;
    }
}
