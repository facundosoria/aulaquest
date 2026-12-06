package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.security.AgentContext;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentCourseBaseCohortsAdviceTest {

    private static final UUID CALLER = UUID.randomUUID();

    private final CourseCohortProfessorRepository professors = mock(CourseCohortProfessorRepository.class);
    private final CurrentUserProvider currentUser = mock(CurrentUserProvider.class);
    private final AgentCourseBaseCohortsAdvice advice = new AgentCourseBaseCohortsAdvice(professors, currentUser);

    @AfterEach
    void clear() {
        AgentContext.clear();
    }

    private static CourseCohortItemResponseDto item(UUID id) {
        CourseCohortItemResponseDto item = new CourseCohortItemResponseDto();
        item.setId(id);
        return item;
    }

    private Object write(Object body) {
        return advice.beforeBodyWrite(body, null, null, null, null, null);
    }

    @Test
    void anAgentOnlySeesTheCohortsItTeaches() {
        AgentContext.set("claude-code");
        UUID mine = UUID.randomUUID();
        UUID theirs = UUID.randomUUID();
        when(currentUser.getUserId()).thenReturn(CALLER);
        when(professors.findCohortIdsTaughtBy(any(), any())).thenReturn(List.of(mine));

        Object written = write(List.of(item(mine), item(theirs)));

        assertEquals(Set.of(mine), ((List<?>) written).stream()
                .map(o -> ((CourseCohortItemResponseDto) o).getId()).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void anAgentWithNoCohortsGetsAnEmptyListWithoutAQuery() {
        AgentContext.set("claude-code");

        assertTrue(((List<?>) write(List.of())).isEmpty());
        verifyNoInteractions(professors);
    }

    @Test
    void aHumanSeesEveryCohortOfTheCourseBase() {
        List<CourseCohortItemResponseDto> all = List.of(item(UUID.randomUUID()), item(UUID.randomUUID()));

        assertSame(all, write(all));
        verifyNoInteractions(professors);
    }

    @Test
    void itOnlyAppliesToTheCourseBaseCohortListing() throws Exception {
        MethodParameter listing = new MethodParameter(
                CourseBasesApiController.class.getMethod("getCourseBaseCohorts", UUID.class), -1);
        MethodParameter other = new MethodParameter(
                CourseBasesApiController.class.getMethod("getCourseBaseById", UUID.class), -1);

        assertTrue(advice.supports(listing, null));
        assertFalse(advice.supports(other, null));
    }
}
