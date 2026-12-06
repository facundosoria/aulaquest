package ar.edu.utn.frc.tup.p4;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** Guards the reporting boundary using compiled classpath references. */
@Tag("unit")
@DisplayName("Reporting audit dependency boundary")
class ArchitectureAuditDependencyTest {

    /** Production classes only, including nested classes and subpackages. */
    private static final String REPORTING_CLASSES =
            "classpath*:ar/edu/utn/frc/tup/p4/reporting/**/*.class";
    /** JVM internal package name as stored in class constant pools. */
    private static final String FORBIDDEN_PACKAGE =
            "ar/edu/utn/frc/tup/p4/administration/repositories/";

    /** Rejects direct references without loading or initializing classes.
     * @throws IOException when a compiled class cannot be read
     */
    @Test
    @DisplayName("Reporting classes never reference administration repositories")
    void reportingClasses_repositoryReferences_doNotCrossBoundary() throws IOException {
        // GIVEN
        Resource[] classes = new PathMatchingResourcePatternResolver().getResources(REPORTING_CLASSES);
        assertThat(classes).as("The scan must discover compiled reporting classes").isNotEmpty();
        // WHEN
        for (Resource resource : classes) {
            if (!resource.getURL().toString().contains("/test-classes/")) {
                String bytecode;
                try (InputStream input = resource.getInputStream()) {
                    bytecode = new String(input.readAllBytes(), StandardCharsets.ISO_8859_1);
                }
                // THEN
                assertThat(bytecode).as("Forbidden repository dependency in %s", resource)
                        .doesNotContain(FORBIDDEN_PACKAGE, FORBIDDEN_PACKAGE.replace('/', '.'));
            }
        }
    }
}
