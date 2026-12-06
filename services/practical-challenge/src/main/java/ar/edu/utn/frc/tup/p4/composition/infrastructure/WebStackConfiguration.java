package ar.edu.utn.frc.tup.p4.composition.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.HttpServiceStackPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.RuntimeImagePort;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionCapabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.StackBaseTemplates;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackAvailabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackTemplateSources;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.services.PracticalTechnologyCatalogService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ResourceLoader;

/** Wires the web stack template resolver and availability from {@code app.fullstack}. */
@Configuration
@SuppressWarnings("PMD.CommentSize")
public class WebStackConfiguration {

    /**
     * Creates the resolver of pinned web stack templates.
     * @param properties the opt-in settings
     * @param workspace reads the template files
     * @return the resolver
     */
    @Bean
    public WebStackTemplateSources webStackTemplateSources(WebStackProperties properties,
            WorkspaceService workspace) {
        return new WebStackTemplateSources(properties::settingsOf, (repository, commitSha, organizationId) ->
                workspace.getBaseTemplateFiles(workspace.resolveTemplateSource(organizationId).asCourseConfig(),
                        repository, commitSha));
    }

    /**
     * Creates the resolver of the base template of a challenge that names a web stack.
     * @param stacks availability of the stacks of the contract
     * @param templates pins of those stacks
     * @param properties the opt-in settings
     * @return the resolver
     */
    @Bean
    public StackBaseTemplates stackBaseTemplates(WebStackAvailabilityService stacks,
            WebStackTemplateSources templates, WebStackProperties properties) {
        return new StackBaseTemplates(stacks, templates, properties::settingsOf);
    }

    /**
     * Creates the availability service. The contract is read once; an unreadable one stops the startup.
     * @param properties the opt-in settings
     * @param loader resolves the contract location
     * @param catalog the technology catalog
     * @param templates the template resolver
     * @param httpServices the HTTP service ports of the deployment stack; none counts as available when absent
     * @param runtimeImages the runtime images of the deployment stack; none counts as available when absent
     * @return the service
     */
    @Bean
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public WebStackAvailabilityService webStackAvailabilityService(WebStackProperties properties,
            ResourceLoader loader, PracticalTechnologyCatalogService catalog, WebStackTemplateSources templates,
            ObjectProvider<HttpServiceStackPort> httpServices, ObjectProvider<RuntimeImagePort> runtimeImages) {
        WebStackContract contract = properties.contract(loader);
        return new WebStackAvailabilityService(() -> contract, catalog::unavailableReason, templates,
                properties::settingsOf, CompositionCapabilityService.httpServiceOf(httpServices.getIfAvailable()),
                WebStackAvailabilityService.imageProblemOf(runtimeImages.getIfAvailable()));
    }
}
