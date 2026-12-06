package ar.edu.utn.frc.tup.p4.platform.config;

import ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory;
import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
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
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * HMAC callback directo por red interna, nunca vía gateway (G09-HU03).
 * La firma cubre los bytes exactos del cuerpo HTTP.
 */
@Component
@RequiredArgsConstructor
public final class CorrectionSignatureFilter extends OncePerRequestFilter {

    /** Maximum buffered callback size, including requests without Content-Length. */
    private static final int MAX_BODY_BYTES = 1_048_576;

    /** HMAC algorithm agreed with the corrector. */
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    /** Header carrying the hexadecimal signature. */
    private static final String SIGNATURE_HEADER = "X-Correction-Signature";

    /** Incident logged when a callback is rejected. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CorrectionSignatureFilter.class);

    /** Shared RFC 9457 response writer. */
    private final ProblemDetailsFactory problemDetailsFactory;

    /** Base path of the attempt routes. */
    @Value("${app.api.attempts-path}")
    private String attemptsPath;

    /** Shared secret with the corrector; empty means fail-closed. */
    @Value("${app.correction.callback-secret:}")
    private String callbackSecret;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI().substring(request.getContextPath().length());
        return !("POST".equalsIgnoreCase(request.getMethod())
                && uri.startsWith(attemptsPath + "/")
                && uri.endsWith("/resultado"));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String providedSignature = request.getHeader(SIGNATURE_HEADER);

        if (!StringUtils.hasText(callbackSecret)
                || !StringUtils.hasText(providedSignature)) {
            LOGGER.warn("CALLBACK_INVALID_SIGNATURE attemptId={}",
                    resolveAttemptId(request));
            writeUnauthorized(request, response);
            return;
        }

        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            problemDetailsFactory.write(response, request, HttpStatus.PAYLOAD_TOO_LARGE,
                    "callback-too-large", "Callback body too large", "The correction callback exceeds the body limit.",
                    EngineErrorCode.BAD_REQUEST);
            return;
        }
        if (!isValidSignature(body, providedSignature)) {
            writeUnauthorized(request, response);
            return;
        }
        filterChain.doFilter(new CachedBodyRequest(request, body), response);
    }

    private boolean isValidSignature(byte[] body, String providedSignature) {
        byte[] provided;
        try {
            provided = HexFormat.of().parseHex(providedSignature);
        } catch (IllegalArgumentException exception) {
            return false;
        }
        return MessageDigest.isEqual(computeSignature(body), provided);
    }

    private byte[] computeSignature(byte[] body) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(callbackSecret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            return mac.doFinal(body);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("No se pudo calcular la firma del callback", exception);
        }
    }

    private String resolveAttemptId(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String[] segments = uri.split("/");
        String candidate = segments.length >= 2 ? segments[segments.length - 2] : "";
        // Unsigned input: log it only when it is a real identifier.
        try {
            return java.util.UUID.fromString(candidate).toString();
        } catch (IllegalArgumentException notAnId) {
            return "desconocido";
        }
    }

    private void writeUnauthorized(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problemDetailsFactory.write(
                response,
                request,
                HttpStatus.UNAUTHORIZED,
                "signature-invalid",
                "Invalid callback signature",
                "The correction callback does not contain a valid HMAC signature.",
                EngineErrorCode.ENGINE_CALLBACK_SIGNATURE_INVALID);
    }

    /**
     * Request wrapper that replays the bytes read by the filter, so the
     * controller can still bind the callback body after the HMAC check.
     */
    private static final class CachedBodyRequest extends HttpServletRequestWrapper {

        /** Body bytes already read from the original request. */
        private final byte[] body;

        CachedBodyRequest(HttpServletRequest request, byte[] bodyBytes) {
            super(request);
            this.body = bodyBytes.clone();
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream source = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public int read() {
                    return source.read();
                }

                @Override
                public boolean isFinished() {
                    return source.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener readListener) {
                    throw new UnsupportedOperationException("Lectura asíncrona no soportada");
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}
