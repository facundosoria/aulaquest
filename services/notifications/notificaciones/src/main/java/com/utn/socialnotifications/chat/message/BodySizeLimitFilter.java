package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.web.ChatProblems;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import com.utn.socialnotifications.common.web.Problems;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

/**
 * Rejects message bodies larger than 16 KB for the message creation endpoint.
 *
 * <p>The limit leaves room for the longest message the business rule allows: 2000 UTF-16 units
 * ({@link TextOnlyFilter#MAX_LENGTH}, what an HTML {@code maxlength} counts too), at most 3 bytes each
 * in UTF-8, plus the JSON around them and the mentions. At 4 KB a message of 2000 characters such as
 * "€" was refused as too large while still inside the character limit.</p>
 *
 * <p>The body is never buffered beyond the limit: at most {@value #READ_LIMIT_BYTES} bytes are
 * pulled from the request stream before the request is rejected with 413, so an oversized chunked
 * body cannot be used to exhaust memory. A declared {@code Content-Length} above the limit is
 * rejected without reading the body at all.
 */
@Component
@Order(1)
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class BodySizeLimitFilter extends OncePerRequestFilter {

    /**
     * Maximum accepted body size in bytes.
     */
    private static final int MAX_BODY_SIZE_BYTES = 16 * 1024;

    /**
     * Bytes read at most from the request stream: the limit plus one, enough to detect an overrun.
     */
    private static final int READ_LIMIT_BYTES = MAX_BODY_SIZE_BYTES + 1;

    /**
     * Detail of a body over the limit.
     */
    private static final String TOO_LARGE_DETAIL = "The message body is too large.";

    /**
     * Request method the send path uses.
     */
    private static final String METHOD_POST = "POST";

    /**
     * Header carrying the declared body size.
     */
    private static final String HEADER_CONTENT_LENGTH = "Content-Length";

    /**
     * Sentinel for an absent or unparsable {@code Content-Length}.
     */
    private static final long LENGTH_UNKNOWN = -1L;

    /**
     * Message creation endpoint path, built from the configured chat prefix. It is not a constant
     * because the prefix is not: written literally, this filter would quietly stop matching the send
     * path the day the prefix moves, and a body limit that matches nothing fails open.
     */
    private final Pattern messagesEndpoint;

    /**
     * Creates the filter.
     *
     * @param apiPath prefix the chat endpoints hang from.
     */
    public BodySizeLimitFilter(@Value("${app.chat.api-path:/api/notifications/chat}") final String apiPath) {
        this.messagesEndpoint = Pattern.compile(Pattern.quote(apiPath) + "/(channels/[^/]+/)?messages");
    }

    @Override
    protected boolean shouldNotFilter(final HttpServletRequest request) {
        final String method = request.getMethod();
        return !METHOD_POST.equalsIgnoreCase(method)
                || !messagesEndpoint.matcher(UrlPathHelper.defaultInstance.getPathWithinApplication(request))
                        .matches();
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request,
                                    final HttpServletResponse response,
                                    final FilterChain filterChain) throws ServletException, IOException {
        if (shouldNotFilter(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        if (!isJson(request.getContentType())) {
            reject(request, response, NotificationsErrorCode.UNSUPPORTED_MEDIA_TYPE,
                    "Only application/json is accepted.");
            return;
        }

        if (declaredLength(request) > MAX_BODY_SIZE_BYTES) {
            reject(request, response, NotificationsErrorCode.PAYLOAD_TOO_LARGE, TOO_LARGE_DETAIL);
            return;
        }

        final byte[] body = readBounded(request.getInputStream());
        if (body.length > MAX_BODY_SIZE_BYTES) {
            reject(request, response, NotificationsErrorCode.PAYLOAD_TOO_LARGE, TOO_LARGE_DETAIL);
            return;
        }

        filterChain.doFilter(new CachedBodyHttpServletRequest(request, body), response);
    }

    /**
     * Reads the declared body size, treating an absent or malformed header as unknown so that the
     * bounded read stays authoritative instead of trusting unparsable input.
     *
     * @param request the request being filtered
     * @return the declared length, or {@value #LENGTH_UNKNOWN} when it cannot be trusted
     */
    private long declaredLength(final HttpServletRequest request) {
        final String header = request.getHeader(HEADER_CONTENT_LENGTH);
        if (header == null) {
            return LENGTH_UNKNOWN;
        }
        try {
            return Long.parseLong(header.trim());
        } catch (NumberFormatException ex) {
            return LENGTH_UNKNOWN;
        }
    }

    /**
     * Reads at most {@value #READ_LIMIT_BYTES} bytes from the request stream and stops as soon as
     * that many bytes are available, so an oversized body is never fully buffered.
     *
     * @param inputStream the request body stream
     * @return the bytes read, exactly {@value #READ_LIMIT_BYTES} long when the body is oversized
     * @throws IOException when the stream cannot be read
     */
    private byte[] readBounded(final ServletInputStream inputStream) throws IOException {
        final byte[] buffer = new byte[READ_LIMIT_BYTES];
        int total = 0;
        while (total < buffer.length) {
            final int read = inputStream.read(buffer, total, buffer.length - total);
            if (read < 0) {
                return Arrays.copyOf(buffer, total);
            }
            total += read;
        }
        return buffer;
    }

    /**
     * Only JSON is accepted. The type is checked before any byte of the body is read, so an upload
     * is refused with 415 whatever its size.
     *
     * @param contentType the declared content type, possibly null or malformed
     * @return true when the type is application/json or a JSON subtype
     */
    private boolean isJson(final String contentType) {
        if (contentType == null) {
            return false;
        }
        try {
            return MediaType.APPLICATION_JSON.isCompatibleWith(MediaType.parseMediaType(contentType));
        } catch (InvalidMediaTypeException ex) {
            return false;
        }
    }

    private void reject(final HttpServletRequest request, final HttpServletResponse response,
                        final NotificationsErrorCode code, final String detail) throws IOException {
        Problems problem = Problems.of(code).detail(detail).legacy(ChatProblems.REASON, code.name());
        if (code == NotificationsErrorCode.PAYLOAD_TOO_LARGE) {
            problem.params(Map.of("maxBytes", MAX_BODY_SIZE_BYTES));
        }
        Problems.write(problem.build(request), response);
    }

    /**
     * Request wrapper replaying an already bounded body to the rest of the chain.
     */
    private static final class CachedBodyHttpServletRequest extends HttpServletRequestWrapper {

        /**
         * Bounded body bytes.
         */
        private final byte[] cachedBody;

        private CachedBodyHttpServletRequest(final HttpServletRequest request, final byte[] body) {
            super(request);
            this.cachedBody = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            return new CachedBodyServletInputStream(cachedBody);
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }

    /**
     * Servlet input stream replaying the bounded body.
     */
    private static final class CachedBodyServletInputStream extends ServletInputStream {

        /**
         * Replay stream over the cached body.
         */
        private final ByteArrayInputStream inputStream;

        private CachedBodyServletInputStream(final byte[] cachedBody) {
            this.inputStream = new ByteArrayInputStream(cachedBody);
        }

        @Override
        public boolean isFinished() {
            return inputStream.available() == 0;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(final ReadListener readListener) {
            // The body is already bounded and fully replayable, so no async notification is needed.
        }

        @Override
        public int read() {
            return inputStream.read();
        }

        @Override
        public int read(final byte[] buffer, final int offset, final int length) {
            return inputStream.read(buffer, offset, length);
        }
    }
}
