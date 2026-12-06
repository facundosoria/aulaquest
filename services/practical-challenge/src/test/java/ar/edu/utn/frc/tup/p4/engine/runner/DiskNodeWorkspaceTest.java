package ar.edu.utn.frc.tup.p4.engine.runner;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.assertj.core.api.Assertions.*;

class DiskNodeWorkspaceTest {
    @Test
    void rejectsPortableTraversalAndAbsolutePathsAndCleansOnFailure() {
        Path root;
        try (var workspace = new DiskNodeWorkspace()) {
            root = workspace.root();
            for (String path : new String[]{"../escape", "/absolute", "C:/absolute", "..\\escape", "", "."}) {
                assertThatThrownBy(() -> workspace.write(path, "bad")).isInstanceOf(IllegalArgumentException.class);
            }
        }
        assertThat(root).doesNotExist();
    }

    @Test
    void writesNestedSourcesAndReadsOnlyABoundedReport() throws Exception {
        Path root;
        try (var workspace = new DiskNodeWorkspace()) {
            root = workspace.root();
            workspace.write("src/index.js", "source");
            assertThat(workspace.exists("src/index.js")).isTrue();
            assertThat(workspace.exists("package-lock.json")).isFalse();
            workspace.write(DiskNodeWorkspace.REPORT_FILENAME, "<testsuites/>");
            assertThat(new String(workspace.report(), java.nio.charset.StandardCharsets.UTF_8)).isEqualTo("<testsuites/>");
            Files.write(root.resolve(DiskNodeWorkspace.REPORT_FILENAME), new byte[VitestJunitReportMapper.MAX_BYTES + 1]);
            assertThatThrownBy(workspace::report).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(root).doesNotExist();
    }
}
