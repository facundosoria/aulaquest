package ar.edu.utn.frc.tup.p4.engine.input;

import ar.edu.utn.frc.tup.p4.dtos.EvaluationRequest;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRequest.SourceFileRequest;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRequestException;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SandboxRequestMapperTest {

    private final SandboxRequestMapper mapper = new SandboxRequestMapper(
            new ToolchainRegistry(List.of(new JavaToolchainModule())));

    @Test
    void turnsASingleCodeStringIntoMainJava() {
        List<SourceFile> files = mapper.toSourceFiles(request("class Main {}", null));

        assertEquals(1, files.size());
        assertEquals("Main.java", files.get(0).getPath());
        assertEquals("class Main {}", files.get(0).getContent());
    }

    @Test
    void rejectsASingleCodeStringWhenNoToolchainServesTheLanguage() {
        EvaluationRequest withoutLanguage = request("class Main {}", null);
        withoutLanguage.setLanguage(null);

        assertThrows(InvalidEvaluationRequestException.class, () -> mapper.toSourceFiles(withoutLanguage));
    }

    @Test
    void prefersTheExplicitFilesOverTheCodeString() {
        List<SourceFile> files = mapper.toSourceFiles(request("ignored", List.of(
                file("app/Main.java", "class Main {}"), file("app/Util.java", "class Util {}"))));

        assertEquals(List.of("app/Main.java", "app/Util.java"),
                files.stream().map(SourceFile::getPath).toList());
    }

    @Test
    void rejectsARequestWithoutCodeNorFiles() {
        assertThrows(InvalidEvaluationRequestException.class, () -> mapper.toSourceFiles(request("  ", null)));
        assertThrows(InvalidEvaluationRequestException.class, () -> mapper.toSourceFiles(request(null, List.of())));
    }

    @Test
    void rejectsPathsThatEscapeTheSolutionRoot() {
        for (String path : List.of("../Main.java", "a/../../Main.java", "/etc/passwd", "..", ".", " ", "bad\0name")) {
            assertThrows(InvalidEvaluationRequestException.class,
                    () -> mapper.toSourceFiles(request(null, List.of(file(path, "x")))), path);
        }
    }

    @Test
    void acceptsAPathThatStaysInsideTheRootAfterNormalizing() {
        List<SourceFile> files = mapper.toSourceFiles(request(null, List.of(file("a/../Main.java", "x"))));

        assertEquals(1, files.size());
    }

    @Test
    void rejectsAPathThatIsTooLong() {
        String longPath = "a".repeat(SandboxRequestMapper.MAX_PATH_LENGTH + 1) + ".java";

        assertThrows(InvalidEvaluationRequestException.class,
                () -> mapper.toSourceFiles(request(null, List.of(file(longPath, "x")))));
    }

    @Test
    void rejectsRepeatedPathsEvenIfWrittenDifferently() {
        InvalidEvaluationRequestException rejection = assertThrows(InvalidEvaluationRequestException.class,
                () -> mapper.toSourceFiles(request(null, List.of(file("Main.java", "a"), file("./Main.java", "b")))));
        assertEquals(java.util.Map.of("path", "./Main.java"), rejection.getParams());
    }

    @Test
    void rejectsTooManyFiles() {
        List<SourceFileRequest> files = new ArrayList<>();
        for (int index = 0; index <= SandboxRequestMapper.MAX_FILES; index++) {
            files.add(file("F" + index + ".java", "x"));
        }

        InvalidEvaluationRequestException rejection = assertThrows(InvalidEvaluationRequestException.class,
                () -> mapper.toSourceFiles(request(null, files)));
        assertEquals(java.util.Map.of("maxFiles", SandboxRequestMapper.MAX_FILES), rejection.getParams());
    }

    @Test
    void rejectsAPayloadOverTheSizeLimit() {
        String hugeContent = "a".repeat(SandboxRequestMapper.MAX_TOTAL_BYTES + 1);

        InvalidEvaluationRequestException rejection = assertThrows(InvalidEvaluationRequestException.class,
                () -> mapper.toSourceFiles(request(hugeContent, null)));
        assertEquals(java.util.Map.of("maxBytes", SandboxRequestMapper.MAX_TOTAL_BYTES), rejection.getParams());
    }

    @Test
    void countsTheSizeInBytesNotInCharacters() {
        String multiByte = "é".repeat(SandboxRequestMapper.MAX_TOTAL_BYTES / 2 + 1);

        assertThrows(InvalidEvaluationRequestException.class,
                () -> mapper.toSourceFiles(request(multiByte, null)));
    }

    @Test
    void returnsAnImmutableList() {
        List<SourceFile> files = mapper.toSourceFiles(request("class Main {}", null));

        assertThrows(UnsupportedOperationException.class, () -> files.add(files.get(0)));
    }

    @Test
    void encodesTheContentInBase64AndKeepsThePath() {
        List<SourceFile> files = List.of(
                SourceFile.builder().path("Main.java").content("café").build(),
                SourceFile.builder().path("Empty.java").content(null).build());

        List<EncodedSourceFile> encoded = mapper.toEncodedFiles(files);

        assertEquals("Main.java", encoded.get(0).getPath());
        assertEquals("café", new String(Base64.getDecoder().decode(encoded.get(0).getContentBase64()),
                StandardCharsets.UTF_8));
        assertEquals("", encoded.get(1).getContentBase64());
    }

    private EvaluationRequest request(String code, List<SourceFileRequest> files) {
        return EvaluationRequest.builder()
                .submissionId("submission-1")
                .challengeId("challenge-1")
                .language(ProgrammingLanguage.JAVA)
                .code(code)
                .files(files)
                .build();
    }

    private SourceFileRequest file(String path, String content) {
        return SourceFileRequest.builder().path(path).content(content).build();
    }
}
