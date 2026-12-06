package ar.edu.utn.frc.tup.p4.workspace.validation;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.BlobSource;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A repository branch described in memory for the golden tests of the validation: regular files with their bytes,
 * symbolic links and submodules, exactly as the provider would list them. It also reads the bytes back, so the whole
 * validation runs without any provider.
 */
final class RepoFixture {

    private static final String SHA = "a".repeat(40);

    private final Map<String, GitTreeEntry> entries = new LinkedHashMap<>();

    private final Map<String, byte[]> contents = new HashMap<>();

    RepoFixture file(String path, String content) {
        return bytes(path, content.getBytes(StandardCharsets.UTF_8));
    }

    RepoFixture bytes(String path, byte[] content) {
        entries.put(path, new GitTreeEntry(path, "100644", "blob", (long) content.length, blobId(path)));
        contents.put(path, content);
        return this;
    }

    RepoFixture symlink(String path, String target) {
        entries.put(path, new GitTreeEntry(path, "120000", "blob", (long) target.length(), blobId(path)));
        contents.put(path, target.getBytes(StandardCharsets.UTF_8));
        return this;
    }

    RepoFixture submodule(String path) {
        entries.put(path, new GitTreeEntry(path, "160000", "commit", null, blobId(path)));
        return this;
    }

    RepoFixture sized(String path, long declaredSize) {
        GitTreeEntry real = entries.get(path);
        entries.put(path, new GitTreeEntry(path, real.mode(), real.type(), declaredSize, real.blobSha()));
        return this;
    }

    TemplateTree main() {
        return new TemplateTree(TemplateTree.MAIN, SHA, new ArrayList<>(entries.values()));
    }

    TemplateTree tests() {
        return new TemplateTree(TemplateTree.TESTS, "b".repeat(40), new ArrayList<>(entries.values()));
    }

    /**
     * The bytes of every regular file of the fixture that fits the bound, as a provider would return them.
     * @return the blob source
     */
    BlobSource source() {
        return (tree, wanted, max) -> {
            Map<String, byte[]> read = new HashMap<>();
            for (GitTreeEntry entry : wanted) {
                byte[] bytes = contents.get(entry.path());
                if (entry.isRegularFile() && bytes != null && bytes.length <= max) {
                    read.put(entry.path(), bytes);
                }
            }
            return read;
        };
    }

    private static String blobId(String path) {
        return Integer.toHexString(path.hashCode());
    }
}
