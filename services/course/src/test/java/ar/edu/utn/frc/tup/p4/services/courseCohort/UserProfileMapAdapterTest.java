package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class UserProfileMapAdapterTest {

    private UserProfileMapAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new UserProfileMapAdapter();
    }

    @Test
    void enrichFromMap_withSingularKeys() {
        CohortParticipantDto dto = new CohortParticipantDto();
        Map<String, Object> map = Map.of(
                "first_name", "Juan",
                "last_name", "Perez",
                "full_name", "Juan Perez",
                "email", "usuario162@example.com",
                "last_login_at", "2026-10-10T12:00:00Z"
        );

        adapter.enrichFromMap(dto, map);

        assertEquals("Juan", dto.getFirstName());
        assertEquals("Perez", dto.getLastName());
        assertEquals("Juan Perez", dto.getFullName());
        assertEquals("usuario162@example.com", dto.getEmail());
        assertEquals(OffsetDateTime.parse("2026-10-10T12:00:00Z"), dto.getLastConnectionDatetime());
    }

    @Test
    void enrichFromMap_withPluralKeys() {
        CohortParticipantDto dto = new CohortParticipantDto();
        Map<String, Object> map = Map.of(
                "first_names", "Profesor 2",
                "last_names", "Demo",
                "institutional_email", "usuario163@example.com",
                "last_connection_datetime", "2026-10-10T15:30:00Z"
        );

        adapter.enrichFromMap(dto, map);

        assertEquals("Profesor 2", dto.getFirstName());
        assertEquals("Demo", dto.getLastName());
        assertEquals("Profesor 2 Demo", dto.getFullName());
        assertEquals("usuario163@example.com", dto.getEmail());
        assertNotNull(dto.getLastConnectionDatetime());
    }

    @Test
    void enrichFromMap_withCamelCaseKeys() {
        CohortParticipantDto dto = new CohortParticipantDto();
        Map<String, Object> map = Map.of(
                "firstNames", "Maria",
                "lastNames", "Gomez",
                "institutionalEmail", "usuario164@example.com",
                "lastLoginDatetime", "2026-10-10T18:00:00Z"
        );

        adapter.enrichFromMap(dto, map);

        assertEquals("Maria", dto.getFirstName());
        assertEquals("Gomez", dto.getLastName());
        assertEquals("Maria Gomez", dto.getFullName());
        assertEquals("usuario164@example.com", dto.getEmail());
        assertNotNull(dto.getLastConnectionDatetime());
    }

    @Test
    void enrichFromMap_computesFullNameWhenAbsent() {
        CohortParticipantDto dto = new CohortParticipantDto();
        Map<String, Object> map = Map.of(
                "first_name", "Ana",
                "last_names", "Lopez"
        );

        adapter.enrichFromMap(dto, map);

        assertEquals("Ana", dto.getFirstName());
        assertEquals("Lopez", dto.getLastName());
        assertEquals("Ana Lopez", dto.getFullName());
    }

    @Test
    void enrichFromMap_handlesNullOrEmptyGracefully() {
        CohortParticipantDto dto = new CohortParticipantDto();

        assertDoesNotThrow(() -> adapter.enrichFromMap(null, Map.of()));
        assertDoesNotThrow(() -> adapter.enrichFromMap(dto, null));
        assertDoesNotThrow(() -> adapter.enrichFromMap(dto, Map.of()));

        assertNull(dto.getFirstName());
        assertNull(dto.getLastName());
        assertNull(dto.getFullName());
        assertNull(dto.getEmail());
    }
}
