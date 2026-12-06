package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.WebStackProperties;

import java.util.Optional;

/** Test fixture: a {@link ComponentStackDispatch} over a tiny contract with a Spring web stack and a console one. */
public final class SpringContractStacks {

    /** Stack id the contract declares as an HTTP service graded with {@code java21-spring}. */
    public static final String SPRING_STACK = "spring-boot";

    /** Stack id the contract declares as a TypeScript frontend graded with Vitest, which runs no service. */
    public static final String TYPESCRIPT_FRONTEND_STACK = "typescript-frontend";

    /** Stack id the contract declares as a console run graded with {@code java21-junit}. */
    public static final String CONSOLE_STACK = "java-console";

    private SpringContractStacks() {
    }

    /**
     * Builds the decision over the fixture contract.
     * @param dispatchComponentStacks value of {@code app.fullstack.dispatch-component-stacks}
     * @return the decision
     */
    public static ComponentStackDispatch dispatch(boolean dispatchComponentStacks) {
        return dispatch(dispatchComponentStacks, DeclaredComponentsReader.none());
    }

    /**
     * Builds the decision over the fixture contract with a reader of the declared components.
     * @param dispatchComponentStacks value of {@code app.fullstack.dispatch-component-stacks}
     * @param declared reads the evaluation at a tests commit
     * @return the decision
     */
    public static ComponentStackDispatch dispatch(boolean dispatchComponentStacks, DeclaredComponentsReader declared) {
        WebStackProperties properties = new WebStackProperties();
        properties.setDispatchComponentStacks(dispatchComponentStacks);
        return new ComponentStackDispatch(properties, id -> switch (id) {
            case SPRING_STACK -> Optional.of(new WebStackContract.Stack(SPRING_STACK, "java", "spring_boot", "none",
                    "HTTP_SERVICE", ".", 8080, null, null, null, null, "java21-spring", "PLANNED"));
            case CONSOLE_STACK -> Optional.of(new WebStackContract.Stack(CONSOLE_STACK, "java", "none", "none",
                    "CONSOLE", null, null, null, null, null, null, "java21-junit", "LEGACY"));
            case "javascript-frontend", TYPESCRIPT_FRONTEND_STACK -> Optional.of(new WebStackContract.Stack(id,
                    "javascript-frontend".equals(id) ? "javascript" : "typescript", "none",
                    "none", "BROWSER_DEV_SERVER", null, null, null, null, null, null, "node22-vitest", "PLANNED"));
            case "aspnet-core-efcore-sqlite" -> Optional.of(new WebStackContract.Stack(id, "csharp", "aspnet_core",
                    "efcore_sqlite", "HTTP_SERVICE", ".", 8080, null, null, null, null, "dotnet10-mstest",
                    "PLANNED"));
            default -> Optional.empty();
        }, declared);
    }
}
