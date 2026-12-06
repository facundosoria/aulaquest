package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/** JUnit extension that binds {@link TestOrganization#ID} around each test of a plain unit test class. */
public final class BoundTestOrganization implements BeforeEachCallback, AfterEachCallback {

    private static final ExtensionContext.Namespace NAMESPACE =
            ExtensionContext.Namespace.create(BoundTestOrganization.class);

    @Override
    public void beforeEach(ExtensionContext context) {
        context.getStore(NAMESPACE).put("scope", OrganizationContext.open(TestOrganization.ID));
    }

    @Override
    public void afterEach(ExtensionContext context) {
        OrganizationContext.Scope scope = context.getStore(NAMESPACE).remove("scope",
                OrganizationContext.Scope.class);
        if (scope != null) {
            scope.close();
        }
    }
}
