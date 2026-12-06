package ar.edu.utn.frc.tup.p4.administration.mappers;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterHistoryResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameterHistory;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameterHistory;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

/**
 * Mapper component for global parameter entities and DTOs.
 */
@Component
@NoArgsConstructor
public class GlobalParameterMapper {

    /**
     * Maps a GlobalParameter entity to its public ParameterResponseDto.
     *
     * @param entity the global parameter entity
     * @return the parameter response DTO
     */
    public ParameterResponseDto toDto(GlobalParameter entity) {
        if (entity == null) {
            return null;
        }

        List<String> consumersList = List.of();
        if (entity.getConsumers() != null && !entity.getConsumers().isBlank()) {
            consumersList = Arrays.stream(entity.getConsumers().split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .toList();
        }

        return ParameterResponseDto.builder()
                .key(entity.getParamKey())
                .name(entity.getName())
                .description(entity.getDescription())
                .value(entity.getValue())
                .version(entity.getVersion())
                .status(entity.getStatus())
                .valueType(entity.getValueType())
                .consumers(consumersList)
                .parameterType(entity.getParameterType())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    /**
     * Maps a history entity and its computed previous value to
     * ParameterHistoryResponseDto.
     *
     * @param history the history entity
     * @param previousValue the previous version value, or null
     * @return the parameter history response DTO
     */
    public ParameterHistoryResponseDto toHistoryDto(GlobalParameterHistory history, Object previousValue) {
        if (history == null) {
            return null;
        }

        return ParameterHistoryResponseDto.builder()
                .version(history.getVersion())
                .value(history.getValue())
                .previousValue(previousValue)
                .reason(history.getReason())
                .changedBy(history.getUpdatedBy())
                .changedAt(history.getUpdatedAt())
                .build();
    }

    /**
     * Maps an organization-owned parameter history row and its previous value.
     *
     * @param history organization-specific history row
     * @param previousValue value recorded by the preceding version, or null
     * @return parameter history response DTO, or null when the entity is null
     */
    public ParameterHistoryResponseDto toHistoryDto(
            OrganizationParameterHistory history, Object previousValue) {
        if (history == null) {
            return null;
        }
        return ParameterHistoryResponseDto.builder()
                .version(history.getVersion())
                .value(history.getValue())
                .previousValue(previousValue)
                .reason(history.getReason())
                .changedBy(history.getUpdatedBy())
                .changedAt(history.getUpdatedAt())
                .build();
    }
}
