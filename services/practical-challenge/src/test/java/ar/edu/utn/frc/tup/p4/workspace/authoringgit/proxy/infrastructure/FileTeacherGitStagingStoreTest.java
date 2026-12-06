package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Bounded staged replay storage. */
class FileTeacherGitStagingStoreTest {

    @TempDir
    Path directory;

    @Test
    void stagesTheExactBodyAndReplaysIt() throws IOException {
        byte[] body = "0000PACKdata".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        TeacherGitStagingStore.StagedRequest staged;
        try (TeacherGitStagingStore.StagedRequest request = store(100).stage(new ByteArrayInputStream(body),
                body.length)) {
            staged = request;
            assertThat(request.length()).isEqualTo(body.length);
            try (var stream = request.open()) {
                assertThat(stream.readAllBytes()).isEqualTo(body);
            }
            assertThat(request.readPrefix(4)).isEqualTo("0000".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            assertThat(Files.exists(request.path())).isTrue();
        }
        assertThat(Files.exists(staged.path())).isFalse();
    }

    @Test
    void rejectsADeclaredLengthAboveTheBoundWithoutReading() {
        assertThatThrownBy(() -> store(10).stage(new ByteArrayInputStream(new byte[100]), 100))
                .isInstanceOf(TeacherGitRequestTooLargeException.class);
    }

    @Test
    void enforcesTheBoundForAnUnknownChunkedLengthAndCleansUp() throws IOException {
        assertThatThrownBy(() -> store(10).stage(new ByteArrayInputStream(new byte[100]), -1))
                .isInstanceOf(TeacherGitRequestTooLargeException.class);
        assertThat(Files.list(directory)).isEmpty();
    }

    @Test
    void deletesTheStageWhenTheClientStreamFails() {
        var failing = new java.io.InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("client disconnected");
            }
        };

        assertThatThrownBy(() -> store(100).stage(failing, -1)).isInstanceOf(IOException.class);
    }

    private FileTeacherGitStagingStore store(long max) {
        return new FileTeacherGitStagingStore(directory, max);
    }
}
