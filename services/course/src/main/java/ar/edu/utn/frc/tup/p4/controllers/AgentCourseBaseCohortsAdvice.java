package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.security.AgentContext;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Narrows a course base's cohort list to those taught by the agent's professor.
 * This prevents enumeration of other cohorts; human responses are unchanged.
 */
@RestControllerAdvice(assignableTypes = CourseBasesApiController.class)
public final class AgentCourseBaseCohortsAdvice implements ResponseBodyAdvice<Object> {

    /** Handler method whose body is narrowed. */
    private static final String LIST_COHORTS = "getCourseBaseCohorts";

    /** Cohort staff lookups. */
    private final CourseCohortProfessorRepository professors;

    /** Identity of the caller. */
    private final CurrentUserProvider currentUser;

    /**
     * Creates the advice.
     *
     * @param professorRepository cohort staff lookups
     * @param currentUserProvider identity of the caller
     */
    public AgentCourseBaseCohortsAdvice(CourseCohortProfessorRepository professorRepository,
            CurrentUserProvider currentUserProvider) {
        this.professors = professorRepository;
        this.currentUser = currentUserProvider;
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return returnType.getMethod() != null && LIST_COHORTS.equals(returnType.getMethod().getName());
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
            Class<? extends HttpMessageConverter<?>> selectedConverterType, ServerHttpRequest request,
            ServerHttpResponse response) {
        if (!AgentContext.isAgent() || !(body instanceof List<?> items)) {
            return body;
        }
        List<CourseCohortItemResponseDto> cohorts = items.stream()
                .filter(CourseCohortItemResponseDto.class::isInstance)
                .map(CourseCohortItemResponseDto.class::cast)
                .toList();
        if (cohorts.isEmpty()) {
            return cohorts;
        }
        Set<UUID> taught = Set.copyOf(professors.findCohortIdsTaughtBy(currentUser.getUserId(),
                cohorts.stream().map(CourseCohortItemResponseDto::getId).collect(Collectors.toSet())));
        return cohorts.stream().filter(cohort -> taught.contains(cohort.getId())).toList();
    }
}
