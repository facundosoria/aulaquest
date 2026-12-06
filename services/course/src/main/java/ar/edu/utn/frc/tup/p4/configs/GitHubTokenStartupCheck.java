package ar.edu.utn.frc.tup.p4.configs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Makes the anonymous GitHub mode visible: without {@code GITHUB_TOKEN}
 * ({@code app.git.github-repository.token}) every GITHUB_REPO material is resolved
 * with GitHub's anonymous quota, shared by the whole server IP.
 */
@Component
public class GitHubTokenStartupCheck {

    /** The l o g. */
    private static final Logger LOG = LoggerFactory.getLogger(GitHubTokenStartupCheck.class);

    /** The properties. */
    private final GitHubRepositoryProperties properties;

    /**
     * @param gitHubProperties GitHub repository settings
     */
    public GitHubTokenStartupCheck(GitHubRepositoryProperties gitHubProperties) {
        this.properties = gitHubProperties;
    }

    /**
     * Logs a warning once the application is ready when no service token is set.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        warnIfAnonymous();
    }

    /**
     * @return true when the warning was logged
     */
    boolean warnIfAnonymous() {
        if (properties.authenticated()) {
            return false;
        }
        LOG.warn("GITHUB_TOKEN is not configured: GitHub repository materials use the anonymous quota"
                + " (60 requests per hour shared by the server IP)");
        return true;
    }
}
