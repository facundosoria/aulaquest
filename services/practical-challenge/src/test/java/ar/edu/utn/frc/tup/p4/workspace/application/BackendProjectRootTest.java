package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BackendProjectRootTest {

    @Test
    void usesTheComponentsRootWhenTheLayoutFlagSaysSo() {
        assertThat(BackendProjectRoot.resolve("spring-boot", true,
                List.of(new WorkspaceFile("README.md", "# Project")), ""))
                .isEqualTo("components/api");
    }

    @Test
    void detectsALegacyStackTreeUnderTheComponentsRoot() {
        assertThat(BackendProjectRoot.resolve("spring-boot", false,
                List.of(new WorkspaceFile("components/api/pom.xml", "<project/>")), ""))
                .isEqualTo("components/api");
    }

    @Test
    void keepsTheEditorRootWithoutAStackOrComponentsTree() {
        assertThat(BackendProjectRoot.resolve(null, false,
                List.of(new WorkspaceFile("pom.xml", "<project/>")), ""))
                .isEmpty();
        assertThat(BackendProjectRoot.resolve("spring-boot", false,
                List.of(new WorkspaceFile("pom.xml", "<project/>")), "template"))
                .isEqualTo("template");
    }

    @Test
    void ignoresNullDraftEntries() {
        assertThat(BackendProjectRoot.resolve("spring-boot", false,
                java.util.Arrays.asList(null, new WorkspaceFile("components/api/pom.xml", "<project/>")), ""))
                .isEqualTo("components/api");
    }
}
