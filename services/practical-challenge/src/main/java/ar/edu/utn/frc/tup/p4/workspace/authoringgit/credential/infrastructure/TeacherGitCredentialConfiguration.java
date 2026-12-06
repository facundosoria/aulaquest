package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the typed configuration of the teacher Git credential module.
 */
@Configuration
@EnableConfigurationProperties(TeacherGitCredentialProperties.class)
public class TeacherGitCredentialConfiguration {
}
