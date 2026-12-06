package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemote;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemotePort;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Arrays;
import java.util.Objects;

/**
 * Resolves the desktop's proxy URL from the configured gateway and public route.
 *
 * <p>Builds this service's proxy URL; it does not provision an upstream.
 */
@Component
@ConditionalOnProperty(prefix = "app.assessment.mock", name = "enabled", havingValue = "false",
        matchIfMissing = true)
public final class ConfiguredGitRemoteAdapter implements GitRemotePort {

    /** Remote branch used by the desktop client. */
    private static final String BRANCH = "main";

    /** Normalized externally reachable gateway base URL. */
    private final String remoteBaseUrl;

    /** Normalized public API prefix of this service. */
    private final String privatePath;

    /** Largest valid TCP/UDP port number. */
    private static final int MAX_PORT = 65535;

    /**
     * Creates the adapter after validating its public URL inputs.
     * @param gateway externally configured gateway base URL
     * @param desktopGitRemoteBaseUrl optional public desktop git remote base URL
     * @param routePrefix private API prefix owned by this service
     */
    @Autowired
    public ConfiguredGitRemoteAdapter(@Value("${app.gateway-url}") String gateway,
            @Value("${app.assessment.desktop.git-remote-base-url:}") String desktopGitRemoteBaseUrl,
            @Value("${app.api.private-path}") String routePrefix) {
        boolean hasOverride = desktopGitRemoteBaseUrl != null && !desktopGitRemoteBaseUrl.isBlank();
        this.remoteBaseUrl = normalizeGateway(hasOverride ? desktopGitRemoteBaseUrl : gateway,
                hasOverride ? "app.assessment.desktop.git-remote-base-url" : "app.gateway-url");
        this.privatePath = normalizePublicPath(routePrefix);
    }

    /** Retains the original constructor for direct callers and tests.
     * @param gateway externally configured gateway base URL
     * @param routePrefix private API prefix owned by this service
     */
    public ConfiguredGitRemoteAdapter(String gateway, String routePrefix) {
        this(gateway, "", routePrefix);
    }

    @Override
    public GitRemote remoteFor(AssessmentSessionEntity session) {
        Objects.requireNonNull(session, "session");
        if (session.getId() == null) {
            throw new IllegalArgumentException("session id cannot be null");
        }
        return new GitRemote(remoteBaseUrl + privatePath + "/assessment/git/" + session.getId() + "/repo.git", BRANCH);
    }

    private static String normalizeGateway(String value, String property) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(property + " cannot be blank");
        }
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(property + " must be an absolute HTTP(S) URI", exception);
        }
        String scheme = uri.getScheme();
        if (!uri.isAbsolute() || uri.getHost() == null || uri.getPort() == 0 || uri.getPort() > MAX_PORT
                || uri.getRawUserInfo() != null
                || !("http".equals(scheme) || "https".equals(scheme))
                || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException(property + " must be an absolute HTTP(S) URI "
                    + "without credentials, query, or fragment");
        }
        String result = uri.toASCIIString();
        String rawPath = uri.getRawPath() == null ? "" : uri.getRawPath();
        if (rawPath.contains("\\") || rawPath.contains("%")
                || Arrays.stream(rawPath.split("/"))
                        .anyMatch(segment -> ".".equals(segment) || "..".equals(segment))) {
            throw new IllegalArgumentException(property + " must not contain an unsafe path");
        }
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private static String normalizePublicPath(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("app.api.private-path cannot be blank");
        }
        String path = value.trim();
        if (!path.startsWith("/") || path.contains("//") || path.contains("?") || path.contains("#")
                || path.contains("\\") || path.contains("%")
                || Arrays.stream(path.split("/")).anyMatch(segment -> ".".equals(segment)
                        || "..".equals(segment))
                || path.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("app.api.private-path must be an absolute path without empty "
                    + "or encoded segments");
        }
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        if (path.isEmpty()) {
            throw new IllegalArgumentException("app.api.private-path cannot be root");
        }
        return path;
    }
}
