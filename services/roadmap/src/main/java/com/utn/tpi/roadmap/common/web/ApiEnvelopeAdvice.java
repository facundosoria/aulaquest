package com.utn.tpi.roadmap.common.web;

import lombok.NoArgsConstructor;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.Page;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * Envuelve las respuestas exitosas de Roadmap ({@link ApiEnvelope} o, para
 * una {@link Page}, {@link PaginatedEnvelope}). Los errores no la tocan.
 */
@RestControllerAdvice(basePackages = "com.utn.tpi.roadmap.controllers")
@NoArgsConstructor
public final class ApiEnvelopeAdvice implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        Class<?> type = returnType.getParameterType();
        return !returnType.hasMethodAnnotation(RawResponse.class)
                && !ApiEnvelope.class.isAssignableFrom(type)
                && !PaginatedEnvelope.class.isAssignableFrom(type)
                && !void.class.equals(type)
                && !Void.class.equals(type);
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
                                  Class<? extends HttpMessageConverter<?>> selectedConverterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (body == null) {
            return null;
        }
        if (body instanceof Page<?> page) {
            return PaginatedEnvelope.of(page);
        }
        return ApiEnvelope.ok(body);
    }
}
