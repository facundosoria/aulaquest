package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantRoleDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CohortParticipantSortTest {

    @Test
    void withoutAnOrderTheDatabaseOrders() {
        assertEquals(CohortParticipantSort.STORED, CohortParticipantSort.from(null));
        assertEquals(CohortParticipantSort.STORED, CohortParticipantSort.from("  "));
        assertTrue(CohortParticipantSort.STORED.inDatabase());
        assertFalse(CohortParticipantSort.NAME.inDatabase());
    }

    @Test
    void readsTheOrderInAnyCase() {
        assertEquals(CohortParticipantSort.NAME, CohortParticipantSort.from(" name "));
        assertEquals(CohortParticipantSort.NEWEST_CONNECTION, CohortParticipantSort.from("NEWEST_CONNECTION"));
    }

    @Test
    void rejectsAnUnknownOrderAndTheInternalOne() {
        assertEquals(400, assertThrows(CourseException.class,
                () -> CohortParticipantSort.from("AGE")).getStatusCode().value());
        assertEquals(400, assertThrows(CourseException.class,
                () -> CohortParticipantSort.from("stored")).getStatusCode().value());
    }

    @Test
    void nameListsStudentsFirstAndIgnoresAccentsAndCase() {
        List<CohortParticipantDto> people = new ArrayList<>(List.of(
                person(CohortParticipantRoleDto.PROFESSOR, "Ana", "Alonso"),
                person(CohortParticipantRoleDto.STUDENT, "Juan", "benítez"),
                person(CohortParticipantRoleDto.STUDENT, "Eva", "Álvarez"),
                person(CohortParticipantRoleDto.STUDENT, "Ana", "Alonso")));

        people.sort(CohortParticipantSort.NAME.comparator());

        assertEquals(List.of("Alonso/STUDENT", "Álvarez/STUDENT", "benítez/STUDENT", "Alonso/PROFESSOR"),
                people.stream().map(p -> p.getLastName() + "/" + p.getRole()).toList());
    }

    @Test
    void namePutsThePeopleWithoutANameLastAndUsesTheComposedNameWhenAlone() {
        CohortParticipantDto noName = person(CohortParticipantRoleDto.STUDENT, null, null);
        CohortParticipantDto composedOnly = person(CohortParticipantRoleDto.STUDENT, null, null);
        composedOnly.setFullName("Carla Díaz");
        CohortParticipantDto named = person(CohortParticipantRoleDto.STUDENT, "Pedro", "Zapata");
        List<CohortParticipantDto> people = new ArrayList<>(List.of(noName, named, composedOnly));

        people.sort(CohortParticipantSort.NAME.comparator());

        assertEquals(List.of(composedOnly, named, noName), people);
    }

    @Test
    void connectionOrdersByTheLastLoginWithTheOnesNeverConnectedLast() {
        CohortParticipantDto never = person(CohortParticipantRoleDto.STUDENT, "A", "A");
        CohortParticipantDto old = connected("B", 1);
        CohortParticipantDto recent = connected("C", 10);

        List<CohortParticipantDto> newest = new ArrayList<>(List.of(never, old, recent));
        newest.sort(CohortParticipantSort.NEWEST_CONNECTION.comparator());
        assertEquals(List.of(recent, old, never), newest);

        List<CohortParticipantDto> oldest = new ArrayList<>(List.of(never, recent, old));
        oldest.sort(CohortParticipantSort.OLDEST_CONNECTION.comparator());
        assertEquals(List.of(old, recent, never), oldest);
    }

    private static CohortParticipantDto connected(String lastName, int day) {
        CohortParticipantDto person = person(CohortParticipantRoleDto.STUDENT, "X", lastName);
        person.setLastConnectionDatetime(OffsetDateTime.of(2026, 11, day, 10, 0, 0, 0, ZoneOffset.UTC));
        return person;
    }

    private static CohortParticipantDto person(CohortParticipantRoleDto role, String firstName, String lastName) {
        return new CohortParticipantDto().role(role).firstName(firstName).lastName(lastName);
    }
}
