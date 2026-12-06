package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.external.UserBatchRosterResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.external.UserRosterByIdDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CohortParticipantProfileEnricherTest {

    @Mock
    private UsersProfileClient usersProfileClient;

    private CohortParticipantProfileEnricher enricher;

    @BeforeEach
    void setUp() {
        enricher = new CohortParticipantProfileEnricher();
    }

    @Test
    void enrichParticipantsBatch_enrichesFromBatchByEmail() {
        UUID studentUserId = UUID.randomUUID();
        Instant lastLogin = Instant.parse("2026-10-05T20:15:30Z");

        CohortParticipantDto studentDto = new CohortParticipantDto();
        studentDto.setEmail("usuario122@example.com");

        UserBatchRosterResponseDto batchUser = new UserBatchRosterResponseDto(
                studentUserId,
                "usuario122@example.com",
                "Ana",
                "Perez",
                "Ana Perez",
                "STUDENT",
                "ACTIVE",
                lastLogin,
                "REGISTERED"
        );

        when(usersProfileClient.fetchProfilesByEmails(eq(List.of("usuario122@example.com")), any()))
                .thenReturn(List.of(batchUser));

        enricher.enrichParticipantsBatch(List.of(studentDto), usersProfileClient, TestOrganization.ID);

        assertEquals(studentUserId, studentDto.getUserId());
        assertEquals("Ana", studentDto.getFirstName());
        assertEquals("Perez", studentDto.getLastName());
        assertEquals("Ana Perez", studentDto.getFullName());
        assertNotNull(studentDto.getLastConnectionDatetime());
        verify(usersProfileClient, never()).fetchProfile(any(), any());
    }

    @Test
    void enrichParticipantsBatch_readsTheMissingEmailByIdAndThenTheProfileByEmail() {
        UUID staffId = UUID.randomUUID();
        Instant lastLogin = Instant.parse("2026-11-01T12:00:00Z");
        CohortParticipantDto staffDto = new CohortParticipantDto();
        staffDto.setUserId(staffId);
        CohortParticipantDto studentDto = new CohortParticipantDto();
        studentDto.setUserId(UUID.randomUUID());
        studentDto.setEmail("usuario122@example.com");

        when(usersProfileClient.fetchRosterByIds(eq(List.of(staffId)), eq(TestOrganization.ID)))
                .thenReturn(List.of(new UserRosterByIdDto(staffId, true, "Luis", "García", "usuario137@example.com", null)));
        when(usersProfileClient.fetchProfilesByEmails(any(), any())).thenReturn(List.of(new UserBatchRosterResponseDto(
                staffId, "usuario137@example.com", "Luis", "García", "Luis García", "PROFESSOR", "ACTIVE",
                lastLogin, "REGISTERED")));

        enricher.enrichParticipantsBatch(List.of(staffDto, studentDto), usersProfileClient, TestOrganization.ID);

        assertEquals("usuario137@example.com", staffDto.getEmail());
        assertEquals("Luis García", staffDto.getFullName());
        assertNotNull(staffDto.getLastConnectionDatetime());
        assertEquals("usuario122@example.com", studentDto.getEmail());
        verify(usersProfileClient).fetchProfilesByEmails(
                eq(List.of("usuario137@example.com", "usuario122@example.com")), eq(TestOrganization.ID));
    }

    @Test
    void enrichParticipantsBatch_keepsTheRowWhenTheLookupByIdFindsNoAccount() {
        UUID staffId = UUID.randomUUID();
        CohortParticipantDto staffDto = new CohortParticipantDto();
        staffDto.setUserId(staffId);
        when(usersProfileClient.fetchRosterByIds(any(), any()))
                .thenReturn(List.of(new UserRosterByIdDto(staffId, false, null, null, null, null)));

        enricher.enrichFromBatch(List.of(staffDto), usersProfileClient, TestOrganization.ID);

        assertNull(staffDto.getEmail());
        verify(usersProfileClient, never()).fetchProfilesByEmails(any(), any());
    }

    @Test
    void enrichParticipantsBatch_fallbackToUserIdWhenEmailAbsent() {
        UUID profUserId = UUID.randomUUID();

        CohortParticipantDto profDto = new CohortParticipantDto();
        profDto.setUserId(profUserId);

        Map<String, Object> profProfile = Map.of(
                "first_name", "Carlos",
                "last_name", "Docente",
                "full_name", "Carlos Docente",
                "email", "usuario67@example.com",
                "last_login_at", "2026-10-06T10:00:00Z"
        );

        when(usersProfileClient.fetchProfile(profUserId.toString(), TestOrganization.ID)).thenReturn(profProfile);

        enricher.enrichParticipantsBatch(List.of(profDto), usersProfileClient, TestOrganization.ID);

        assertEquals("Carlos", profDto.getFirstName());
        assertEquals("Docente", profDto.getLastName());
        assertEquals("Carlos Docente", profDto.getFullName());
        assertEquals("usuario67@example.com", profDto.getEmail());
        assertNotNull(profDto.getLastConnectionDatetime());
    }

    @Test
    void enrichParticipantsBatch_fallbackToUserIdWithPluralNames() {
        UUID profUserId = UUID.randomUUID();

        CohortParticipantDto profDto = new CohortParticipantDto();
        profDto.setUserId(profUserId);

        Map<String, Object> profProfile = Map.of(
                "first_names", "Profesor 2",
                "last_names", "Demo",
                "institutional_email", "usuario150@example.com",
                "last_login_at", "2026-10-06T10:00:00Z"
        );

        when(usersProfileClient.fetchProfile(profUserId.toString(), TestOrganization.ID)).thenReturn(profProfile);

        enricher.enrichParticipantsBatch(List.of(profDto), usersProfileClient, TestOrganization.ID);

        assertEquals("Profesor 2", profDto.getFirstName());
        assertEquals("Demo", profDto.getLastName());
        assertEquals("Profesor 2 Demo", profDto.getFullName());
        assertEquals("usuario150@example.com", profDto.getEmail());
        assertNotNull(profDto.getLastConnectionDatetime());
    }

    @Test
    void enrichParticipantsBatch_enrichesProfessorAndGestorFromBatchByEmail() {
        UUID profUserId = UUID.randomUUID();
        UUID gestorUserId = UUID.randomUUID();
        Instant lastLoginProf = Instant.parse("2026-10-06T12:00:00Z");
        Instant lastLoginGestor = Instant.parse("2026-10-07T15:30:00Z");

        CohortParticipantDto profDto = new CohortParticipantDto();
        profDto.setEmail("usuario131@example.com");
        profDto.setUserId(profUserId);

        CohortParticipantDto gestorDto = new CohortParticipantDto();
        gestorDto.setEmail("usuario151@example.com");
        gestorDto.setUserId(gestorUserId);

        UserBatchRosterResponseDto profBatch = new UserBatchRosterResponseDto(
                profUserId,
                "usuario131@example.com",
                "Carlos",
                "Docente",
                "Carlos Docente",
                "PROFESSOR",
                "ACTIVE",
                lastLoginProf,
                "REGISTERED"
        );

        UserBatchRosterResponseDto gestorBatch = new UserBatchRosterResponseDto(
                gestorUserId,
                "usuario151@example.com",
                "Laura",
                "Gestora",
                "Laura Gestora",
                "GESTOR",
                "ACTIVE",
                lastLoginGestor,
                "REGISTERED"
        );

        when(usersProfileClient.fetchProfilesByEmails(eq(List.of("usuario131@example.com", "usuario151@example.com")), any()))
                .thenReturn(List.of(profBatch, gestorBatch));

        enricher.enrichParticipantsBatch(List.of(profDto, gestorDto), usersProfileClient, TestOrganization.ID);

        assertEquals("Carlos", profDto.getFirstName());
        assertEquals("Carlos Docente", profDto.getFullName());
        assertNotNull(profDto.getLastConnectionDatetime());

        assertEquals("Laura", gestorDto.getFirstName());
        assertEquals("Laura Gestora", gestorDto.getFullName());
        assertNotNull(gestorDto.getLastConnectionDatetime());

        verify(usersProfileClient, never()).fetchProfile(any(), any());
    }

    @Test
    void enrichParticipantsBatch_handlesNullOrEmptyGracefully() {
        enricher.enrichParticipantsBatch(null, usersProfileClient);
        enricher.enrichParticipantsBatch(List.of(), usersProfileClient);
        enricher.enrichParticipantsBatch(List.of(new CohortParticipantDto()), null);
    }

    @Test
    void enrichParticipantsBatch_handlesBatchExceptionAndFallsBack() {
        CohortParticipantDto dto = new CohortParticipantDto();
        dto.setEmail("usuario152@example.com");
        UUID userId = UUID.randomUUID();
        dto.setUserId(userId);

        when(usersProfileClient.fetchProfilesByEmails(any(), any()))
                .thenThrow(new RuntimeException("Service down"));
        when(usersProfileClient.fetchProfile(userId.toString(), TestOrganization.ID))
                .thenReturn(Map.of("full_name", "Recovered User"));

        enricher.enrichParticipantsBatch(List.of(dto), usersProfileClient, TestOrganization.ID);

        assertEquals("Recovered User", dto.getFullName());
    }

    @Test
    void enrichFromBatch_resolvesFullNameWhenBatchFullNameIsNullOrBlank() {
        CohortParticipantDto dto1 = new CohortParticipantDto();
        dto1.setEmail("usuario153@example.com");

        UserBatchRosterResponseDto u1 = new UserBatchRosterResponseDto(
                UUID.randomUUID(), "usuario153@example.com", "Juan", "Perez", null,
                "STUDENT", "ACTIVE", null, "REGISTERED"
        );

        CohortParticipantDto dto2 = new CohortParticipantDto();
        dto2.setEmail("usuario154@example.com");

        UserBatchRosterResponseDto u2 = new UserBatchRosterResponseDto(
                UUID.randomUUID(), "usuario154@example.com", "Maria", null, "   ",
                "STUDENT", "ACTIVE", null, "REGISTERED"
        );

        CohortParticipantDto dto3 = new CohortParticipantDto();
        dto3.setEmail("usuario155@example.com");

        UserBatchRosterResponseDto u3 = new UserBatchRosterResponseDto(
                UUID.randomUUID(), "usuario155@example.com", null, "Gomez", "",
                "STUDENT", "ACTIVE", null, "REGISTERED"
        );

        CohortParticipantDto dto4 = new CohortParticipantDto();
        dto4.setEmail("usuario156@example.com");

        UserBatchRosterResponseDto u4 = new UserBatchRosterResponseDto(
                UUID.randomUUID(), "usuario156@example.com", null, null, null,
                "STUDENT", "ACTIVE", null, "REGISTERED"
        );

        when(usersProfileClient.fetchProfilesByEmails(any(), any()))
                .thenReturn(List.of(u1, u2, u3, u4));

        enricher.enrichParticipantsBatch(List.of(dto1, dto2, dto3, dto4), usersProfileClient, TestOrganization.ID);

        assertEquals("Juan Perez", dto1.getFullName());
        assertEquals("Maria", dto2.getFullName());
        assertEquals("Gomez", dto3.getFullName());
        assertNull(dto4.getFullName());
    }

    @Test
    void constructorsAndNullGuards() {
        CohortParticipantProfileEnricher custom1 = new CohortParticipantProfileEnricher(null);
        assertNotNull(custom1);

        CohortParticipantProfileEnricher custom2 = new CohortParticipantProfileEnricher(new UserProfileMapAdapter());
        assertNotNull(custom2);

        CohortParticipantDto dto = new CohortParticipantDto();
        custom1.enrichWithUserProfile(dto, null, usersProfileClient);
        custom1.enrichWithUserProfile(dto, UUID.randomUUID(), null);
    }
}
