package com.utn.socialnotifications.common.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.test.web.servlet.MockMvc;
import com.utn.socialnotifications.support.WireMockMvc;

class RequestLogFilterTest {

    private final MockMvc mvc = WireMockMvc.standalone(new MdcEchoController())
            .addFilters(new RequestLogFilter())
            .build();

    @Test
    void putsValidRequestIdIntoMdcDuringTheRequest() throws Exception {
        mvc.perform(get("/echo").param("key", "requestId").header("X-Request-Id", "abc-123"))
                .andExpect(status().isOk())
                .andExpect(content().string("abc-123"));
    }

    @Test
    void skipsRequestIdThatDoesNotMatchPattern() throws Exception {
        mvc.perform(get("/echo").param("key", "requestId").header("X-Request-Id", "no spaces allowed"))
                .andExpect(status().isOk())
                .andExpect(content().string(""));
    }

    @Test
    void putsValidTraceIdFromTraceparentIntoMdc() throws Exception {
        mvc.perform(get("/echo").param("key", "traceId")
                        .header("traceparent", "00-0123456789abcdef0123456789abcdef-0123456789abcdef-01"))
                .andExpect(status().isOk())
                .andExpect(content().string("0123456789abcdef0123456789abcdef"));
    }

    @Test
    void keepsTheIncomingTraceAndCreatesItsOwnSpan() throws Exception {
        mvc.perform(get("/echo").param("key", "parent_span_id")
                        .header("traceparent", "00-0123456789abcdef0123456789abcdef-0123456789abcdef-01"))
                .andExpect(status().isOk())
                .andExpect(content().string("0123456789abcdef"));

        mvc.perform(get("/echo").param("key", "span_id")
                        .header("traceparent", "00-0123456789abcdef0123456789abcdef-0123456789abcdef-01"))
                .andExpect(status().isOk());
        assertNotNull(MdcEchoController.LAST_SPAN.get());
        assertEquals(16, MdcEchoController.LAST_SPAN.get().length());
    }

    @Test
    void clearsMdcAfterTheRequest() throws Exception {
        mvc.perform(get("/echo").param("key", "requestId").header("X-Request-Id", "abc-123"))
                .andExpect(status().isOk());
        assertNull(MDC.get("requestId"));
        assertNull(MDC.get("traceId"));
        assertNull(MDC.get("request_id"));
        assertNull(MDC.get("trace_id"));
        assertNull(MDC.get("span_id"));
        assertNull(MDC.get("parent_span_id"));
    }

    @RestController
    static final class MdcEchoController {

        static final AtomicReference<String> LAST_SPAN = new AtomicReference<>();

        @GetMapping("/echo")
        String echo(@RequestParam(name = "key", defaultValue = "requestId") final String key) {
            if ("span_id".equals(key)) {
                LAST_SPAN.set(MDC.get(key));
            }
            String value = MDC.get(key);
            return value == null ? "" : value;
        }
    }
}