package ar.edu.utn.frc.tup.p4.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Organization isolation is always enforced. */
@ConfigurationProperties(prefix = "app.organization")
public final class OrganizationProperties {

    /** Creates the fixed enforcing organization policy. */
    public OrganizationProperties() {
        // Intentionally empty: organization isolation is always enforced.
    }

    /**
     * Compatibility constructor for the removed staged rollout setting.
     * @param ignoredMode ignored; organization isolation is always enforced
     */
    public OrganizationProperties(MultiOrgMode ignoredMode) {
        // Intentionally empty: compatibility only; isolation is always enforced.
    }

    /**
     * Reports that organization checks always decide the response.
     * @return always {@code true}
     */
    public boolean enforced() {
        return true;
    }

    /**
     * Reports that shadow evaluation is not supported.
     * @return always {@code false}
     */
    public boolean shadow() {
        return false;
    }
}
