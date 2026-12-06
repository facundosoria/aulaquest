package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.T01ClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.t01.T01OrganizationClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.t01.T01UsersClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.dtos.organization.T01OrganizationDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriBuilder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.Locale;
import java.util.UUID;

/** Downloads and converts Tema 01 organization logos into PNG data URLs. */
@Slf4j
@RequiredArgsConstructor
final class T01OrganizationLogoSupport {

    /** Route used when the private payload omits {@code logo_url}. */
    private static final String PUBLIC_ORGANIZATION_PATH = "/public/organizations/{slug}";

    /** Prefix identifying public routes under {@code /api/users}. */
    private static final String PUBLIC_PATH_PREFIX = "/public/";

    /** Prefix identifying inline data URLs. */
    private static final String DATA_IMAGE_PREFIX = "data:image/";

    /** Maximum raw download budget for a logo (512 KB). */
    private static final int MAX_LOGO_BYTES = 512 * 1024;

    /** Read buffer size for bounded logo stream downloads (8 KB). */
    private static final int STREAM_BUFFER_BYTES = 8 * 1024;

    /** Slash separator used when appending the validated relative URI. */
    private static final String SLASH = "/";

    /** Sentinel empty byte array returned when a body is missing or exceeds limits. */
    private static final byte[] EMPTY_BYTES = new byte[0];

    /** RestClient configured with {@code /api/users} base path. */
    private final RestClient client;

    /** Service token source for authenticated logo endpoints. */
    private final ServiceTokenProvider tokenProvider;

    /** Client properties carrying T01 scope and paths. */
    private final T01OrganizationClientProperties properties;

    /** Users-service client properties. */
    private final T01UsersClientProperties users;

    /** Gateway properties for origin validation. */
    private final T01ClientProperties gateway;

    // Resolves an organization logo via raw URL, public slug, or data URL.
    String resolveLogoDataUrl(
            final UUID organizationId, final String slug, final String rawLogoUrl) {
        String candidate = rawLogoUrl;
        if (!StringUtils.hasText(candidate) && StringUtils.hasText(slug)) {
            candidate = fetchPublicLogoUrl(slug, organizationId);
        }
        if (!StringUtils.hasText(candidate)) {
            return null;
        }
        final String trimmed = candidate.trim();
        if (trimmed.toLowerCase(Locale.ROOT).startsWith(DATA_IMAGE_PREFIX)) {
            return ReportLogoPng.toPngDataUrl(trimmed, organizationId);
        }
        final String relativeUri = T01LogoUriValidator.toValidatedRelativeUri(
                trimmed, users.getBasePath(), gateway, organizationId);
        return relativeUri == null ? null : downloadAndConvert(relativeUri, organizationId);
    }

    private String fetchPublicLogoUrl(final String slug, final UUID organizationId) {
        try {
            final T01OrganizationDto dto = client.get()
                    .uri(PUBLIC_ORGANIZATION_PATH, slug)
                    .retrieve()
                    .body(T01OrganizationDto.class);
            return dto == null || !StringUtils.hasText(dto.getLogoUrl()) ? null : dto.getLogoUrl().trim();
        } catch (RestClientException unavailable) {
            log.warn("T01 public org lookup failed for {} ({}): {}",
                    organizationId, slug, unavailable.getMessage());
            return null;
        }
    }

    private String downloadAndConvert(final String relativeUri, final UUID organizationId) {
        try {
            LogoDownload download = fetchLogo(relativeUri, organizationId);
            if (download.isUnauthorized() && !relativeUri.startsWith(PUBLIC_PATH_PREFIX)) {
                tokenProvider.invalidateForOrganization(
                        users.getAudience(), properties.getScope(), organizationId);
                download = fetchLogo(relativeUri, organizationId);
            }
            if (!download.isSuccess()) {
                log.warn("T01 logo download returned HTTP {} for org {}",
                        download.statusCode, organizationId);
                return null;
            }
            if (download.body == null || download.body.length == 0) {
                return null;
            }
            return ReportLogoPng.bytesToPngDataUrl(
                    download.body, download.contentType, organizationId);
        } catch (RestClientException | ServiceTokenException unavailable) {
            log.warn("T01 logo download failed for org {}: {}",
                    organizationId, unavailable.getMessage());
            return null;
        }
    }

    private LogoDownload fetchLogo(
            final String relativeUri, final UUID organizationId) {
        final RestClient.RequestHeadersSpec<?> requestSpec;
        if (relativeUri.startsWith(PUBLIC_PATH_PREFIX)) {
            requestSpec = client.get().uri(uriBuilder -> buildTargetUri(uriBuilder, relativeUri));
        } else {
            final String token = tokenProvider.tokenForOrganization(
                    users.getAudience(), properties.getScope(), organizationId);
            requestSpec = client.get()
                    .uri(uriBuilder -> buildTargetUri(uriBuilder, relativeUri))
                    .headers(headers -> headers.setBearerAuth(token));
        }
        return requestSpec.exchange((request, response) -> readLogoResponse(response));
    }

    private static URI buildTargetUri(final UriBuilder uriBuilder, final String relativeUri) {
        final String base = uriBuilder.build().toString();
        final String normalizedBase = base.endsWith(SLASH)
                ? base.substring(0, base.length() - 1) : base;
        return URI.create(normalizedBase + relativeUri);
    }

    private static LogoDownload readLogoResponse(
            final ClientHttpResponse response) throws IOException {
        final int status = response.getStatusCode().value();
        if (!response.getStatusCode().is2xxSuccessful()) {
            return new LogoDownload(status, null, null);
        }
        final long declaredLength = response.getHeaders().getContentLength();
        if (declaredLength > MAX_LOGO_BYTES) {
            return new LogoDownload(status, null, null);
        }
        final MediaType mediaType = response.getHeaders().getContentType();
        final String contentType = mediaType != null
                ? mediaType.getType() + SLASH + mediaType.getSubtype() : null;
        final byte[] boundedBody = readBoundedBytes(response.getBody());
        return new LogoDownload(status, contentType, boundedBody);
    }

    private static byte[] readBoundedBytes(final InputStream body) throws IOException {
        if (body == null) {
            return EMPTY_BYTES;
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] buffer = new byte[STREAM_BUFFER_BYTES];
        int total = 0;
        int read = body.read(buffer);
        while (read >= 0) {
            total += read;
            if (total > MAX_LOGO_BYTES) {
                return EMPTY_BYTES;
            }
            out.write(buffer, 0, read);
            read = body.read(buffer);
        }
        return out.toByteArray();
    }

    /** Outcome of a single bounded logo download attempt. */
    private static final class LogoDownload {

        /** HTTP response status code. */
        private final int statusCode;

        /** Normalized MIME type string, when present. */
        private final String contentType;

        /** Downloaded bytes within {@link #MAX_LOGO_BYTES}, or null if empty/oversized. */
        private final byte[] body;

        private LogoDownload(
                final int httpStatus, final String mimeType, final byte[] bytes) {
            this.statusCode = httpStatus;
            this.contentType = mimeType;
            this.body = bytes;
        }

        private boolean isUnauthorized() {
            return statusCode == HttpStatus.UNAUTHORIZED.value();
        }

        private boolean isSuccess() {
            return statusCode >= HttpStatus.OK.value()
                    && statusCode < HttpStatus.MULTIPLE_CHOICES.value();
        }
    }
}
