package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceGitStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitHubInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitCredentialResolver;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.JsonNode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Resolves the GitHub App installation of the course organization and mints
 * the installation token every adapter call needs. The app JWT is built with
 * plain Java cryptography (RS256 over SHA256withRSA) and the private key is
 * resolved through {@link GitCredentialResolver} and the secret store, in the
 * order inline value, file and vault reference. The token and the JWT are
 * never logged.
 */
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
public class GitHubInstallationTokenProvider extends AbstractRestGitClient {

    /**
     * Path of the installations of the GitHub App.
     */
    private static final String INSTALLATIONS_PATH = "/app/installations";

    /**
     * Path that mints an access token for an installation.
     */
    private static final String ACCESS_TOKENS_PATH = "/app/installations/{installationId}/access_tokens";

    /**
     * Path of the App-authenticated lookup of one installation.
     */
    private static final String INSTALLATION_VERIFICATION_PATH = "/app/installations/{installationId}";

    /**
     * Status returned when the App credential is rejected.
     */
    private static final int HTTP_UNAUTHORIZED = 401;

    /**
     * Status returned when the App is not allowed to perform the request, or
     * when a rate limit is enforced.
     */
    private static final int HTTP_FORBIDDEN = 403;

    /**
     * Status returned when the installation does not exist for this App.
     */
    private static final int HTTP_NOT_FOUND = 404;

    /**
     * Status returned when the primary rate limit is exceeded.
     */
    private static final int HTTP_TOO_MANY_REQUESTS = 429;

    /**
     * First server error status, which is a transient provider failure.
     */
    private static final int HTTP_SERVER_ERROR_MIN = 500;

    /**
     * GitHub target type of an organization installation.
     */
    private static final String TARGET_TYPE_ORGANIZATION = "Organization";

    /**
     * GitHub target type of a user installation.
     */
    private static final String TARGET_TYPE_USER = "User";

    /**
     * Header that reports the remaining rate limit budget.
     */
    private static final String RATE_LIMIT_REMAINING_HEADER = "X-RateLimit-Remaining";

    /**
     * Header that reports the epoch second at which the rate limit resets.
     */
    private static final String RATE_LIMIT_RESET_HEADER = "X-RateLimit-Reset";

    /**
     * Value of the remaining budget once a primary rate limit is exhausted.
     */
    private static final String NO_RATE_LIMIT_REMAINING = "0";

    /**
     * Prefix of a secret store reference that points to a file.
     */
    private static final String FILE_REFERENCE_PREFIX = "file:";

    /**
     * PEM header of a PKCS#8 private key.
     */
    private static final String PKCS8_HEADER = "-----BEGIN PRIVATE KEY-----";

    /**
     * PEM footer of a PKCS#8 private key.
     */
    private static final String PKCS8_FOOTER = "-----END PRIVATE KEY-----";

    /**
     * PEM header of a PKCS#1 private key.
     */
    private static final String PKCS1_HEADER = "-----BEGIN RSA PRIVATE KEY-----";

    /**
     * PEM footer of a PKCS#1 private key.
     */
    private static final String PKCS1_FOOTER = "-----END RSA PRIVATE KEY-----";

    /**
     * Encoded JSON header of the app JWT.
     */
    private static final String JWT_HEADER_JSON = "{\"alg\":\"RS256\",\"typ\":\"JWT\"}";

    /**
     * Separator between the three parts of a JWT.
     */
    private static final String JWT_SEPARATOR = ".";

    /**
     * Lifetime of the app JWT in seconds, capped below the ten minutes GitHub
     * allows so clock drift never invalidates it.
     */
    private static final long JWT_LIFETIME_SECONDS = 540L;

    /**
     * Algorithm used to sign the app JWT.
     */
    private static final String SIGNATURE_ALGORITHM = "SHA256withRSA";

    /**
     * Key algorithm of the GitHub App private key.
     */
    private static final String RSA_KEY_ALGORITHM = "RSA";

    /**
     * Safety margin subtracted from the token expiry before reusing it.
     */
    private static final long TOKEN_SAFETY_MARGIN_SECONDS = 60L;

    /**
     * Contents permission of the Smart HTTP egress token.
     */
    private static final String PERMISSION_WRITE = "write";

    /**
     * Contents permission of the read-only token handed to platform services.
     */
    private static final String PERMISSION_READ = "read";

    /**
     * Cache permission of an unscoped installation token.
     */
    private static final String INSTALLATION_PERMISSION = "installation";

    /**
     * Milliseconds in one second.
     */
    private static final long MILLIS_PER_SECOND = 1000L;

    /**
     * Empty JSON body sent to the token endpoint.
     */
    private static final Map<String, Object> EMPTY_BODY = Map.of();

    /**
     * DER tag of a sequence.
     */
    private static final int DER_SEQUENCE_TAG = 0x30;

    /**
     * DER tag of an integer.
     */
    private static final int DER_INTEGER_TAG = 0x02;

    /**
     * DER tag of an octet string.
     */
    private static final int DER_OCTET_STRING_TAG = 0x04;

    /**
     * First length value that needs the long form encoding.
     */
    private static final int DER_LONG_FORM_LIMIT = 0x80;

    /**
     * Bytes reserved for a long form length.
     */
    private static final int DER_LONG_FORM_BYTES = 4;

    /**
     * Marker of the long form length encoding.
     */
    private static final int DER_LONG_FORM_FLAG = 0x80;

    /**
     * Mask used to read one byte of a length.
     */
    private static final int BYTE_MASK = 0xFF;

    /**
     * Bits shifted per encoded byte.
     */
    private static final int BYTE_SHIFT = 8;

    /**
     * Radix of a hexadecimal pair.
     */
    private static final int HEX_RADIX = 16;

    /**
     * Length of a hexadecimal pair that encodes one byte.
     */
    private static final int HEX_PAIR_LENGTH = 2;

    /**
     * DER encoding of the rsaEncryption AlgorithmIdentifier, used when a
     * PKCS#1 key has to be wrapped into PKCS#8.
     */
    private static final byte[] RSA_ALGORITHM_IDENTIFIER = hexToBytes("300d06092a864886f70d0101010500");

    /**
     * Response type of the installations listing.
     */
    private static final ParameterizedTypeReference<List<Installation>> INSTALLATIONS_TYPE =
            new ParameterizedTypeReference<>() {
            };

    /**
     * Response type of the access token endpoint.
     */
    private static final ParameterizedTypeReference<AccessToken> ACCESS_TOKEN_TYPE =
            new ParameterizedTypeReference<>() {
            };

    /**
     * Response type of the single-installation lookup.
     */
    private static final ParameterizedTypeReference<InstallationVerification> INSTALLATION_VERIFICATION_TYPE =
            new ParameterizedTypeReference<>() {
            };

    /**
     * Token provider logger. It records cache hits, resolutions and
     * invalidations, never the token or the app JWT.
     */
    private static final Logger LOG = LoggerFactory.getLogger(GitHubInstallationTokenProvider.class);

    /**
     * Module properties that carry the app id and the cache lifetimes.
     */
    private final WorkspaceGitProperties properties;

    /**
     * Resolver of the private key through the secret store.
     */
    private final GitCredentialResolver credentialResolver;

    /**
     * Installation ids by effective base URL and organization. Every entry is
     * discovered from the trusted organization or pinned by a trusted config.
     */
    private final Map<String, CachedInstallation> installationsByScope = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Pinned installations already verified with the App credentials, by base
     * URL, installation id and organization.
     */
    private final Map<String, Boolean> verifiedPinnedInstallations =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Installation tokens by base URL, installation, organization, exact
     * repository and permission. Unscoped installation tokens use an empty
     * repository and the {@code installation} permission, so a scoped write
     * token can never be served for a read or for another repository.
     */
    private final Map<TokenCacheKey, CachedToken> tokensByScope = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Creates the provider on top of the configured REST client builder.
     * @param clientBuilder the builder provided by the application context
     * @param gitProperties the module properties
     * @param resolver the resolver of the private key
     */
    public GitHubInstallationTokenProvider(RestClient.Builder clientBuilder, WorkspaceGitProperties gitProperties,
            GitCredentialResolver resolver) {
        super(clientBuilder, gitProperties, gitProperties.getGithub().getBaseUrl());
        this.properties = gitProperties;
        this.credentialResolver = resolver;
    }

    /**
     * Resolves a valid installation token for the organization of the course,
     * minting and caching it when the cached one is missing or expired.
     * @param courseConfig the course Git configuration without credentials
     * @return the installation token
     */
    public String installationToken(GitCourseConfig courseConfig) {
        URI baseUrl = baseUri(courseConfig);
        String organization = organization(courseConfig);
        long installationId = installationId(baseUrl, courseConfig, organization);
        return mintToken(baseUrl, installationId, organization);
    }

    /**
     * Mints an installation token for the pinned installation of the global
     * template organization. The installation id and API host come from the
     * trusted Backoffice configuration and are never discovered from a
     * request-supplied organization.
     * @param sourceConfig the institutional template configuration without credentials
     * @return the installation token of the pinned institutional installation
     */
    public String templateSourceInstallationToken(OrganizationGitRepositoryConfig sourceConfig) {
        requireGlobalSource(sourceConfig);
        long installationId = verifiedPinnedInstallationId(sourceConfig.apiBaseUrl(), sourceConfig.organization(),
                sourceConfig.installationId());
        return mintToken(sourceConfig.apiBaseUrl(), installationId, sourceConfig.organization());
    }

    /**
     * Verifies with this service's own GitHub App credentials that the given
     * installation belongs to the App and targets an organization. It performs
     * the exact App-authenticated lookup: it never lists installations, never
     * uses the configured fallback id, never mints an installation token and
     * never persists the result.
     * @param installationId the untrusted installation identifier to verify
     * @return the verified installation id and canonical organization login
     */
    public VerifiedGitHubInstallation verifyInstallation(long installationId) {
        return verifyInstallation(null, installationId);
    }

    /**
     * Verifies one installation against a trusted explicit API host. The
     * lookup still uses this service's own App credentials and never mints an
     * installation token.
     * @param baseUrl the trusted provider API base URL, or null for the default
     * @param installationId the untrusted installation identifier to verify
     * @return the verified installation id and canonical organization login
     */
    public VerifiedGitHubInstallation verifyInstallation(URI baseUrl, long installationId) {
        InstallationVerification installation = fetchInstallation(baseUrl, installationId, verificationAppJwt());
        return verifiedInstallation(installationId, installation);
    }

    // Security: the raw credential failure and its cause must not reach the wire.
    @SuppressWarnings("PMD.PreserveStackTrace")
    private String verificationAppJwt() {
        try {
            return createAppJwt();
        } catch (WorkspaceException ex) {
            throw verificationFailure(
                    GitHubInstallationVerificationException.Reason.GITHUB_APP_AUTHENTICATION_FAILED);
        }
    }

    // Security: the raw provider failure and its cause must not reach the wire.
    @SuppressWarnings("PMD.PreserveStackTrace")
    private InstallationVerification fetchInstallation(URI baseUrl, long installationId, String appJwt) {
        try {
            InstallationVerification installation = rawRestClient(baseUrl)
                    .get()
                    .uri(INSTALLATION_VERIFICATION_PATH, installationId)
                    .headers(credentialHeaders(appJwt))
                    .retrieve()
                    .body(INSTALLATION_VERIFICATION_TYPE);
            if (installation == null) {
                throw invalidInstallationResponse();
            }
            return installation;
        } catch (RestClientResponseException ex) {
            throw verificationFailure(ex);
        } catch (ResourceAccessException ex) {
            throw verificationFailure(GitHubInstallationVerificationException.Reason.GITHUB_UNAVAILABLE);
        } catch (RestClientException ex) {
            throw invalidInstallationResponse();
        }
    }

    private static VerifiedGitHubInstallation verifiedInstallation(long expectedId,
            InstallationVerification installation) {
        long returnedId = verifiedReturnedId(installation.id(), expectedId);
        if (installation.account() == null) {
            throw invalidInstallationResponse();
        }
        String login = requiredText(installation.account().login());
        String accountType = requiredText(installation.account().type());
        String targetType = requiredText(installation.targetType());
        if (!targetType.equals(accountType)) {
            throw invalidInstallationResponse();
        }
        if (TARGET_TYPE_USER.equals(targetType)) {
            throw verificationFailure(
                    GitHubInstallationVerificationException.Reason.INSTALLATION_TARGET_NOT_ORGANIZATION);
        }
        if (!TARGET_TYPE_ORGANIZATION.equals(targetType)) {
            throw invalidInstallationResponse();
        }
        return new VerifiedGitHubInstallation(returnedId, login, targetType);
    }

    private static long verifiedReturnedId(JsonNode returnedId, long expectedId) {
        if (returnedId == null || !returnedId.isIntegralNumber() || !returnedId.canConvertToLong()) {
            throw invalidInstallationResponse();
        }
        long id = returnedId.asLong();
        if (id <= 0 || id != expectedId) {
            throw invalidInstallationResponse();
        }
        return id;
    }

    private static String requiredText(JsonNode value) {
        if (value == null || !value.isTextual() || !isPresent(value.asText())) {
            throw invalidInstallationResponse();
        }
        return value.asText();
    }

    private static GitHubInstallationVerificationException verificationFailure(
            RestClientResponseException ex) {
        int status = ex.getStatusCode().value();
        if (status == HTTP_NOT_FOUND) {
            return verificationFailure(
                    GitHubInstallationVerificationException.Reason.INSTALLATION_NOT_FOUND_FOR_APP);
        }
        if (status == HTTP_UNAUTHORIZED) {
            return verificationFailure(
                    GitHubInstallationVerificationException.Reason.GITHUB_APP_AUTHENTICATION_FAILED);
        }
        if (status == HTTP_TOO_MANY_REQUESTS) {
            return rateLimited(ex);
        }
        if (status == HTTP_FORBIDDEN) {
            return isRateLimited(ex) ? rateLimited(ex)
                    : verificationFailure(
                            GitHubInstallationVerificationException.Reason.GITHUB_APP_AUTHENTICATION_FAILED);
        }
        if (status >= HTTP_SERVER_ERROR_MIN) {
            return verificationFailure(GitHubInstallationVerificationException.Reason.GITHUB_UNAVAILABLE);
        }
        return invalidInstallationResponse();
    }

    private static GitHubInstallationVerificationException rateLimited(RestClientResponseException ex) {
        String retryAfter = retryAfter(ex);
        if (retryAfter == null) {
            return verificationFailure(
                    GitHubInstallationVerificationException.Reason.GITHUB_RATE_LIMITED);
        }
        return new GitHubInstallationVerificationException(
                GitHubInstallationVerificationException.Reason.GITHUB_RATE_LIMITED, retryAfter);
    }

    private static boolean isRateLimited(RestClientResponseException ex) {
        HttpHeaders headers = ex.getResponseHeaders();
        return headers != null
                && (NO_RATE_LIMIT_REMAINING.equals(headers.getFirst(RATE_LIMIT_REMAINING_HEADER))
                        || isPresent(headers.getFirst(HttpHeaders.RETRY_AFTER)));
    }

    private static String retryAfter(RestClientResponseException ex) {
        HttpHeaders headers = ex.getResponseHeaders();
        if (headers == null) {
            return null;
        }
        String retryAfter = headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (isPresent(retryAfter)) {
            return retryAfter.trim();
        }
        return retryAfterFromReset(headers.getFirst(RATE_LIMIT_RESET_HEADER));
    }

    private static String retryAfterFromReset(String resetHeader) {
        if (!isPresent(resetHeader)) {
            return null;
        }
        try {
            long remaining = Long.parseLong(resetHeader.trim()) - Instant.now().getEpochSecond();
            return String.valueOf(Math.max(remaining, 0L));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static GitHubInstallationVerificationException verificationFailure(
            GitHubInstallationVerificationException.Reason reason) {
        return new GitHubInstallationVerificationException(reason);
    }

    private static GitHubInstallationVerificationException invalidInstallationResponse() {
        return verificationFailure(
                GitHubInstallationVerificationException.Reason.GITHUB_INSTALLATION_RESPONSE_INVALID);
    }

    /**
     * Mints a token restricted to one repository and contents:write,
     * for Smart HTTP egress.
     * @param courseConfig trusted cohort Git configuration
     * @param owner repository owner from stored repository URL
     * @param repository repository name from stored repository URL
     * @return restricted installation token
     */
    public String scopedInstallationToken(GitCourseConfig courseConfig, String owner, String repository) {
        URI baseUrl = baseUri(courseConfig);
        String organization = organization(courseConfig);
        long installationId = installationId(baseUrl, courseConfig, organization);
        return scopedToken(baseUrl, installationId, organization, owner, repository, PERMISSION_WRITE).token();
    }

    /**
     * Mints a token restricted to one repository and contents:read for a
     * platform service that has to read a repository without write access
     * (sandbox repo+sha alignment). The repository must belong to the
     * configured GitHub organization, and the token never carries more than
     * read access to that single repository.
     * @param owner repository owner from the stored repository URL
     * @param repository repository name from the stored repository URL
     * @return the restricted token and the instant it stops being usable
     */
    public ScopedToken readOnlyScopedInstallationToken(String owner, String repository) {
        return readOnlyScopedInstallationToken((GitCourseConfig) null, owner, repository);
    }

    /**
     * Mints a contents:read token for exactly one repository of the trusted
     * institutional template configuration. The pinned installation and API host come
     * from Backoffice and are verified against the authorized organization.
     * @param trustedGlobal the trusted institutional template configuration
     * @param owner the canonical repository owner from persisted storage
     * @param repository the canonical repository name from persisted storage
     * @return the restricted token and the instant it stops being usable
     */
    public ScopedToken readOnlyScopedInstallationToken(OrganizationGitRepositoryConfig trustedGlobal, String owner,
            String repository) {
        requireGlobalSource(trustedGlobal);
        long installationId = verifiedPinnedInstallationId(trustedGlobal.apiBaseUrl(), trustedGlobal.organization(),
                trustedGlobal.installationId());
        return scopedToken(trustedGlobal.apiBaseUrl(), installationId, trustedGlobal.organization(),
                owner, repository, PERMISSION_READ);
    }

    /**
     * Mints a contents:read token for exactly one repository of the trusted
     * cohort configuration. The installation is discovered only for that
     * authorized organization; a null configuration keeps the legacy
     * properties-based behavior for existing callers.
     * @param trustedCohort the trusted cohort configuration, or null for the configured default
     * @param owner the canonical repository owner from persisted storage
     * @param repository the canonical repository name from persisted storage
     * @return the restricted token and the instant it stops being usable
     */
    public ScopedToken readOnlyScopedInstallationToken(GitCourseConfig trustedCohort, String owner,
            String repository) {
        URI baseUrl = baseUri(trustedCohort);
        String organization = organization(trustedCohort);
        long installationId = installationId(baseUrl, trustedCohort, organization);
        return scopedToken(baseUrl, installationId, organization, owner, repository, PERMISSION_READ);
    }

    private ScopedToken scopedToken(URI baseUrl, long installationId, String organization, String owner,
            String repository, String permission) {
        String repositoryName = repositoryName(repository);
        if (!isPresent(owner) || !organization.equalsIgnoreCase(owner) || !isPresent(repositoryName)) {
            throw new ProviderAuthException("The repository is outside the authorized GitHub organization");
        }
        String fullName = owner + "/" + repositoryName;
        TokenCacheKey key = new TokenCacheKey(effectiveBaseUrl(baseUrl), installationId, organization,
                fullName, permission);
        CachedToken cached = tokensByScope.get(key);
        if (cached != null && Instant.now().getEpochSecond() < cached.expiresAtEpochSecond()) {
            return new ScopedToken(cached.token(), Instant.ofEpochSecond(cached.expiresAtEpochSecond()));
        }
        Map<String, Object> body = Map.of("repositories", List.of(repositoryName),
                "permissions", Map.of("contents", permission));
        AccessToken accessToken;
        try {
            accessToken = post(baseUrl, ACCESS_TOKENS_PATH, createAppJwt(), body, ACCESS_TOKEN_TYPE,
                    installationId);
        } catch (ProviderAuthException ignored) {
            throw invalidateCachesAndRethrow(new ProviderAuthException(
                    "The GitHub repository-scoped installation token could not be minted"));
        }
        long expiry = strictScopedExpiry(accessToken, fullName, permission);
        tokensByScope.put(key, new CachedToken(accessToken.token(), expiry));
        LOG.info("Minted a repository-scoped GitHub App token for installation {}", installationId);
        return new ScopedToken(accessToken.token(), Instant.ofEpochSecond(expiry));
    }

    /**
     * GitHub expects bare repository names in the {@code repositories} field of
     * the access token request, so any {@code owner/} prefix is dropped.
     * @param repository repository name or {@code owner/name} full name
     * @return the bare repository name, or null when none was given
     */
    private static String repositoryName(String repository) {
        if (repository == null) {
            return null;
        }
        String trimmed = repository.trim();
        return trimmed.substring(trimmed.lastIndexOf('/') + 1);
    }

    private long strictScopedExpiry(AccessToken accessToken, String expectedFullName, String expectedPermission) {
        if (accessToken == null || !isPresent(accessToken.token())
                || !"selected".equalsIgnoreCase(accessToken.repositorySelection())
                || accessToken.repositories() == null || accessToken.repositories().size() != 1
                || accessToken.repositories().getFirst() == null
                || !expectedFullName.equalsIgnoreCase(accessToken.repositories().getFirst().fullName())
                || accessToken.permissions() == null
                || !expectedPermission.equalsIgnoreCase(accessToken.permissions().contents())) {
            throw new ProviderAuthException("The GitHub installation token did not grant the requested repository scope");
        }
        try {
            long expiry = Instant.parse(accessToken.expiresAt()).getEpochSecond() - TOKEN_SAFETY_MARGIN_SECONDS;
            if (expiry <= Instant.now().getEpochSecond()) {
                throw new ProviderAuthException("The GitHub installation token is expired or near expiry");
            }
            return expiry;
        } catch (DateTimeParseException | NullPointerException invalidExpiry) {
            throw new ProviderAuthException("The GitHub installation token expiry is invalid", invalidExpiry);
        }
    }

    /**
     * Reports whether the GitHub App installation of the course can be used,
     * without throwing for an expected provider failure. A missing course or
     * app configuration still fails as not configured, because that is a
     * deployment error and not a check result.
     * @param courseConfig the course Git configuration without credentials
     * @return the pre-flight status, which never carries a token
     */
    public WorkspaceGitStatus checkInstallation(GitCourseConfig courseConfig) {
        URI baseUrl = baseUri(courseConfig);
        String organization = organization(courseConfig);
        Instant checkedAt = Instant.now();
        try {
            long installationId = installationId(baseUrl, courseConfig, organization);
            mintToken(baseUrl, installationId, organization);
            return new WorkspaceGitStatus(true, organization, installationId, checkedAt,
                    "The GitHub App installation is authorized for " + organization);
        } catch (WorkspaceException ex) {
            return new WorkspaceGitStatus(false, organization, null, checkedAt, ex.getMessage());
        }
    }

    private String organization(GitCourseConfig courseConfig) {
        if (courseConfig != null && isPresent(courseConfig.organizationOrGroup())) {
            return courseConfig.organizationOrGroup();
        }
        String configured = properties.getGithub().getOrganization();
        if (isPresent(configured)) {
            return configured;
        }
        throw new WorkspaceNotConfiguredException("The GitHub organization of the course is not configured");
    }

    private URI baseUri(GitCourseConfig courseConfig) {
        String configured = courseConfig == null ? null : courseConfig.baseUrl();
        if (!isPresent(configured)) {
            configured = properties.getGithub().getBaseUrl();
        }
        if (!isPresent(configured)) {
            throw new WorkspaceNotConfiguredException("The GitHub API base URL is not configured");
        }
        try {
            return URI.create(configured);
        } catch (IllegalArgumentException malformed) {
            throw new WorkspaceNotConfiguredException("The GitHub API base URL is not valid", malformed);
        }
    }

    private void requireGlobalSource(OrganizationGitRepositoryConfig sourceConfig) {
        if (sourceConfig == null || !isPresent(sourceConfig.organization())
                || sourceConfig.apiBaseUrl() == null || !isPresent(sourceConfig.apiBaseUrl().toString())
                || sourceConfig.installationId() <= 0) {
            throw new WorkspaceNotConfiguredException(
                    "The institutional template Git configuration is not fully resolved");
        }
        if (sourceConfig.provider() != GitProviderType.GITHUB) {
            throw new WorkspaceNotConfiguredException("The institutional template Git provider is not GitHub");
        }
        URI configured = baseUri(null);
        if (!configured.getHost().equalsIgnoreCase(sourceConfig.apiBaseUrl().getHost())
                || !configured.getScheme().equalsIgnoreCase(sourceConfig.apiBaseUrl().getScheme())) {
            throw new WorkspaceNotConfiguredException(
                    "The institutional template Git host is not supported by this deployment");
        }
    }

    private long installationId(URI baseUrl, GitCourseConfig courseConfig, String organization) {
        if (courseConfig != null && courseConfig.installationId() != null
                && courseConfig.installationId() > 0) {
            return verifiedPinnedInstallationId(baseUrl, organization, courseConfig.installationId());
        }
        return resolveInstallationId(baseUrl, organization);
    }

    private long verifiedPinnedInstallationId(URI baseUrl, String organization, long installationId) {
        String key = effectiveBaseUrl(baseUrl) + "|" + installationId + "|"
                + organization.toLowerCase(java.util.Locale.ROOT);
        if (verifiedPinnedInstallations.containsKey(key)) {
            return installationId;
        }
        VerifiedGitHubInstallation verified = verifyInstallation(baseUrl, installationId);
        if (!organization.equalsIgnoreCase(verified.organization())) {
            throw new ProviderAuthException(
                    "The pinned GitHub installation does not belong to the authorized organization");
        }
        verifiedPinnedInstallations.put(key, Boolean.TRUE);
        return installationId;
    }

    private long resolveInstallationId(URI baseUrl, String organization) {
        String key = effectiveBaseUrl(baseUrl) + "|" + organization.toLowerCase(java.util.Locale.ROOT);
        CachedInstallation cached = installationsByScope.get(key);
        if (cached != null && Instant.now().getEpochSecond() < cached.expiresAtEpochSecond()) {
            return cached.installationId();
        }
        List<Installation> installations;
        try {
            installations = get(baseUrl, INSTALLATIONS_PATH, createAppJwt(), INSTALLATIONS_TYPE);
        } catch (ProviderAuthException ex) {
            throw invalidateCachesAndRethrow(ex);
        } catch (ProviderTransientException ex) {
            return fallbackInstallationId(ex);
        }
        long installationId = matchInstallation(installations, organization);
        installationsByScope.put(key, new CachedInstallation(installationId,
                Instant.now().getEpochSecond() + (properties.getInstallationCacheMs() / MILLIS_PER_SECOND)));
        LOG.info("Resolved the GitHub App installation {} for organization {}", installationId, organization);
        return installationId;
    }

    private long matchInstallation(List<Installation> installations, String organization) {
        if (installations != null) {
            for (Installation installation : installations) {
                if (matches(installation, organization)) {
                    return installation.id();
                }
            }
        }
        throw new WorkspaceNotConfiguredException(
                "The GitHub App is not installed or not authorized for organization " + organization);
    }

    private static boolean matches(Installation installation, String organization) {
        return installation != null
                && installation.account() != null
                && organization.equalsIgnoreCase(installation.account().login());
    }

    private String mintToken(URI baseUrl, long installationId, String organization) {
        TokenCacheKey key = new TokenCacheKey(effectiveBaseUrl(baseUrl), installationId, organization, "",
                INSTALLATION_PERMISSION);
        CachedToken cached = tokensByScope.get(key);
        if (cached != null && Instant.now().getEpochSecond() < cached.expiresAtEpochSecond()) {
            return cached.token();
        }
        AccessToken accessToken;
        try {
            accessToken = post(baseUrl, ACCESS_TOKENS_PATH, createAppJwt(), EMPTY_BODY, ACCESS_TOKEN_TYPE,
                    installationId);
        } catch (ProviderAuthException ex) {
            throw invalidateCachesAndRethrow(ex);
        }
        if (accessToken == null || !isPresent(accessToken.token())) {
            throw new ProviderAuthException("The Git provider did not return an installation token");
        }
        long expiry = tokenExpiryEpochSecond(accessToken.expiresAt());
        tokensByScope.put(key, new CachedToken(accessToken.token(), expiry));
        LOG.info("Minted a GitHub App installation token for installation {}", installationId);
        return accessToken.token();
    }

    private ProviderAuthException invalidateCachesAndRethrow(ProviderAuthException ex) {
        LOG.warn("Invalidated the GitHub App token cache after an authentication failure: {}", ex.getMessage());
        installationsByScope.clear();
        verifiedPinnedInstallations.clear();
        tokensByScope.clear();
        return ex;
    }

    private long fallbackInstallationId(ProviderTransientException cause) {
        String hint = properties.getGithub().getInstallationId();
        if (isPresent(hint)) {
            try {
                return Long.parseLong(hint.trim());
            } catch (NumberFormatException ex) {
                throw new ProviderTransientException("The configured installation id is not valid", ex);
            }
        }
        throw new ProviderTransientException(
                "The GitHub App installations could not be looked up and no installation id is configured", cause);
    }

    private long tokenExpiryEpochSecond(String expiresAt) {
        if (isPresent(expiresAt)) {
            try {
                return Instant.parse(expiresAt).getEpochSecond() - TOKEN_SAFETY_MARGIN_SECONDS;
            } catch (DateTimeParseException ex) {
                return fallbackTokenExpiry();
            }
        }
        return fallbackTokenExpiry();
    }

    private long fallbackTokenExpiry() {
        return Instant.now().getEpochSecond() + (properties.getInstallationCacheMs() / MILLIS_PER_SECOND);
    }

    private String createAppJwt() {
        String appId = properties.getGithub().getAppId();
        if (!isPresent(appId)) {
            throw new WorkspaceNotConfiguredException("The GitHub App identifier is not configured");
        }
        long issuedAt = Instant.now().getEpochSecond();
        long expiresAt = issuedAt + JWT_LIFETIME_SECONDS;
        String header = base64Url(JWT_HEADER_JSON.getBytes(StandardCharsets.UTF_8));
        String payload = base64Url(("{\"iat\":" + issuedAt + ",\"exp\":" + expiresAt
                + ",\"iss\":\"" + appId + "\"}").getBytes(StandardCharsets.UTF_8));
        String signingInput = header + JWT_SEPARATOR + payload;
        byte[] signature = sign(signingInput, loadPrivateKey(resolvePrivateKey()));
        return signingInput + JWT_SEPARATOR + base64Url(signature);
    }

    private String resolvePrivateKey() {
        String inline = properties.getGithub().getPrivateKey();
        if (isPresent(inline)) {
            return inline;
        }
        String path = properties.getGithub().getPrivateKeyPath();
        if (isPresent(path)) {
            return credentialResolver.resolve(FILE_REFERENCE_PREFIX + path, GitProviderType.GITHUB);
        }
        String reference = properties.getGithub().getPrivateKeyRef();
        if (isPresent(reference)) {
            return credentialResolver.resolve(reference, GitProviderType.GITHUB);
        }
        throw new WorkspaceNotConfiguredException("The GitHub App private key is not configured");
    }

    private PrivateKey loadPrivateKey(String pem) {
        byte[] der = decodePem(pem);
        if (pem.contains(PKCS1_HEADER)) {
            der = wrapPkcs1(der);
        }
        try {
            return KeyFactory.getInstance(RSA_KEY_ALGORITHM).generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (GeneralSecurityException ex) {
            throw new WorkspaceException("The GitHub App private key could not be read", ex);
        }
    }

    private static byte[] decodePem(String pem) {
        String body = pem
                .replace(PKCS8_HEADER, "")
                .replace(PKCS8_FOOTER, "")
                .replace(PKCS1_HEADER, "")
                .replace(PKCS1_FOOTER, "");
        try {
            return Base64.getMimeDecoder().decode(body.trim());
        } catch (IllegalArgumentException ex) {
            throw new WorkspaceException("The GitHub App private key is not a valid PEM document", ex);
        }
    }

    private static byte[] sign(String signingInput, PrivateKey privateKey) {
        try {
            Signature signature = Signature.getInstance(SIGNATURE_ALGORITHM);
            signature.initSign(privateKey);
            signature.update(signingInput.getBytes(StandardCharsets.UTF_8));
            return signature.sign();
        } catch (GeneralSecurityException ex) {
            throw new WorkspaceException("The GitHub App token could not be signed", ex);
        }
    }

    private static String base64Url(byte[] value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }

    private static byte[] wrapPkcs1(byte[] pkcs1) {
        byte[] version = der(DER_INTEGER_TAG, new byte[] {0});
        byte[] privateKey = der(DER_OCTET_STRING_TAG, pkcs1);
        return der(DER_SEQUENCE_TAG, concat(version, RSA_ALGORITHM_IDENTIFIER, privateKey));
    }

    private static byte[] der(int tag, byte[] content) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        out.writeBytes(derLength(content.length));
        out.writeBytes(content);
        return out.toByteArray();
    }

    private static byte[] derLength(int length) {
        if (length < DER_LONG_FORM_LIMIT) {
            return new byte[] {(byte) length};
        }
        byte[] encoded = new byte[DER_LONG_FORM_BYTES];
        int value = length;
        int index = encoded.length;
        while (value > 0) {
            encoded[--index] = (byte) (value & BYTE_MASK);
            value >>= BYTE_SHIFT;
        }
        int count = encoded.length - index;
        byte[] result = new byte[count + 1];
        result[0] = (byte) (DER_LONG_FORM_FLAG | count);
        System.arraycopy(encoded, index, result, 1, count);
        return result;
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    private static byte[] hexToBytes(String hex) {
        byte[] bytes = new byte[hex.length() / HEX_PAIR_LENGTH];
        for (int index = 0; index < bytes.length; index++) {
            int start = index * HEX_PAIR_LENGTH;
            bytes[index] = (byte) Integer.parseInt(hex.substring(start, start + HEX_PAIR_LENGTH), HEX_RADIX);
        }
        return bytes;
    }

    /**
     * A repository-scoped installation token and the instant it stops being
     * usable. The token value is never logged.
     *
     * @param token the token value
     * @param expiresAt the instant the caller must stop using it
     */
    public record ScopedToken(String token, Instant expiresAt) {
    }

    /**
     * Installation id cached for a base URL and organization.
     * @param installationId the resolved installation
     * @param expiresAtEpochSecond the epoch second the entry stops being valid
     */
    private record CachedInstallation(long installationId, long expiresAtEpochSecond) {
    }

    /**
     * Token cached for one exact URL, installation, organization, repository
     * and permission tuple.
     * @param token the token value, never logged
     * @param expiresAtEpochSecond the epoch second the entry stops being valid
     */
    private record CachedToken(String token, long expiresAtEpochSecond) {
    }

    /**
     * Cache identity of a token. Every component that changes the authorization
     * outcome is part of the key, so no token crosses a host, organization,
     * installation, repository or permission boundary.
     * @param baseUrl effective provider API base URL
     * @param installationId provider installation
     * @param organization authorized organization
     * @param repositoryFullName exact repository full name, or empty for an installation token
     * @param permission contents permission or the installation marker
     */
    private record TokenCacheKey(String baseUrl, long installationId, String organization,
            String repositoryFullName, String permission) {
    }

    /**
     * Installation of the GitHub App in an organization.
     * @param id the installation identifier
     * @param account the account that owns the installation
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Installation(long id, InstallationAccount account) {
    }

    /**
     * Account that owns an installation.
     * @param login the account login, matched against the course organization
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record InstallationAccount(String login) {
    }

    /**
     * Installation returned by the App-authenticated single lookup. Only the
     * fields needed to verify ownership and target are retained.
     * @param id the raw installation identifier returned by GitHub
     * @param account the account that owns the installation
     * @param targetType the raw target type reported by GitHub
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record InstallationVerification(JsonNode id, InstallationVerificationAccount account,
            @JsonProperty("target_type") JsonNode targetType) {
    }

    /**
     * Account that owns the installation returned by the single lookup.
     * @param login the raw account login
     * @param type the raw account type reported by GitHub
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record InstallationVerificationAccount(JsonNode login, JsonNode type) {
    }

    /**
     * Installation access token returned by GitHub.
     * @param token the token value, never logged
     * @param expiresAt the ISO instant at which the token expires
     * @param repositorySelection the GitHub repository-selection scope
     * @param repositories repositories included in the token scope
     * @param permissions permissions granted to the token
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record AccessToken(String token, @JsonProperty("expires_at") String expiresAt,
            @JsonProperty("repository_selection") String repositorySelection,
            @JsonProperty("repositories") List<AccessTokenRepository> repositories,
            @JsonProperty("permissions") AccessTokenPermissions permissions) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record AccessTokenRepository(@JsonProperty("full_name") String fullName) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record AccessTokenPermissions(String contents) {
    }
}
