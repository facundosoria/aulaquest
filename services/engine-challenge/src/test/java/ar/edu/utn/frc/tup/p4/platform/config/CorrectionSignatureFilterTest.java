package ar.edu.utn.frc.tup.p4.platform.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory;
import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

/** Verifies fail-closed HMAC authentication over exact callback bytes. */
class CorrectionSignatureFilterTest {

    private static final String SECRET = "local-correction-secret";
    private static final String CALLBACK_PATH = "/api/intentos/attempt-42/resultado";

    private final ProblemDetailsFactory problems = mock(ProblemDetailsFactory.class);
    private final FilterChain chain = mock(FilterChain.class);
    private final CorrectionSignatureFilter filter = new CorrectionSignatureFilter(problems);

    @BeforeEach
    void configureFilter() {
        ReflectionTestUtils.setField(filter, "attemptsPath", "/api/intentos");
        ReflectionTestUtils.setField(filter, "callbackSecret", SECRET);
    }

    @Test
    void bypassesRequestsOutsideTheCorrectionCallbackRoute() throws Exception {
        MockHttpServletRequest request = request("GET", CALLBACK_PATH, "{}");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
    }

    @Test
    void failsClosedWhenTheSecretOrSignatureIsMissing() throws Exception {
        ReflectionTestUtils.setField(filter, "callbackSecret", "");
        MockHttpServletRequest request = request("POST", CALLBACK_PATH, "{}");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, chain);

        verify(chain, never()).doFilter(any(), any());
        verify(problems).write(
                response,
                request,
                HttpStatus.UNAUTHORIZED,
                "signature-invalid",
                "Invalid callback signature",
                "The correction callback does not contain a valid HMAC signature.",
                EngineErrorCode.ENGINE_CALLBACK_SIGNATURE_INVALID);
    }

    @Test
    void authenticatesAndReplaysTheExactSignedBody() throws Exception {
        String body = "{\"score\":7.50,\"feedback\":\"ok\"}";
        MockHttpServletRequest request = request("POST", CALLBACK_PATH, body);
        request.addHeader("X-Correction-Signature", signature(body));
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, chain);

        ArgumentCaptor<ServletRequest> forwarded = ArgumentCaptor.forClass(ServletRequest.class);
        verify(chain).doFilter(forwarded.capture(), any());
        assertThat(forwarded.getValue().getInputStream().readAllBytes())
                .isEqualTo(body.getBytes(StandardCharsets.UTF_8));
        verify(problems, never()).write(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void rejectsAValidSignatureForDifferentSerializedBytes() throws Exception {
        String signed = "{\"score\":7.5}";
        MockHttpServletRequest request = request("POST", CALLBACK_PATH, "{ \"score\": 7.5 }");
        request.addHeader("X-Correction-Signature", signature(signed));

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        verify(chain, never()).doFilter(any(), any());
        verify(problems).write(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void rejectsNonHexSignatureStringWithoutThrowing() throws Exception {
        MockHttpServletRequest request = request("POST", CALLBACK_PATH, "{}");
        request.addHeader("X-Correction-Signature", "zz-not-hex");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, chain);

        verify(chain, never()).doFilter(any(), any());
        verify(problems).write(
                response,
                request,
                HttpStatus.UNAUTHORIZED,
                "signature-invalid",
                "Invalid callback signature",
                "The correction callback does not contain a valid HMAC signature.",
                EngineErrorCode.ENGINE_CALLBACK_SIGNATURE_INVALID);
    }

    @Test
    void cachedBodyRequestReplaysInputStreamAndReaderCorrectly() throws Exception {
        String body = "{\"score\":100}";
        MockHttpServletRequest request = request("POST", CALLBACK_PATH, body);
        request.addHeader("X-Correction-Signature", signature(body));
        MockHttpServletResponse response = new MockHttpServletResponse();

        org.mockito.ArgumentCaptor<jakarta.servlet.ServletRequest> captor =
                org.mockito.ArgumentCaptor.forClass(jakarta.servlet.ServletRequest.class);

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(captor.capture(), any());
        jakarta.servlet.ServletRequest wrappedRequest = captor.getValue();
        org.assertj.core.api.Assertions.assertThat(wrappedRequest).isNotNull();

        jakarta.servlet.ServletInputStream inputStream = wrappedRequest.getInputStream();
        org.assertj.core.api.Assertions.assertThat(inputStream.isReady()).isTrue();
        org.assertj.core.api.Assertions.assertThat(inputStream.isFinished()).isFalse();

        byte[] readBytes = inputStream.readAllBytes();
        org.assertj.core.api.Assertions.assertThat(new String(readBytes, StandardCharsets.UTF_8)).isEqualTo(body);
        org.assertj.core.api.Assertions.assertThat(inputStream.isFinished()).isTrue();

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> inputStream.setReadListener(null))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessage("Lectura asíncrona no soportada");

        try (java.io.BufferedReader reader = wrappedRequest.getReader()) {
            String line = reader.readLine();
            org.assertj.core.api.Assertions.assertThat(line).isEqualTo(body);
        }
    }

    @Test
    void rejectsUnsignedCallbackUnderContextPath() throws Exception {
        MockHttpServletRequest request = request("POST", "/motor" + CALLBACK_PATH, "{}");
        request.setContextPath("/motor");
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        verify(chain, never()).doFilter(any(), any());
        verify(problems).write(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void rejectsMissingSignatureWithoutReadingBody() throws Exception {
        MockHttpServletRequest request = spy(request("POST", CALLBACK_PATH, "{}"));
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        verify(request, never()).getInputStream();
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void rejectsOversizedBodyWithoutContentLength() throws Exception {
        MockHttpServletRequest request = spy(request("POST", CALLBACK_PATH, "x".repeat(1_048_577)));
        doReturn(-1).when(request).getContentLength();
        request.addHeader("X-Correction-Signature", signature("{}"));
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        verify(chain, never()).doFilter(any(), any());
        verify(problems).write(any(), any(), eq(HttpStatus.PAYLOAD_TOO_LARGE),
                any(), any(), any(), eq(EngineErrorCode.BAD_REQUEST));
    }

    private MockHttpServletRequest request(String method, String path, String body) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    private String signature(String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    }
}
