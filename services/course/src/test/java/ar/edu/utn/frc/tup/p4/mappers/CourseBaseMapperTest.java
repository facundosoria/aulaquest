package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.dtos.CourseBaseResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CourseBaseMapperTest {

    private final CourseBaseMapper mapper = new CourseBaseMapper();

    @Test
    void mapToDtoReturnsNullWhenEntityIsNull() {
        assertNull(mapper.mapToDto(null));
    }

    @Test
    void mapToDtoListReturnsEmptyListWhenListIsNull() {
        List<CourseBaseResponseDto> results = mapper.mapToDtoList(null);
        assertNotNull(results);
        assertTrue(results.isEmpty());
    }

    @Test
    void mapToDtoMapsEntityCorrectly() throws Exception {
        UUID instId = UUID.randomUUID();
        UUID courseBaseId = UUID.randomUUID();
        Institution institution = mock(Institution.class);
        when(institution.getId()).thenReturn(instId);

        CourseBase courseBase = TestOrganization.courseBase(institution, "Java 101", "Short intro", "Introduction to Java");

        Field idField = CourseBase.class.getDeclaredField("id");
        idField.setAccessible(true);
        idField.set(courseBase, courseBaseId);

        Field createdField = CourseBase.class.getDeclaredField("createdDatetime");
        createdField.setAccessible(true);
        createdField.set(courseBase, LocalDateTime.of(2026, 1, 1, 12, 0));

        CourseBaseResponseDto dto = mapper.mapToDto(courseBase);

        assertNotNull(dto);
        assertEquals(courseBaseId, dto.getId());
        assertEquals(instId, dto.getInstitutionId());
        assertEquals("Java 101", dto.getName());
        assertEquals("Short intro", dto.getShortDescription());
        assertEquals("Introduction to Java", dto.getLongDescription());
        assertEquals(Boolean.TRUE, dto.getActive());
        assertNotNull(dto.getCreatedAt());
    }

    @Test
    void mapToDtoReportsAnInactiveCourseBaseAsInactive() {
        CourseBase courseBase = TestOrganization.courseBase(mock(Institution.class), "Java 101");
        courseBase.deactivate();

        assertEquals(Boolean.FALSE, mapper.mapToDto(courseBase).getActive());
    }

    @Test
    void mapToDtoListMapsListCorrectly() {
        UUID instId = UUID.randomUUID();
        Institution institution = mock(Institution.class);
        when(institution.getId()).thenReturn(instId);

        CourseBase courseBase = TestOrganization.courseBase(institution, "Java 101", "Short intro", "Introduction to Java");
        List<CourseBaseResponseDto> list = mapper.mapToDtoList(List.of(courseBase));

        assertEquals(1, list.size());
        assertEquals("Java 101", list.get(0).getName());
    }
}
