package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class BodySizeLimitFilterTest {

    private static final int MAX_BODY_SIZE_BYTES = 16 * 1024;

    private static final String MESSAGES_PATH = "/api/notifications/chat/channels/123/messages";

    private static final String SMALL_BODY_JSON = "{\"senderId\":\"a\",\"content\":\"hola\"}";

    private BodySizeLimitFilter filter;
    private HttpServletRequest request;
    private HttpServletResponse response;
    private FilterChain filterChain;
    private PrintWriter writer;

    private StringWriter written;

    @BeforeEach
    void setUp() throws IOException {
        filter = new BodySizeLimitFilter("/api/notifications/chat");
        request = mock(HttpServletRequest.class);
        response = mock(HttpServletResponse.class);
        filterChain = mock(FilterChain.class);
        written = new StringWriter();
        writer = new PrintWriter(written);
        when(response.getWriter()).thenReturn(writer);
    }

    private ServletInputStream toServletInputStream(final byte[] data) {
        final ByteArrayInputStream bais = new ByteArrayInputStream(data);
        return new ServletInputStream() {
            @Override
            public boolean isFinished() {
                return bais.available() == 0;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(final ReadListener readListener) {
            }

            @Override
            public int read() {
                return bais.read();
            }
        };
    }

    private static byte[] filled(final int size) {
        final byte[] data = new byte[size];
        Arrays.fill(data, (byte) 'a');
        return data;
    }

    private void givenPostToMessagesEndpoint() {
        when(request.getMethod()).thenReturn("POST");
        when(request.getRequestURI()).thenReturn(MESSAGES_PATH);
        when(request.getContextPath()).thenReturn("");
        when(request.getContentType()).thenReturn("application/json");
    }

    @Test
    void shouldRefuseANonJsonTypeBeforeReadingAnyByte() throws Exception {
        givenPostToMessagesEndpoint();
        when(request.getContentType()).thenReturn("multipart/form-data; boundary=x");
        when(request.getHeader("Content-Length")).thenReturn("10000");

        filter.doFilterInternal(request, response, filterChain);

        verify(response).setStatus(415);
        verify(response).setContentType("application/problem+json");
        verify(request, never()).getInputStream();
        verify(filterChain, never()).doFilter(any(), any());
        writer.flush();
        assertTrue(written.toString().contains("\"code\":\"UNSUPPORTED_MEDIA_TYPE\""));
        assertTrue(written.toString().contains("\"reason\":\"UNSUPPORTED_MEDIA_TYPE\""));
    }

    @Test
    void shouldRefuseAMalformedContentType() throws Exception {
        givenPostToMessagesEndpoint();
        when(request.getContentType()).thenReturn("not a media type");

        filter.doFilterInternal(request, response, filterChain);

        verify(response).setStatus(415);
        verify(filterChain, never()).doFilter(any(), any());
    }

    @Test
    void shouldIgnoreAPathParameterWhenMatchingTheEndpoint() throws Exception {
        givenPostToMessagesEndpoint();
        when(request.getRequestURI()).thenReturn(MESSAGES_PATH + ";x=1");
        when(request.getHeader("Content-Length")).thenReturn("20000");

        filter.doFilterInternal(request, response, filterChain);

        verify(response).setStatus(413);
    }

    @Test
    void shouldAcceptBodyExactlyAtTheLimit() throws Exception {
        final byte[] body = filled(MAX_BODY_SIZE_BYTES);
        givenPostToMessagesEndpoint();
        when(request.getHeader("Content-Length")).thenReturn(String.valueOf(MAX_BODY_SIZE_BYTES));
        when(request.getInputStream()).thenReturn(toServletInputStream(body));

        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain).doFilter(any(), eq(response));
        verify(response, never()).setStatus(413);
    }

    @Test
    void shouldRejectBodyLargerThanTheLimit() throws Exception {
        final byte[] body = filled(MAX_BODY_SIZE_BYTES + 1);
        givenPostToMessagesEndpoint();
        when(request.getHeader("Content-Length")).thenReturn(String.valueOf(MAX_BODY_SIZE_BYTES + 1));
        when(request.getInputStream()).thenReturn(toServletInputStream(body));

        filter.doFilterInternal(request, response, filterChain);

        verify(response).setStatus(413);
        verify(filterChain, never()).doFilter(any(), any());
        writer.flush();
        assertTrue(written.toString().contains("\"code\":\"PAYLOAD_TOO_LARGE\""));
        assertTrue(written.toString().contains("\"reason\":\"PAYLOAD_TOO_LARGE\""));
        assertTrue(written.toString().contains("\"maxBytes\":" + MAX_BODY_SIZE_BYTES));
    }

    @Test
    void shouldNotFilterOtherPaths() throws Exception {
        when(request.getMethod()).thenReturn("POST");
        when(request.getRequestURI()).thenReturn("/api/notifications/chat/other");
        when(request.getContextPath()).thenReturn("");

        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
    }

    @Test
    void shouldRejectChunkedBodyWithoutContentLength() throws Exception {
        final byte[] body = filled(MAX_BODY_SIZE_BYTES + 1);
        givenPostToMessagesEndpoint();
        when(request.getHeader("Content-Length")).thenReturn(null);
        when(request.getInputStream()).thenReturn(toServletInputStream(body));

        filter.doFilterInternal(request, response, filterChain);

        verify(response).setStatus(413);
        verify(filterChain, never()).doFilter(any(), any());
    }

    @Test
    void shouldStopReadingChunkedBodyOnceLimitIsExceeded() throws Exception {
        final byte[] body = filled(10 * 1024 * 1024);
        final CountingServletInputStream stream = new CountingServletInputStream(body);
        givenPostToMessagesEndpoint();
        when(request.getHeader("Content-Length")).thenReturn(null);
        when(request.getInputStream()).thenReturn(stream);

        filter.doFilterInternal(request, response, filterChain);

        verify(response).setStatus(413);
        verify(filterChain, never()).doFilter(any(), any());
        assertEquals(MAX_BODY_SIZE_BYTES + 1, stream.bytesRead(),
                "The filter must not buffer the whole oversized body");
    }

    @Test
    void shouldStillEnforceLimitWhenContentLengthIsMalformed() throws Exception {
        final byte[] body = filled(MAX_BODY_SIZE_BYTES + 1);
        givenPostToMessagesEndpoint();
        when(request.getHeader("Content-Length")).thenReturn("not-a-number");
        when(request.getInputStream()).thenReturn(toServletInputStream(body));

        filter.doFilterInternal(request, response, filterChain);

        verify(response).setStatus(413);
        verify(filterChain, never()).doFilter(any(), any());
    }

    @Test
    void shouldPassThroughBodyWithoutContentLengthAndKeepItReadable() throws Exception {
        final byte[] body = SMALL_BODY_JSON.getBytes(StandardCharsets.UTF_8);
        givenPostToMessagesEndpoint();
        when(request.getHeader("Content-Length")).thenReturn(null);
        when(request.getInputStream()).thenReturn(toServletInputStream(body));

        filter.doFilterInternal(request, response, filterChain);

        final ArgumentCaptor<HttpServletRequest> captor = ArgumentCaptor.forClass(HttpServletRequest.class);
        verify(filterChain).doFilter(captor.capture(), eq(response));
        verify(response, never()).setStatus(413);

        final String forwarded = new String(captor.getValue().getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(SMALL_BODY_JSON, forwarded);
    }

    /**
     * Counts the bytes the filter actually pulls from the request stream.
     */
    private static final class CountingServletInputStream extends ServletInputStream {

        private final ByteArrayInputStream delegate;
        private int bytesRead;

        private CountingServletInputStream(final byte[] data) {
            this.delegate = new ByteArrayInputStream(data);
        }

        @Override
        public int read() {
            final int value = delegate.read();
            if (value >= 0) {
                bytesRead++;
            }
            return value;
        }

        @Override
        public int read(final byte[] buffer, final int offset, final int length) {
            final int count = delegate.read(buffer, offset, length);
            if (count > 0) {
                bytesRead += count;
            }
            return count;
        }

        @Override
        public boolean isFinished() {
            return delegate.available() == 0;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(final ReadListener readListener) {
        }

        private int bytesRead() {
            return bytesRead;
        }
    }
}
