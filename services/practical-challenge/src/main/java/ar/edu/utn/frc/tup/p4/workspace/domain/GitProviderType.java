package ar.edu.utn.frc.tup.p4.workspace.domain;

/**
 * Git hosting provider supported by the workspace versioning module. Only
 * {@link #GITHUB} is implemented in the MVP; the remaining values exist so the
 * port and its adapters stay open for extension.
 */
public enum GitProviderType {

    /**
     * GitHub, either github.com or a GitHub Enterprise instance.
     */
    GITHUB,

    /**
     * GitLab, either gitlab.com or a self-managed instance.
     */
    GITLAB,

    /**
     * Gitea, a self-hosted lightweight forge.
     */
    GITEA,

    /**
     * Bitbucket or a GitBucket compatible forge.
     */
    GITBUCKET,

    /**
     * Local filesystem provider, used by tests and offline demos.
     */
    LOCAL
}
