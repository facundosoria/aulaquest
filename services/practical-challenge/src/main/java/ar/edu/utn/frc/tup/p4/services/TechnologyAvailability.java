package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinition;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;

import java.util.Arrays;

/**
 * Decides, for this deployment, whether a developer-maintained definition can be selected.
 * The technology catalog and the language metadata both read it, so they cannot disagree.
 * Availability of a definition is not proof that every composition of it can run.
 */
@SuppressWarnings("PMD.CommentSize")
final class TechnologyAvailability {

    /** Enabled execution toolchains. */
    private final ToolchainRegistry toolchains;
    /** SQL query feature switch. */
    private final SqlFeature sql;
    /** Configured frontend composition resolver. */
    private final DeployableFrontendKinds frontendKinds;
    /** Base template that challenge creation can resolve for an enabled language. */
    private final BaseTemplatePrerequisite templates;

    TechnologyAvailability(ToolchainRegistry toolchainRegistry, SqlFeature sqlFeature,
            DeployableFrontendKinds deployableFrontendKinds, BaseTemplatePrerequisite templatePrerequisite) {
        this.toolchains = toolchainRegistry;
        this.sql = sqlFeature;
        this.frontendKinds = deployableFrontendKinds;
        this.templates = templatePrerequisite;
    }

    /**
     * Says why a definition is not available. An enabled language whose base template cannot be resolved gets its
     * own reason, so it is not mistaken for a language that is switched off.
     * @param definition an unavailable definition
     * @return the reason to publish
     */
    String unavailableReason(TechnologyDefinition definition) {
        if (definition.availability() == TechnologyDefinition.Availability.TOOLCHAIN
                && toolchains.isEnabled(definition.language())) {
            return templates.unmetReason(definition.language());
        }
        return definition.unavailableReason();
    }

    boolean isAvailable(TechnologyDefinition definition) {
        if (definition.language() == ProgrammingLanguage.CSHARP
                || definition.language() == ProgrammingLanguage.SQL) {
            return true;
        }
        return switch (definition.availability()) {
            case TOOLCHAIN -> toolchains.isEnabled(definition.language()) && templates.isMet(definition.language());
            case SQL_QUERY_FEATURE -> sql.isEnabled();
            // Angular composes on top of any backend stack whose language serves a frontend and whose template
            // resolves, as the frontend rule does; one such backend is enough to advertise the composition.
            case ANGULAR_COMPOSITION -> Arrays.stream(ProgrammingLanguage.values())
                    .filter(PracticalChallengeCatalog::supportsFrontend)
                    .anyMatch(language -> frontendKinds.of(language).contains(FrontendKind.ANGULAR));
            // H2 is offered when the deployment names and pins a verified Java plus H2 base template.
            case H2_COMPOSITION -> toolchains.isEnabled(ProgrammingLanguage.JAVA) && templates.isH2Met();
        };
    }
}
