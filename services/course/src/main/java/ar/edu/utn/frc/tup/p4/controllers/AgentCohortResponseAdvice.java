package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.CloneCourseCohortResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortResponseDto;
import ar.edu.utn.frc.tup.p4.security.AgentContext;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import java.util.Collection;

/**
 * Removes the cohort invitation code from cohort responses served to an agent.
 * The code enrols a student, so an agent must never read it.
 * Human responses are not touched.
 */
@RestControllerAdvice
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class AgentCohortResponseAdvice implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
            Class<? extends HttpMessageConverter<?>> selectedConverterType, ServerHttpRequest request,
            ServerHttpResponse response) {
        if (AgentContext.isAgent()) {
            strip(body);
        }
        return body;
    }

    private static void strip(Object body) {
        if (body instanceof CourseCohortResponseDto cohort) {
            cohort.setInvitationCode(null);
        } else if (body instanceof CloneCourseCohortResponseDto clone) {
            strip(clone.getCohort());
        } else if (body instanceof CourseCohortItemResponseDto item) {
            item.setInvitationCode(null);
        } else if (body instanceof CourseCohortPageResponseDto page && page.getContent() != null) {
            page.getContent().forEach(AgentCohortResponseAdvice::strip);
        } else if (body instanceof Collection<?> items) {
            items.forEach(AgentCohortResponseAdvice::strip);
        }
    }
}
