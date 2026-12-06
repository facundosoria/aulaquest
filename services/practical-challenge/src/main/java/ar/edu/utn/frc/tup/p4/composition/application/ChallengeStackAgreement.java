package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract.Stack;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinition;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinitions;
import ar.edu.utn.frc.tup.p4.enums.PersistenceKind;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.CompositionException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import java.util.List;

/**
 * Judges the {@code stack_id} of a creation request against the other fields the same request states. A stack is
 * one combination of technology, framework and persistence, and the backend component of the challenge template
 * is generated from it, so a request that names a Java stack in C#, or with a persistence the stack does not
 * carry, could only be honoured in part. Nothing is repaired and nothing is inferred: a contradiction is refused
 * with the code creation already uses for fields that disagree with the selected technologies.
 *
 * <p>A {@code frontend_kind} next to a stack is not a contradiction: the stack describes only the BACKEND
 * component, while the frontend is a second, FRONTEND component of the same challenge. The frontend is judged
 * by the catalog and the composition planner instead of being compared here.
 *
 * <p>A field the request leaves out states nothing and is not compared, so a request that only names a stack keeps
 * choosing the rest of its shape as it always did.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ChallengeStackAgreement {

    /** Contract persistence of the in-process H2, the only application persistence a request can state. */
    private static final String JPA_H2 = "jpa_h2";

    private ChallengeStackAgreement() {
    }

    /**
     * Requires the stack to agree with every field the request states.
     * @param stack the stack the request names
     * @param language the language of the request, null when it names none
     * @param frontendKind the frontend of the request, {@link FrontendKind#NONE} when it has none; it is accepted
     *        next to a stack because the stack names only the BACKEND component, and is never compared here
     * @param persistenceKind the application persistence of the request, null when it names none
     * @param technologies the catalog technologies the request selects, null when it selects none
     * @throws CompositionException with {@link PracticalErrorCode#TECHNOLOGY_SELECTION_INCONSISTENT} naming the
     *         field that disagrees with the stack
     */
    public static void require(Stack stack, ProgrammingLanguage language, FrontendKind frontendKind,
            PersistenceKind persistenceKind, List<String> technologies) {
        if (language != null && language != languageOf(stack)) {
            throw disagreement("language", language, stack, "which runs " + stack.technologyId());
        }
        if (persistenceKind != null && !persistenceOf(persistenceKind).equals(stack.persistence())) {
            throw disagreement("persistence_kind", persistenceKind, stack, "which runs with " + stack.persistence());
        }
        if (technologies != null && !selects(stack, technologies)) {
            throw new CompositionException(PracticalErrorCode.TECHNOLOGY_SELECTION_INCONSISTENT, "technologies "
                    + technologies + " disagree with the stack " + stack.id() + ", which runs " + stack.technologyId());
        }
    }

    private static CompositionException disagreement(String field, Object sent, Stack stack, String because) {
        return new CompositionException(PracticalErrorCode.TECHNOLOGY_SELECTION_INCONSISTENT,
                field + " " + sent + " disagrees with the stack " + stack.id() + ", " + because);
    }

    private static boolean selects(Stack stack, List<String> technologies) {
        return technologies.stream().filter(id -> id != null).map(String::trim)
                .anyMatch(stack.technologyId()::equals);
    }

    /**
     * Programming language a stack runs.
     * @param stack the stack of the contract
     * @return its language, null when the contract names a technology this service does not know
     */
    private static ProgrammingLanguage languageOf(Stack stack) {
        return TechnologyDefinitions.byId(stack.technologyId()).map(TechnologyDefinition::language).orElse(null);
    }

    /**
     * Token the stack contract uses for an application persistence a request states.
     * @param persistenceKind the stated persistence
     * @return its token in the contract
     */
    private static String persistenceOf(PersistenceKind persistenceKind) {
        return switch (persistenceKind) {
            case H2 -> JPA_H2;
        };
    }
}
