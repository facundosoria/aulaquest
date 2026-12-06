package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.RestrictionConditionDto;
import ar.edu.utn.frc.tup.p4.dtos.RestrictionConditionTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.RestrictionOnUnmetDto;
import ar.edu.utn.frc.tup.p4.dtos.RestrictionOperatorDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionRestrictionConfigurationDto;
import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionCondition;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionSet;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.RestrictionOnUnmet;
import ar.edu.utn.frc.tup.p4.entities.RestrictionOperator;
import ar.edu.utn.frc.tup.p4.services.restrictions.RestrictionConfigurationCommand;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SectionRestrictionMapperTest {

    private final SectionRestrictionMapper mapper = new SectionRestrictionMapper();

    @Test
    void mapsGeneratedRequestToFrameworkIndependentCommand() {
        UUID groupId = UUID.randomUUID();
        OffsetDateTime from = OffsetDateTime.parse("2026-10-01T09:00:00-03:00");
        SectionRestrictionConfigurationDto dto = new SectionRestrictionConfigurationDto()
                .operator(RestrictionOperatorDto.ANY)
                .onUnmet(RestrictionOnUnmetDto.HIDDEN)
                .conditions(List.of(
                        new RestrictionConditionDto()
                                .type(RestrictionConditionTypeDto.DATE).from(from),
                        new RestrictionConditionDto()
                                .type(RestrictionConditionTypeDto.GROUP)
                                .cohortGroupId(groupId)));

        RestrictionConfigurationCommand command = mapper.mapToCommand(dto);

        assertEquals(RestrictionOperator.ANY, command.operator());
        assertEquals(RestrictionOnUnmet.HIDDEN, command.onUnmet());
        assertEquals(from, command.conditions().get(0).from());
        assertEquals(groupId, command.conditions().get(1).cohortGroupId());
    }

    @Test
    void mapsOnlyActiveDomainConditionsToResponse() {
        UUID actor = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        ContentRestrictionSet set = new ContentRestrictionSet(new CourseSection(), actor);
        set.configure(RestrictionOperator.ALL, RestrictionOnUnmet.LOCKED, actor);
        ContentRestrictionCondition date = ContentRestrictionCondition.date(
                OffsetDateTime.parse("2026-10-01T09:00:00-03:00"), null, 0, actor);
        date.deactivate(actor);
        CohortGroup group = new CohortGroup();
        group.setId(groupId);
        set.addCondition(date);
        set.addCondition(ContentRestrictionCondition.group(group, 1, actor));

        SectionRestrictionConfigurationDto dto = mapper.mapToDto(set);

        assertEquals(RestrictionOperatorDto.ALL, dto.getOperator());
        assertEquals(RestrictionOnUnmetDto.LOCKED, dto.getOnUnmet());
        assertEquals(1, dto.getConditions().size());
        assertEquals(groupId, dto.getConditions().get(0).getCohortGroupId());
        assertNull(mapper.mapToDto(null));
        assertNull(mapper.mapToCommand(null));
    }
}
