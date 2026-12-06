package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.List;

/**
 * Reports frontend kinds the deployment can compose into a complete
 * attempt stack.
 */
@FunctionalInterface
public interface FrontendStackAvailabilityPort {

    /**
     * Lists deployable frontend kinds in stable catalog order.
     * @param language the primary challenge language
     * @return the deployable kinds; always includes {@link FrontendKind#NONE}
     */
    List<FrontendKind> availableFrontendKinds(ProgrammingLanguage language);
}
