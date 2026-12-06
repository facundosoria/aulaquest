package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.ActivityTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.MaterialBatchItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.MaterialPublicationStatusDto;
import ar.edu.utn.frc.tup.p4.services.material.CourseMaterialItem;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Maps the service-to-service catalog items into the response DTOs of the
 * batch material endpoint.
 */
@Component
@NoArgsConstructor
public class CourseMaterialBatchMapper {

    /**
     * Maps a batch of catalog items into their response DTOs.
     *
     * @param items domain items
     * @return the response DTOs, empty when there are none
     */
    public List<MaterialBatchItemResponseDto> mapToDtos(List<CourseMaterialItem> items) {
        if (items == null) {
            return List.of();
        }
        return items.stream().map(this::mapToDto).toList();
    }

    /**
     * Maps one catalog item into its response DTO.
     *
     * @param item domain item
     * @return the response DTO, or null when the item is null
     */
    public MaterialBatchItemResponseDto mapToDto(CourseMaterialItem item) {
        if (item == null) {
            return null;
        }
        OffsetDateTime expiresAt = item.accessUrlExpiresAt() == null
                ? null : item.accessUrlExpiresAt().atOffset(ZoneOffset.UTC);
        return new MaterialBatchItemResponseDto()
                .id(item.id())
                .title(item.title())
                .type(item.type() == null ? null : ActivityTypeDto.fromValue(item.type().name()))
                .publicationStatus(item.publicationStatus() == null
                        ? null : MaterialPublicationStatusDto.fromValue(item.publicationStatus().name()))
                .accessUrl(item.accessUrl())
                .accessUrlExpiresAt(expiresAt)
                .orderIndex(item.orderIndex())
                .courseSectionId(item.courseSectionId());
    }
}
