package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionReadService;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse;
import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.model.ApplicabilityRevision;
import ar.edu.utn.frc.tup.p4.criteria.model.ComponentScope;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionDescriptor;
import ar.edu.utn.frc.tup.p4.criteria.model.LanguageSupport;
import ar.edu.utn.frc.tup.p4.criteria.preset.CriteriaPresets;
import ar.edu.utn.frc.tup.p4.criteria.spec.ComponentResolver;
import ar.edu.utn.frc.tup.p4.dtos.ChallengeComponentsResponse;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinition;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinitions;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The components of a composed challenge seen from the rubrics: which component a criterion can point at, the
 * language it is measured with and the criteria that apply to that language. The composition is read from the
 * challenge repository only when somebody asks for a component, so a rubric without components never touches it.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChallengeCriteriaComponents {

    /** Reader of the composition; absent when the deployment does not offer it. */
    private final ObjectProvider<CompositionReadService> composition;

    /** The closed catalog of criteria. */
    private final CriteriaCatalog catalog;

    /**
     * Resolver of the components of a challenge. It reads the composition the first time it is used.
     * @param challengeId the challenge
     * @param callerId the professor saving the rubric
     * @return the resolver; without components when the challenge has no composition
     */
    public ComponentResolver resolverFor(String challengeId, String callerId) {
        return new ComponentResolver() {
            /** Components of the challenge, read only once. */
            private List<ComponentScope> loaded;

            @Override
            public Optional<ComponentScope> resolve(String componentId) {
                return scopes().stream().filter(scope -> scope.id().equals(componentId)).findFirst();
            }

            @Override
            public List<String> ids() {
                return scopes().stream().map(ComponentScope::id).toList();
            }

            private List<ComponentScope> scopes() {
                if (loaded == null) {
                    loaded = scopesOf(challengeId, callerId);
                }
                return loaded;
            }
        };
    }

    /**
     * The components of the challenge with the criteria that apply to each one, so the client can offer them.
     * @param challengeId the challenge
     * @param callerId the professor
     * @return one entry per component; empty when the challenge has no composition
     */
    public ChallengeComponentsResponse describe(String challengeId, String callerId) {
        List<ChallengeComponentsResponse.Component> components = new ArrayList<>();
        for (CompositionReadResponse.ComponentView view : views(challengeId, callerId)) {
            Optional<ProgrammingLanguage> language = languageOf(view.technologyId());
            if (language.isPresent()) {
                components.add(new ChallengeComponentsResponse.Component(view.id(), view.technologyId(),
                        view.function(), view.root(), language.get().name(), criteriaFor(language.get())));
            }
        }
        return new ChallengeComponentsResponse(challengeId, components);
    }

    /**
     * The shape of a challenge used to choose its presets: language, web framework and components.
     * @param challengeId the challenge
     * @param callerId the professor
     * @param language the language of the rubric
     * @return the shape; without components when the challenge has no composition
     */
    public CriteriaPresets.ChallengeShape shapeOf(String challengeId, String callerId, ProgrammingLanguage language) {
        List<ComponentScope> scopes = new ArrayList<>();
        String framework = null;
        for (CompositionReadResponse.ComponentView view : views(challengeId, callerId)) {
            Optional<ProgrammingLanguage> componentLanguage = languageOf(view.technologyId());
            if (componentLanguage.isPresent()) {
                scopes.add(new ComponentScope(view.id(), view.root(), componentLanguage.get(), view.function()));
            }
            framework = framework != null ? framework : frameworkOf(view.stackId());
        }
        return new CriteriaPresets.ChallengeShape(language, framework, List.copyOf(scopes));
    }

    // Web framework of a stack of the contract: `spring-boot*` is Spring Boot and `aspnet-core*` is ASP.NET Core.
    private static String frameworkOf(String stackId) {
        if (stackId == null) {
            return null;
        }
        if (stackId.startsWith("spring-boot")) {
            return CriteriaPresets.SPRING_BOOT;
        }
        return stackId.startsWith("aspnet-core") ? CriteriaPresets.ASPNET_CORE : null;
    }

    private List<ChallengeComponentsResponse.Criterion> criteriaFor(ProgrammingLanguage language) {
        List<ChallengeComponentsResponse.Criterion> criteria = new ArrayList<>();
        // A component is measured with the current applicability: a new criterion is written with the current revision.
        for (CriterionDescriptor descriptor : catalog.descriptors()) {
            LanguageSupport support = descriptor.supportFor(language, ApplicabilityRevision.CURRENT);
            if (support.applicability() != ar.edu.utn.frc.tup.p4.criteria.model.Applicability.NOT_APPLICABLE) {
                criteria.add(new ChallengeComponentsResponse.Criterion(descriptor.id(), descriptor.name(),
                        support.applicability().name(), support.reason()));
            }
        }
        return criteria;
    }

    private List<ComponentScope> scopesOf(String challengeId, String callerId) {
        List<ComponentScope> scopes = new ArrayList<>();
        for (CompositionReadResponse.ComponentView view : views(challengeId, callerId)) {
            languageOf(view.technologyId()).ifPresent(language -> scopes.add(
                    new ComponentScope(view.id(), view.root(), language, view.function())));
        }
        return List.copyOf(scopes);
    }

    private List<CompositionReadResponse.ComponentView> views(String challengeId, String callerId) {
        CompositionReadService reader = composition.getIfAvailable();
        if (reader == null) {
            return List.of();
        }
        CompositionReadResponse response = reader.read(challengeId, callerId);
        return response.components() == null ? List.of() : response.components();
    }

    /**
     * Language the files of a composition technology are measured with. Angular is read as TypeScript; a
     * technology that is not a language (the H2 persistence) has no criteria.
     * @param technologyId the id of the catalog technology
     * @return the language, or empty when the technology has no code to measure
     */
    static Optional<ProgrammingLanguage> languageOf(String technologyId) {
        Optional<TechnologyDefinition> definition = TechnologyDefinitions.byId(technologyId);
        if (definition.isEmpty() || definition.get().capabilities().contains("PERSISTENCE")) {
            return Optional.empty();
        }
        if (definition.get().language() != null) {
            return Optional.of(definition.get().language());
        }
        return ProgrammingLanguage.fromStoredName(definition.get().technology().toUpperCase(Locale.ROOT));
    }
}
