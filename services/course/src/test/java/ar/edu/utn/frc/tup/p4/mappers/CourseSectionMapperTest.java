package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.SectionPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CourseSectionMapperTest {

    private final CourseSectionMapper mapper = new CourseSectionMapper();

    private CourseSection section(UUID id, UUID cohortId, int orderIndex, boolean visible) {
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        CourseSection section = new CourseSection(cohort, "Unidad", "desc", orderIndex);
        section.setId(id);
        section.setVisible(visible);
        return section;
    }

    @Test
    void mapsAllFieldsIncludingVisibilityAndActivityCount() {
        UUID id = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        SectionResponseDto dto = mapper.mapToDto(section(id, cohortId, 3, true), 7L);

        assertEquals(id, dto.getId());
        assertEquals(cohortId, dto.getCourseCohortId());
        assertEquals("Unidad", dto.getTitle());
        assertEquals("desc", dto.getDescription());
        assertEquals(3, dto.getOrderIndex());
        assertTrue(dto.getIsVisible());
        assertTrue(dto.getIsActive());
        assertEquals(7L, dto.getActiveActivityCount());
        assertEquals(dto.getCreatedAt(), dto.getUpdatedAt());
    }

    @Test
    void mapsNullEntityToNull() {
        assertNull(mapper.mapToDto(null, 0L));
    }

    @Test
    void mapsHiddenSectionWithoutCount() {
        SectionResponseDto dto = mapper.mapToDto(section(UUID.randomUUID(), UUID.randomUUID(), 0, false), 0L);
        assertFalse(dto.getIsVisible());
        assertEquals(0L, dto.getActiveActivityCount());
    }

    @Test
    void mapsPageAttachingActivityCounts() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        PageImpl<CourseSection> page = new PageImpl<>(List.of(
                section(first, cohortId, 0, true), section(second, cohortId, 1, false)),
                PageRequest.of(0, 10), 2);

        SectionPageResponseDto dto = mapper.mapToPageResponse(page, Map.of(first, 5L));

        assertEquals(2, dto.getContent().size());
        assertEquals(5L, dto.getContent().get(0).getActiveActivityCount());
        assertEquals(0L, dto.getContent().get(1).getActiveActivityCount());
        assertEquals(2L, dto.getTotalElements());
    }

    @Test
    void mapsListAsSinglePage() {
        UUID cohortId = UUID.randomUUID();
        SectionPageResponseDto dto = mapper.mapToPageResponse(
                List.of(section(UUID.randomUUID(), cohortId, 0, true)), Map.of());
        assertEquals(1, dto.getContent().size());
        assertEquals(1, dto.getTotalPages());
        assertEquals(1L, dto.getTotalElements());
    }

    @Test
    void mapsEmptyInputsToEmptyPage() {
        assertEquals(0, mapper.mapToPageResponse((PageImpl<CourseSection>) null, Map.of()).getContent().size());
        assertEquals(0, mapper.mapToPageResponse(List.of(), Map.of()).getContent().size());
    }
}
