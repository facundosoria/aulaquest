package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.StudentRosterEntryDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentRosterPageResponseDto;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class StudentRosterMapperTest {

    private final StudentRosterMapper studentRosterMapper = new StudentRosterMapper();

    @Test
    void mapsTheRosterEntitiesIntoThePageResponse() {
        Page<StudentRoster> page = new PageImpl<>(
                List.of(entry("101", "a@test.com", "Ana", "Gomez")),
                PageRequest.of(1, 10), 25);

        StudentRosterPageResponseDto response = studentRosterMapper.mapToPageResponse(page);

        assertEquals(1, response.getPage());
        assertEquals(10, response.getSize());
        assertEquals(25L, response.getTotalElements());
        assertEquals(3, response.getTotalPages());
        assertEquals(1, response.getContent().size());
        assertEquals("101", response.getContent().get(0).getStudentNumber());
        assertEquals("a@test.com", response.getContent().get(0).getInstitutionalEmail());
        assertEquals("Ana", response.getContent().get(0).getFirstName());
        assertEquals("Gomez", response.getContent().get(0).getLastName());
    }

    @Test
    void leavesTheNamesAbsentForRostersLoadedWithoutThem() {
        Page<StudentRoster> page = new PageImpl<>(
                List.of(entry("101", "a@test.com", null, null)));

        StudentRosterEntryDto entry = studentRosterMapper.mapToPageResponse(page)
                .getContent().get(0);

        assertNull(entry.getFirstName());
        assertNull(entry.getLastName());
    }

    @Test
    void returnsAnEmptyPageWhenThereIsNoPage() {
        StudentRosterPageResponseDto response = studentRosterMapper.mapToPageResponse(null);

        assertEquals(List.of(), response.getContent());
        assertEquals(0, response.getPage());
        assertEquals(0, response.getSize());
        assertEquals(0L, response.getTotalElements());
        assertEquals(0, response.getTotalPages());
    }

    private StudentRoster entry(String number, String email, String firstName,
                                String lastName) {
        return StudentRoster.builder()
                .studentNumber(number)
                .institutionalEmail(email)
                .firstName(firstName)
                .lastName(lastName)
                .active(true)
                .build();
    }
}
