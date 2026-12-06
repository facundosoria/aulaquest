package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.ActivityTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.MaterialBatchItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.MaterialPublicationStatusDto;
import ar.edu.utn.frc.tup.p4.entities.ActivityType;
import ar.edu.utn.frc.tup.p4.services.material.CourseMaterialItem;
import ar.edu.utn.frc.tup.p4.services.material.MaterialPublicationStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CourseMaterialBatchMapperTest {

    private final CourseMaterialBatchMapper mapper = new CourseMaterialBatchMapper();

    @Test
    void mapsNullAndEmptyCollections() {
        assertTrue(mapper.mapToDtos(null).isEmpty());
        assertTrue(mapper.mapToDtos(List.of()).isEmpty());
        assertNull(mapper.mapToDto(null));
    }

    @Test
    void mapsCompleteMaterialItem() {
        UUID id = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        Instant expiresAt = Instant.now().plusSeconds(3600);

        CourseMaterialItem item = new CourseMaterialItem(
                id, "Video 1", ActivityType.FILE, MaterialPublicationStatus.PUBLISHED,
                "https://storage/video1.mp4", expiresAt, 0, sectionId);

        MaterialBatchItemResponseDto dto = mapper.mapToDto(item);

        assertNotNull(dto);
        assertEquals(id, dto.getId());
        assertEquals("Video 1", dto.getTitle());
        assertEquals(ActivityTypeDto.FILE, dto.getType());
        assertEquals(MaterialPublicationStatusDto.PUBLISHED, dto.getPublicationStatus());
        assertEquals("https://storage/video1.mp4", dto.getAccessUrl());
        assertNotNull(dto.getAccessUrlExpiresAt());
        assertEquals(0, dto.getOrderIndex());
        assertEquals(sectionId, dto.getCourseSectionId());

        List<MaterialBatchItemResponseDto> dtos = mapper.mapToDtos(List.of(item));
        assertEquals(1, dtos.size());
        assertEquals(id, dtos.get(0).getId());
    }

    @Test
    void mapsMaterialItemWithNullFields() {
        UUID id = UUID.randomUUID();
        CourseMaterialItem item = new CourseMaterialItem(
                id, "Doc", null, null, null, null, 1, null);

        MaterialBatchItemResponseDto dto = mapper.mapToDto(item);

        assertNotNull(dto);
        assertEquals(id, dto.getId());
        assertNull(dto.getType());
        assertNull(dto.getPublicationStatus());
        assertNull(dto.getAccessUrlExpiresAt());
    }
}
