package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive;

import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure.TeacherGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.PreReceiveSettings;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationProperties;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationService;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wiring of the validation that runs before a teacher push is forwarded. It is kept apart from the wiring of the proxy
 * itself, which only receives the validator.
 */
@Configuration
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class TeacherGitPreReceiveConfiguration {

    /**
     * Builds the validator. Without the template validation module the push goes through as it always did.
     * @param validation the template validation, when the module is present
     * @param workspace the authoring service
     * @param settings validation settings
     * @param preReceive pre-receive settings
     * @param properties teacher Git configuration
     * @param upstreamPort upstream transport
     * @return the validator
     */
    @Bean
    @SuppressWarnings("PMD.ExcessiveParameterList")
    TeacherGitPreReceiveValidator teacherGitPreReceiveValidator(ObjectProvider<TemplateValidationService> validation,
            WorkspaceService workspace, TemplateValidationProperties settings, PreReceiveSettings preReceive,
            TeacherGitProperties properties, TeacherGitUpstreamPort upstreamPort) {
        TemplateValidationService service = validation.getIfAvailable();
        return service == null ? TeacherGitPreReceiveValidator.none()
                : new JGitTeacherGitPreReceiveValidator(service, workspace, settings, preReceive, properties,
                        upstreamPort);
    }
}
