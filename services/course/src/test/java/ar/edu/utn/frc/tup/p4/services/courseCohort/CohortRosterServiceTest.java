package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CohortGroupDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantRoleDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortRosterStudentStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortStudentRosterDto;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The agent roster is a server-side projection of the participants list: students, name and status only. */
class CohortRosterServiceTest {

    private static final UUID COHORT = UUID.randomUUID();

    private final CohortParticipantService participants = mock(CohortParticipantService.class);

    private final CohortRosterService service = new CohortRosterService(participants);

    private final ObjectMapper mapper = new ObjectMapper();

    private static CohortParticipantDto participant(CohortParticipantRoleDto role, String first, String last,
                                                    String status) {
        CohortParticipantDto dto = new CohortParticipantDto();
        dto.setId(UUID.randomUUID());
        dto.setUserId(UUID.randomUUID());
        dto.setFirstName(first);
        dto.setLastName(last);
        dto.setFullName(first == null ? null : first + " " + last);
        dto.setEmail((first == null ? "nobody" : first.toLowerCase()) + "@frc.utn.edu.ar");
        dto.setStudentNumber("legajo-" + first);
        dto.setRole(role);
        dto.setStatus(status);
        dto.setGroupId(UUID.randomUUID());
        dto.setGroupName("Group A");
        dto.setGroups(List.of(new CohortGroupDto().name("Group A")));
        dto.setLastConnectionDatetime(OffsetDateTime.now());
        dto.setEnrolledDatetime(OffsetDateTime.now());
        return dto;
    }

    private void given(List<CohortParticipantDto> rows, long total) {
        when(participants.getParticipants(eq(COHORT), any(), any()))
                .thenReturn(new PageImpl<>(rows, PageRequest.of(0, CohortRosterService.MAX_STUDENTS), total));
    }

    @Test
    void asksTheParticipantsListForStudentsOnlyOrderedByNameAndCapped() {
        given(List.of(), 0);

        service.roster(COHORT);

        ArgumentCaptor<CohortParticipantQuery> query = ArgumentCaptor.forClass(CohortParticipantQuery.class);
        ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(participants).getParticipants(eq(COHORT), query.capture(), page.capture());
        assertThat(query.getValue().role()).isEqualTo("STUDENT");
        assertThat(query.getValue().sort()).isEqualTo("NAME");
        assertThat(query.getValue().search()).isNull();
        assertThat(query.getValue().groupId()).isNull();
        assertThat(query.getValue().statuses()).containsExactlyInAnyOrder("PENDING", "VALIDATED", "REJECTED",
                "WITHDRAWN");
        assertThat(page.getValue().getPageNumber()).isZero();
        assertThat(page.getValue().getPageSize()).isEqualTo(200);
    }

    @Test
    void projectsEachStudentToExactlyNameAndStatusAndDropsTeachers() throws Exception {
        given(List.of(
                participant(CohortParticipantRoleDto.STUDENT, "Ana", "Lopez", "VALIDATED"),
                participant(CohortParticipantRoleDto.PROFESSOR, "Pablo", "Profe", "ACTIVE"),
                participant(CohortParticipantRoleDto.STUDENT, "Bruno", "Diaz", "PENDING")), 3);

        CohortStudentRosterDto roster = service.roster(COHORT);
        JsonNode json = mapper.readTree(mapper.writeValueAsString(roster));

        assertThat(fieldNames(json)).containsExactlyInAnyOrder("students", "total", "truncated");
        assertThat(json.get("students")).hasSize(2);
        for (JsonNode student : json.get("students")) {
            assertThat(fieldNames(student)).containsExactlyInAnyOrder("name", "status");
        }
        assertThat(json.at("/students/0/name").asText()).isEqualTo("Ana Lopez");
        assertThat(json.at("/students/0/status").asText()).isEqualTo("ACTIVE");
        assertThat(json.at("/students/1/name").asText()).isEqualTo("Bruno Diaz");
        assertThat(json.at("/students/1/status").asText()).isEqualTo("PENDING");
        assertThat(json.toString()).doesNotContain("Pablo", "@", "legajo", "Group A", "user_id");
    }

    @Test
    void mapsTheViewStatusesToTheLabelsOfTheParticipantsPage() {
        assertThat(CohortRosterService.status("VALIDATED")).isEqualTo(CohortRosterStudentStatusDto.ACTIVE);
        assertThat(CohortRosterService.status("PENDING")).isEqualTo(CohortRosterStudentStatusDto.PENDING);
        assertThat(CohortRosterService.status("REJECTED")).isEqualTo(CohortRosterStudentStatusDto.REJECTED);
        assertThat(CohortRosterService.status("WITHDRAWN")).isEqualTo(CohortRosterStudentStatusDto.INACTIVE);
        assertThat(CohortRosterService.status(null)).isEqualTo(CohortRosterStudentStatusDto.INACTIVE);
    }

    @Test
    void aStudentWithoutANameKeepsANullNameAndNeverTheEmail() throws Exception {
        given(List.of(participant(CohortParticipantRoleDto.STUDENT, null, null, "PENDING")), 1);

        JsonNode json = mapper.readTree(mapper.writeValueAsString(service.roster(COHORT)));

        assertThat(json.at("/students/0/name").isNull()).isTrue();
        assertThat(json.toString()).doesNotContain("@", "legajo");
    }

    @Test
    void saysTruncatedWhenTheCohortHasMoreStudentsThanTheCap() {
        List<CohortParticipantDto> page = new ArrayList<>();
        for (int i = 0; i < CohortRosterService.MAX_STUDENTS; i++) {
            page.add(participant(CohortParticipantRoleDto.STUDENT, "S" + i, "L", "VALIDATED"));
        }
        given(page, 250);

        CohortStudentRosterDto roster = service.roster(COHORT);

        assertThat(roster.getStudents()).hasSize(200);
        assertThat(roster.getTotal()).isEqualTo(250);
        assertThat(roster.getTruncated()).isTrue();
    }

    @Test
    void isNotTruncatedWhenEveryStudentFits() {
        given(List.of(participant(CohortParticipantRoleDto.STUDENT, "Ana", "Lopez", "VALIDATED")), 1);

        CohortStudentRosterDto roster = service.roster(COHORT);

        assertThat(roster.getTotal()).isEqualTo(1);
        assertThat(roster.getTruncated()).isFalse();
    }

    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new java.util.TreeSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
