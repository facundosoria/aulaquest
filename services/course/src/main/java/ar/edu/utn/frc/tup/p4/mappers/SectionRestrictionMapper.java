package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.RestrictionConditionDto;
import ar.edu.utn.frc.tup.p4.dtos.RestrictionConditionTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.RestrictionOnUnmetDto;
import ar.edu.utn.frc.tup.p4.dtos.RestrictionOperatorDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionRestrictionConfigurationDto;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionCondition;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionSet;
import ar.edu.utn.frc.tup.p4.entities.RestrictionConditionType;
import ar.edu.utn.frc.tup.p4.entities.RestrictionOnUnmet;
import ar.edu.utn.frc.tup.p4.entities.RestrictionOperator;
import ar.edu.utn.frc.tup.p4.services.restrictions.RestrictionConditionCommand;
import ar.edu.utn.frc.tup.p4.services.restrictions.RestrictionConfigurationCommand;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** Maps the restriction transport contract to and from domain objects. */
@Component
@NoArgsConstructor
public class SectionRestrictionMapper {

    /**
     * Maps a generated request DTO to a framework-independent command.
     *
     * @param dto complete API configuration
     * @return service command, or null when the DTO is null
     */
    public RestrictionConfigurationCommand mapToCommand(
            SectionRestrictionConfigurationDto dto) {
        if (dto == null) {
            return null;
        }
        RestrictionOperator operator = dto.getOperator() == null
                ? null : RestrictionOperator.valueOf(dto.getOperator().name());
        RestrictionOnUnmet onUnmet = dto.getOnUnmet() == null
                ? null : RestrictionOnUnmet.valueOf(dto.getOnUnmet().name());
        List<RestrictionConditionCommand> conditions = dto.getConditions() == null
                ? null
                : dto.getConditions().stream().map(this::mapToCommand).toList();
        return new RestrictionConfigurationCommand(operator, onUnmet, conditions);
    }

    /**
     * Maps a restriction aggregate to its administrative response DTO.
     *
     * @param restrictionSet domain aggregate
     * @return complete generated response DTO
     */
    public SectionRestrictionConfigurationDto mapToDto(
            ContentRestrictionSet restrictionSet) {
        if (restrictionSet == null) {
            return null;
        }
        List<RestrictionConditionDto> conditions = restrictionSet.getActiveConditions()
                .stream()
                .map(this::mapToDto)
                .toList();
        return new SectionRestrictionConfigurationDto()
                .operator(RestrictionOperatorDto.valueOf(restrictionSet.getOperator().name()))
                .onUnmet(RestrictionOnUnmetDto.valueOf(restrictionSet.getOnUnmet().name()))
                .conditions(conditions);
    }

    private RestrictionConditionCommand mapToCommand(RestrictionConditionDto dto) {
        if (dto == null) {
            return null;
        }
        RestrictionConditionType type = dto.getType() == null
                ? null : RestrictionConditionType.valueOf(dto.getType().name());
        return new RestrictionConditionCommand(
                type, dto.getFrom(), dto.getUntil(), dto.getCohortGroupId(),
                dto.getRequiredSectionId());
    }

    private RestrictionConditionDto mapToDto(ContentRestrictionCondition condition) {
        RestrictionConditionDto dto = new RestrictionConditionDto()
                .type(RestrictionConditionTypeDto.valueOf(condition.getType().name()));
        if (condition.getType() == RestrictionConditionType.DATE) {
            return dto.from(condition.getAvailableFrom())
                    .until(condition.getAvailableUntil());
        }
        if (condition.getType() == RestrictionConditionType.GROUP) {
            return dto.cohortGroupId(condition.getCohortGroup().getId());
        }
        return dto.requiredSectionId(condition.getRequiredSection().getId());
    }
}
