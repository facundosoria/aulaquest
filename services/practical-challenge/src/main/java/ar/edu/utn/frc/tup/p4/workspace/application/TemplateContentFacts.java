package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

/**
 * What a challenge declares about its template, resolved from its catalog row: the facts a static validation checks
 * the repository against.
 *
 * @param language the declared programming language, null when the catalog row names none
 * @param type the challenge type, null for a legacy row
 * @param frontendKind the frontend kind of the type
 * @param layout the project layout the toolchain of the language prescribes
 * @param editorRoot the folder of the repository the editor works in, empty for the root
 * @param toolchainEnabled whether this deployment serves the language
 * @param composed whether the challenge was created by the composition-aware flow, so its composition rules apply
 * @param stackId the web stack the challenge was created with, null when it names none
 */
@SuppressWarnings("PMD.CommentSize")
public record TemplateContentFacts(ProgrammingLanguage language, ChallengeType type, FrontendKind frontendKind,
        ProjectLayout layout, String editorRoot, boolean toolchainEnabled, boolean composed, String stackId) {

    /**
     * Facts of a challenge that names no web stack.
     * @param declaredLanguage the declared programming language, null when the catalog row names none
     * @param declaredType the challenge type, null for a legacy row
     * @param declaredFrontend the frontend kind of the type
     * @param projectLayout the project layout the toolchain of the language prescribes
     * @param root the folder of the repository the editor works in, empty for the root
     * @param enabled whether this deployment serves the language
     * @param composedFlow whether the challenge was created by the composition-aware flow
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public TemplateContentFacts(ProgrammingLanguage declaredLanguage, ChallengeType declaredType,
            FrontendKind declaredFrontend, ProjectLayout projectLayout, String root, boolean enabled,
            boolean composedFlow) {
        this(declaredLanguage, declaredType, declaredFrontend, projectLayout, root, enabled, composedFlow, null);
    }

    /**
     * Facts of a challenge that was not created by the composition-aware flow.
     * @param declaredLanguage the declared programming language, null when the catalog row names none
     * @param declaredType the challenge type, null for a legacy row
     * @param declaredFrontend the frontend kind of the type
     * @param projectLayout the project layout the toolchain of the language prescribes
     * @param root the folder of the repository the editor works in, empty for the root
     * @param enabled whether this deployment serves the language
     */
    public TemplateContentFacts(ProgrammingLanguage declaredLanguage, ChallengeType declaredType,
            FrontendKind declaredFrontend, ProjectLayout projectLayout, String root, boolean enabled) {
        this(declaredLanguage, declaredType, declaredFrontend, projectLayout, root, enabled, false, null);
    }
}
