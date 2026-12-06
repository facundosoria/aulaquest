package ar.edu.utn.frc.tup.p4.workspace.domain;

/**
 * Command that creates an exercise template repository.
 * @param baseTemplateRepository the base template repository url
 * @param organization the organization that will own the template
 * @param repositoryName the name of the template repository
 * @param description the template description
 * @param ownershipMarker the exact marker that proves challenge ownership
 * @param awaitTestsBranch whether the base template ships a {@code tests} branch, so the adapter waits for the
 *        provider to copy it into the generated repository instead of letting the caller create an empty one
 */
@SuppressWarnings("PMD.CommentSize")
public record CreateTemplateCommand(String baseTemplateRepository, String organization,
        String repositoryName, String description, String ownershipMarker, boolean awaitTestsBranch) {

    /**
     * Creates a command that does not wait for a tests branch.
     * @param baseTemplateRepositoryValue the base template repository url
     * @param organizationValue the organization that will own the template
     * @param repositoryNameValue the name of the template repository
     * @param descriptionValue the template description
     * @param ownershipMarkerValue the exact marker that proves challenge ownership
     */
    public CreateTemplateCommand(String baseTemplateRepositoryValue, String organizationValue,
            String repositoryNameValue, String descriptionValue, String ownershipMarkerValue) {
        this(baseTemplateRepositoryValue, organizationValue, repositoryNameValue, descriptionValue,
                ownershipMarkerValue, false);
    }

    /**
     * Creates a command without an ownership marker, for existing fixtures.
     * @param baseTemplateRepositoryValue the base template repository url
     * @param organizationValue the organization that will own the template
     * @param repositoryNameValue the name of the template repository
     * @param descriptionValue the template description
     */
    public CreateTemplateCommand(String baseTemplateRepositoryValue, String organizationValue,
            String repositoryNameValue, String descriptionValue) {
        this(baseTemplateRepositoryValue, organizationValue, repositoryNameValue, descriptionValue, null, false);
    }

    /**
     * Returns a copy of this command with another repository name.
     * @param name the replacement repository name
     * @return the copied command
     */
    public CreateTemplateCommand withRepositoryName(String name) {
        return new CreateTemplateCommand(baseTemplateRepository, organization, name,
                description, ownershipMarker, awaitTestsBranch);
    }

    /**
     * Returns a copy of this command that waits, or not, for the tests branch of the base template.
     * @param await whether the base template ships a {@code tests} branch
     * @return the copied command
     */
    public CreateTemplateCommand withAwaitTestsBranch(boolean await) {
        return new CreateTemplateCommand(baseTemplateRepository, organization, repositoryName,
                description, ownershipMarker, await);
    }
}
