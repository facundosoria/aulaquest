package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;

import org.springframework.core.MethodParameter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpHeaders;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;

/** Limits streamed batch bodies before Jackson materializes their object graphs. */
@ControllerAdvice(assignableTypes = AssessmentBatchController.class)
@EnableConfigurationProperties(AssessmentIngestionProperties.class)
public final class AssessmentBatchBodyLimitAdvice extends RequestBodyAdviceAdapter {

    /** Configured maximum request body bytes from the CON-204 batch limit. */
    private final long maxBodyBytes;

    /**
     * Creates the body limit advice.
     *
     * @param ingestionProperties configured CON-204 limits
     */
    public AssessmentBatchBodyLimitAdvice(AssessmentIngestionProperties ingestionProperties) {
        this.maxBodyBytes = ingestionProperties.maxBatchBytes();
    }

    @Override
    public boolean supports(MethodParameter methodParameter, Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        return AssessmentBatch.class.equals(methodParameter.getParameterType());
    }

    @Override
    public HttpInputMessage beforeBodyRead(HttpInputMessage inputMessage, MethodParameter parameter,
            Type targetType, Class<? extends HttpMessageConverter<?>> converterType) {
        InputStream boundedBody;
        try {
            boundedBody = new LimitedBodyInputStream(inputMessage.getBody(), maxBodyBytes);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not open assessment request body", exception);
        }
        return new HttpInputMessage() {
            @Override
            public InputStream getBody() throws IOException {
                return boundedBody;
            }

            @Override
            public HttpHeaders getHeaders() {
                return inputMessage.getHeaders();
            }
        };
    }

    /** Counts message-converter reads and aborts when the configured limit is passed. */
    private static final class LimitedBodyInputStream extends FilterInputStream {

        /** Maximum number of bytes allowed from the underlying request stream. */
        private final long maxBytes;
        /** Number of bytes already consumed by the message converter. */
        private long bytesRead;

        private LimitedBodyInputStream(InputStream input, long limit) {
            super(input);
            this.maxBytes = limit;
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value != -1) {
                recordBytes(1);
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int value = super.read(buffer, offset, length);
            if (value > 0) {
                recordBytes(value);
            }
            return value;
        }

        private void recordBytes(int count) throws AssessmentRequestBodyTooLargeException {
            bytesRead += count;
            if (bytesRead > maxBytes) {
                throw new AssessmentRequestBodyTooLargeException();
            }
        }
    }
}
