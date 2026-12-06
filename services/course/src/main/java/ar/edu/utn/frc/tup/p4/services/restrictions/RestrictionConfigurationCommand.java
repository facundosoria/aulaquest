package ar.edu.utn.frc.tup.p4.services.restrictions;

import ar.edu.utn.frc.tup.p4.entities.RestrictionOnUnmet;
import ar.edu.utn.frc.tup.p4.entities.RestrictionOperator;

import java.util.List;

/**
 * Framework-independent command that atomically replaces a restriction set.
 *
 * @param operator flat logical operator
 * @param onUnmet unmet presentation behavior
 * @param conditions complete ordered conditions list
 */
public record RestrictionConfigurationCommand(
        RestrictionOperator operator,
        RestrictionOnUnmet onUnmet,
        List<RestrictionConditionCommand> conditions) {
}
