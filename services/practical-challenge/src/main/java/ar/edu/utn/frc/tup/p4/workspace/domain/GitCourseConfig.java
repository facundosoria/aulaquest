package ar.edu.utn.frc.tup.p4.workspace.domain;

/**
 * Per-course Git configuration resolved from course metadata.
 * @param providerType the provider that hosts the course repositories
 * @param organizationOrGroup the organization or group that owns them
 * @param baseUrl the provider API base URL used for that course
 * @param installationId an explicit installation, or null to discover it
 */
public record GitCourseConfig(GitProviderType providerType, String organizationOrGroup, String baseUrl,
        Long installationId) {

    /**
     * Creates a configuration whose installation is discovered by organization.
     * @param providerTypeValue the provider that hosts the course repositories
     * @param organizationOrGroupValue the organization or group that owns them
     * @param baseUrlValue the provider API base URL used for that course
     */
    public GitCourseConfig(GitProviderType providerTypeValue, String organizationOrGroupValue, String baseUrlValue) {
        this(providerTypeValue, organizationOrGroupValue, baseUrlValue, null);
    }
}
