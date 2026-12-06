package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.CloneCourseCohortResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortResponseDto;
import ar.edu.utn.frc.tup.p4.security.AgentContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AgentCohortResponseAdviceTest {

    private final AgentCohortResponseAdvice advice = new AgentCohortResponseAdvice();

    @AfterEach
    void clear() {
        AgentContext.clear();
    }

    private Object write(Object body) {
        return advice.beforeBodyWrite(body, null, null, null, null, null);
    }

    @Test
    void removesTheInvitationCodeFromACohortServedToAnAgent() {
        AgentContext.set("claude-code");
        CourseCohortResponseDto cohort = new CourseCohortResponseDto();
        cohort.setInvitationCode("PIV-2026");

        write(cohort);

        assertNull(cohort.getInvitationCode());
    }

    @Test
    void removesItFromListsPagesAndCollections() {
        AgentContext.set("claude-code");
        CourseCohortItemResponseDto first = new CourseCohortItemResponseDto();
        first.setInvitationCode("A");
        CourseCohortItemResponseDto second = new CourseCohortItemResponseDto();
        second.setInvitationCode("B");
        CourseCohortItemResponseDto third = new CourseCohortItemResponseDto();
        third.setInvitationCode("C");
        CourseCohortPageResponseDto page = new CourseCohortPageResponseDto();
        page.setContent(List.of(first, second));

        write(page);
        write(List.of(third));

        assertNull(first.getInvitationCode());
        assertNull(second.getInvitationCode());
        assertNull(third.getInvitationCode());
    }

    @Test
    void removesItFromTheCohortOfACloneServedToAnAgent() {
        AgentContext.set("claude-code");
        CourseCohortResponseDto cohort = new CourseCohortResponseDto();
        cohort.setInvitationCode("PIV-2027");
        CloneCourseCohortResponseDto clone = new CloneCourseCohortResponseDto();
        clone.setCohort(cohort);

        write(clone);
        write(new CloneCourseCohortResponseDto());

        assertNull(cohort.getInvitationCode());
    }

    @Test
    void keepsTheInvitationCodeForHumans() {
        CourseCohortResponseDto cohort = new CourseCohortResponseDto();
        cohort.setInvitationCode("PIV-2026");

        write(cohort);

        assertEquals("PIV-2026", cohort.getInvitationCode());
    }

    @Test
    void ignoresBodiesThatAreNotCohorts() {
        AgentContext.set("claude-code");

        assertEquals("x", write("x"));
        assertNull(write(null));
    }
}
