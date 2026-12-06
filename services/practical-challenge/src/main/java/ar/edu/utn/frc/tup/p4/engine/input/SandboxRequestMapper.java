package ar.edu.utn.frc.tup.p4.engine.input;

import ar.edu.utn.frc.tup.p4.dtos.EvaluationRequest;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRequestException;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Border of the engine: turns the snapshot the front sends into the
 * validated {@link SourceFile} list that feeds both the static analysis and
 * the sandbox, and encodes it for a sandbox reached by message. The list it
 * returns is the one and only copy of the solution, so what is analyzed is
 * exactly what is executed.
 */
@Component
@RequiredArgsConstructor
public class SandboxRequestMapper {

    /**
     * Maximum number of files in one solution. Mirrors
     * {@code AssessmentSubmitService.MAX_FILES}: a tree the submit path already
     * accepted must not be rejected later at the engine boundary.
     */
    static final int MAX_FILES = 500;

    /**
     * Maximum length of a file path.
     */
    static final int MAX_PATH_LENGTH = 255;

    /**
     * Maximum total size of the solution's content, in UTF-8 bytes. Mirrors
     * {@code AssessmentSubmitService.MAX_TOTAL_BYTES} (5 MiB): the sandbox reads
     * the repository by reference, so this is a sanity bound, not the transport
     * size.
     */
    static final int MAX_TOTAL_BYTES = 5 * 1024 * 1024;

    /**
     * Stand-in solution root used to check that no path escapes it.
     */
    private static final Path ROOT = Path.of("solution-root");

    /**
     * Toolchains of the supported languages, which name the single-file
     * solution and reject a language nobody serves.
     */
    private final ToolchainRegistry toolchains;

    /**
     * Builds the validated snapshot: the explicit files if there are any, or
     * the code as a single file otherwise.
     * @param request the evaluation request
     * @return the immutable list of source files
     * @throws InvalidEvaluationRequestException if there is no code, the
     *         language is unsupported, a path is unsafe or the payload is big
     */
    public List<SourceFile> toSourceFiles(EvaluationRequest request) {
        List<SourceFile> files = hasFiles(request) ? explicitFiles(request) : singleFile(request);
        validate(files);
        return List.copyOf(files);
    }

    /**
     * Validates a snapshot the server read itself, with the client's limits.
     * @param files the files read from the delivered commit
     * @return the immutable list of source files
     * @throws InvalidEvaluationRequestException if there is no file, a path is
     *         unsafe or the payload is big
     */
    public List<SourceFile> validated(List<SourceFile> files) {
        if (files.isEmpty()) {
            throw new InvalidEvaluationRequestException("The delivered submission has no solution files");
        }
        validate(files);
        return List.copyOf(files);
    }

    /**
     * Encodes the content of every file in base64, ready to be sent to the
     * sandbox in a message.
     * @param files the solution's source files
     * @return the same files with their content encoded
     */
    public List<EncodedSourceFile> toEncodedFiles(List<SourceFile> files) {
        return files.stream()
                .map(file -> new EncodedSourceFile(file.getPath(), encode(file.getContent())))
                .toList();
    }

    private boolean hasFiles(EvaluationRequest request) {
        return request.getFiles() != null && !request.getFiles().isEmpty();
    }

    private List<SourceFile> explicitFiles(EvaluationRequest request) {
        return request.getFiles().stream()
                .map(file -> SourceFile.builder().path(file.getPath()).content(file.getContent()).build())
                .toList();
    }

    private List<SourceFile> singleFile(EvaluationRequest request) {
        if (request.getCode() == null || request.getCode().isBlank()) {
            throw new InvalidEvaluationRequestException("The solution needs code or at least one file");
        }
        return List.of(SourceFile.builder()
                .path(defaultSolutionFile(request.getLanguage()))
                .content(request.getCode())
                .build());
    }

    /**
     * Name the toolchain of a language gives to a solution sent as a single
     * code string.
     * @param language the language of the request
     * @return the file name declared by the toolchain
     * @throws InvalidEvaluationRequestException if no toolchain serves it
     */
    private String defaultSolutionFile(ProgrammingLanguage language) {
        return toolchains.find(language)
                .map(toolchain -> toolchain.descriptor().defaultSolutionFile())
                .orElseThrow(() -> new InvalidEvaluationRequestException(
                        "No toolchain supports the language: " + language));
    }

    private void validate(List<SourceFile> files) {
        if (files.size() > MAX_FILES) {
            throw new InvalidEvaluationRequestException("The solution has more than " + MAX_FILES + " files",
                    Map.of("maxFiles", MAX_FILES));
        }
        Set<String> paths = new HashSet<>();
        long totalBytes = 0;
        for (SourceFile file : files) {
            requireSafePath(file.getPath());
            if (!paths.add(Path.of(file.getPath()).normalize().toString())) {
                throw new InvalidEvaluationRequestException("Repeated file path: " + file.getPath(),
                        Map.of("path", file.getPath()));
            }
            totalBytes += sizeOf(file);
        }
        if (totalBytes > MAX_TOTAL_BYTES) {
            throw new InvalidEvaluationRequestException(
                    "The solution is larger than " + MAX_TOTAL_BYTES + " bytes", Map.of("maxBytes", MAX_TOTAL_BYTES));
        }
    }

    private void requireSafePath(String path) {
        if (path == null || path.isBlank() || path.length() > MAX_PATH_LENGTH || path.indexOf('\0') >= 0) {
            throw new InvalidEvaluationRequestException("Invalid file path");
        }
        try {
            Path resolved = ROOT.resolve(path).normalize();
            if (!resolved.startsWith(ROOT) || resolved.equals(ROOT)) {
                throw new InvalidEvaluationRequestException("Unsafe file path outside the solution: " + path);
            }
        } catch (InvalidPathException invalidPath) {
            throw new InvalidEvaluationRequestException("Invalid file path: " + path, invalidPath);
        }
    }

    private long sizeOf(SourceFile file) {
        String content = file.getContent();
        return content == null ? 0 : content.getBytes(StandardCharsets.UTF_8).length;
    }

    private String encode(String content) {
        String safeContent = content == null ? "" : content;
        return Base64.getEncoder().encodeToString(safeContent.getBytes(StandardCharsets.UTF_8));
    }
}
