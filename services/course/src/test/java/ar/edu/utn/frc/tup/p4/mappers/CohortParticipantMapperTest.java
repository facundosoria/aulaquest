package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantRoleDto;
import ar.edu.utn.frc.tup.p4.entities.projections.CohortParticipantProjection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CohortParticipantMapperTest {

    private CohortParticipantMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new CohortParticipantMapper();
    }

    @Test
    void mapsNullProjectionToNull() {
        assertNull(mapper.mapToDto(null));
    }

    @Test
    void mapsStudentProjectionToDto() {
        UUID id = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        CohortParticipantProjection projection = new TestCohortParticipantProjection(
                id, userId, "Maria", "Gomez", "usuario148@example.com",
                "STUDENT", "VALIDATED", groupId, "Comision 1A", now, now
        );

        CohortParticipantDto dto = mapper.mapToDto(projection);

        assertNotNull(dto);
        assertEquals(id, dto.getId());
        assertEquals(userId, dto.getUserId());
        assertEquals("Maria", dto.getFirstName());
        assertEquals("Gomez", dto.getLastName());
        assertEquals("Maria Gomez", dto.getFullName());
        assertEquals("usuario148@example.com", dto.getEmail());
        assertEquals(CohortParticipantRoleDto.STUDENT, dto.getRole());
        assertEquals("VALIDATED", dto.getStatus());
        assertEquals(groupId, dto.getGroupId());
        assertEquals("Comision 1A", dto.getGroupName());
        assertNotNull(dto.getLastConnectionDatetime());
        assertNotNull(dto.getEnrolledDatetime());
        assertNull(dto.getStudentNumber());
    }

    @Test
    void mapsStudentNumberToDto() {
        TestCohortParticipantProjection projection = new TestCohortParticipantProjection(
                UUID.randomUUID(), UUID.randomUUID(), "Maria", "Gomez", null,
                "STUDENT", "VALIDATED", null, null, null, null
        );
        projection.studentNumber = "412084";

        CohortParticipantDto dto = mapper.mapToDto(projection);

        assertEquals("412084", dto.getStudentNumber());
    }

    @Test
    void mapsProfessorProjectionToDto() {
        UUID id = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        CohortParticipantProjection projection = new TestCohortParticipantProjection(
                id, userId, null, null, null,
                "PROFESSOR", "ACTIVE", null, null, null, null
        );

        CohortParticipantDto dto = mapper.mapToDto(projection);

        assertNotNull(dto);
        assertEquals(id, dto.getId());
        assertEquals(userId, dto.getUserId());
        assertNull(dto.getFirstName());
        assertNull(dto.getLastName());
        assertNull(dto.getFullName());
        assertEquals(CohortParticipantRoleDto.PROFESSOR, dto.getRole());
        assertEquals("ACTIVE", dto.getStatus());
        assertNull(dto.getEnrolledDatetime());
    }

    @Test
    void mapsPageResponseWithInstitutionalFields() {
        UUID id = UUID.randomUUID();
        CohortParticipantProjection projection = new TestCohortParticipantProjection(
                id, UUID.randomUUID(), "Carlos", "Perez", "usuario87@example.com",
                "STUDENT", "VALIDATED", null, null, null, LocalDateTime.now()
        );

        Page<CohortParticipantProjection> page = new PageImpl<>(
                List.of(projection), PageRequest.of(0, 10), 1
        );

        CohortParticipantPageResponseDto pageDto = mapper.mapToPageResponse(page);

        assertNotNull(pageDto);
        assertEquals(1, pageDto.getContent().size());
        assertEquals(0, pageDto.getPage());
        assertEquals(10, pageDto.getSize());
        assertEquals(10, pageDto.getPageSize());
        assertEquals(1L, pageDto.getTotal());
        assertEquals(1L, pageDto.getTotalElements());
        assertEquals(1, pageDto.getTotalPages());
    }

    @Test
    void mapsNullPageToEmptyResponse() {
        CohortParticipantPageResponseDto pageDto = mapper.mapToPageResponse(null);
        assertNotNull(pageDto);
        assertEquals(0, pageDto.getContent().size());
        assertEquals(0L, pageDto.getTotal());
        assertEquals(0L, pageDto.getTotalElements());
    }

    @Test
    void mapsDtoPageResponseCorrectly() {
        CohortParticipantDto dto = new CohortParticipantDto()
                .id(UUID.randomUUID())
                .userId(UUID.randomUUID())
                .role(CohortParticipantRoleDto.STUDENT);

        Page<CohortParticipantDto> page = new PageImpl<>(List.of(dto), PageRequest.of(0, 10), 1);
        CohortParticipantPageResponseDto pageDto = mapper.mapDtoPageToPageResponse(page);

        assertNotNull(pageDto);
        assertEquals(1, pageDto.getContent().size());
        assertEquals(1L, pageDto.getTotal());
    }

    @Test
    void mapsNullDtoPageToEmptyResponse() {
        CohortParticipantPageResponseDto pageDto = mapper.mapDtoPageToPageResponse(null);
        assertNotNull(pageDto);
        assertEquals(0, pageDto.getContent().size());
        assertEquals(0L, pageDto.getTotal());
    }

    @Test
    void mapsPendingProjectionWithRequestSentDatetime() {
        UUID id = UUID.randomUUID();
        LocalDateTime sentAt = LocalDateTime.now().minusDays(3);

        CohortParticipantProjection projection = new TestCohortParticipantProjection(
                id, null, "Lucas", "Diaz", "usuario149@example.com",
                "STUDENT", "PENDING", null, null, null, sentAt
        );

        CohortParticipantDto dto = mapper.mapToDto(projection);

        assertNotNull(dto);
        assertEquals("PENDING", dto.getStatus());
        assertNotNull(dto.getRequestSentDatetime());
        assertEquals(dto.getEnrolledDatetime(), dto.getRequestSentDatetime());
    }

    @Test
    void mapsByteArrayAndStringIdsAndProfessorReadOnlyRole() {
        UUID expectedId = UUID.randomUUID();
        java.nio.ByteBuffer buffer = java.nio.ByteBuffer.wrap(new byte[16]);
        buffer.putLong(expectedId.getMostSignificantBits());
        buffer.putLong(expectedId.getLeastSignificantBits());
        byte[] bytes = buffer.array();

        UUID expectedUserId = UUID.randomUUID();
        String stringUserId = expectedUserId.toString();

        TestCohortParticipantProjection projection = new TestCohortParticipantProjection(
                bytes, stringUserId, "Ana", null, "ana@test.com",
                "PROFESSOR_READ_ONLY", "ACTIVE", null, null, null, null
        );

        CohortParticipantDto dto = mapper.mapToDto(projection);
        assertNotNull(dto);
        assertEquals(expectedId, dto.getId());
        assertEquals(expectedUserId, dto.getUserId());
        assertEquals("Ana", dto.getFullName());
        assertEquals(CohortParticipantRoleDto.PROFESSOR_READ_ONLY, dto.getRole());
    }

    @Test
    void mapsGestorRoleAndSoloLastName() {
        UUID id = UUID.randomUUID();
        TestCohortParticipantProjection projection = new TestCohortParticipantProjection(
                id, id, null, "Perez", "perez@test.com",
                "GESTOR", "ACTIVE", null, null, null, null
        );

        CohortParticipantDto dto = mapper.mapToDto(projection);
        assertNotNull(dto);
        assertEquals("Perez", dto.getFullName());
        assertEquals(CohortParticipantRoleDto.GESTOR, dto.getRole());
    }

    @Test
    void mapsUnknownRoleAndNullNames() {
        UUID id = UUID.randomUUID();
        TestCohortParticipantProjection projection = new TestCohortParticipantProjection(
                id, id, null, null, "unknown@test.com",
                "NOT_A_ROLE", "ACTIVE", null, null, null, null
        );

        CohortParticipantDto dto = mapper.mapToDto(projection);
        assertNotNull(dto);
        assertNull(dto.getFullName());
        assertNull(dto.getRole());
    }

    private static class TestCohortParticipantProjection implements CohortParticipantProjection {
        private final Object id;
        private final Object userId;
        private final String firstName;
        private final String lastName;
        private final String email;
        private final String role;
        private final String status;
        private final Object groupId;
        private final String groupName;
        private final LocalDateTime lastConnectionDatetime;
        private final LocalDateTime enrolledDatetime;
        private String studentNumber;

        public TestCohortParticipantProjection(Object id, Object userId, String firstName, String lastName,
                                               String email, String role, String status,
                                               Object groupId, String groupName,
                                               LocalDateTime lastConnectionDatetime,
                                               LocalDateTime enrolledDatetime) {
            this.id = id;
            this.userId = userId;
            this.firstName = firstName;
            this.lastName = lastName;
            this.email = email;
            this.role = role;
            this.status = status;
            this.groupId = groupId;
            this.groupName = groupName;
            this.lastConnectionDatetime = lastConnectionDatetime;
            this.enrolledDatetime = enrolledDatetime;
        }

        @Override public Object getId() { return id; }
        @Override public Object getUserId() { return userId; }
        @Override public String getFirstName() { return firstName; }
        @Override public String getLastName() { return lastName; }
        @Override public String getEmail() { return email; }
        @Override public String getRole() { return role; }
        @Override public String getStatus() { return status; }
        @Override public Object getGroupId() { return groupId; }
        @Override public String getGroupName() { return groupName; }
        @Override public LocalDateTime getLastConnectionDatetime() { return lastConnectionDatetime; }
        @Override public LocalDateTime getEnrolledDatetime() { return enrolledDatetime; }
        @Override public String getStudentNumber() { return studentNumber; }
    }
}
