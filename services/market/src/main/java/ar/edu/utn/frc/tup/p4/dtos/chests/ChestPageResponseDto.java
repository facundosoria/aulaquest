package ar.edu.utn.frc.tup.p4.dtos.chests;

import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto.PageMetadataDto;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Documentation-only shape of a page of chests (US-12002 T06): the same JSON
 * as {@code PageResponseDto<ChestResponseDto>}, which Swagger cannot show with
 * its item type because the generic is erased. The endpoint still returns
 * {@code PageResponseDto}; nothing builds this record.
 *
 * @param content chests of the requested page
 * @param page paging metadata
 */
@Schema(name = "ChestPageResponse", description = "Página de cofres")
public record ChestPageResponseDto(List<ChestResponseDto> content, PageMetadataDto page) {
}
