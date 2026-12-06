package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateContentFacts;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitCommand;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitProxyService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitResult;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamRequest;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamResponse;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure.FileTeacherGitStagingStore;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure.TeacherGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure.TeacherGitUpstreamResolver;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web.TeacherGitService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersion;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteLease;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWritePlan;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.PreReceiveSettings;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationProperties;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationService;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidator;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.ValidationMode;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.infrastructure.TemplateValidationStore;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.BinaryFileRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.BuildConfigRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.CaseCollisionRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.DescriptorSyntaxRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.GeneratedDirectoryRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.LanguageConsistencyRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.LimitsRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.PathSafetyRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.PrivateMaterialRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.RequiredFilesRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.SecretRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.TestsPresenceRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ToolchainEnabledRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.UnsupportedEntryRule;

import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.transport.PacketLineOut;
import org.eclipse.jgit.transport.RefAdvertiser.PacketLineOutRefAdvertiser;
import org.eclipse.jgit.transport.ReceivePack;
import org.eclipse.jgit.transport.UploadPack;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * A teacher proxy wired to the real validator, the real rules and a real Git: the pushes are built by the git command
 * line (so the packs are real and thin) and the upstream is a JGit server over a bare repository, in process. The
 * lease coordinator is a mock, because what is under test is the order of the proxy and the verdict of the
 * validation, not the journal.
 */
final class PreReceiveHarness implements AutoCloseable {

    static final String CHALLENGE = "challenge-1";

    static final String REPOSITORY = "https://github.com/org/challenge-challenge-1-template";

    static final String MAIN = "refs/heads/main";

    static final String TESTS = "refs/heads/tests";

    static final String ZERO = "0".repeat(40);

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-30T12:00:00Z"), ZoneOffset.UTC);

    final Path root;

    final Path bare;

    final Path spool;

    final Upstream upstream;

    final TemplateValidationProperties settings = new TemplateValidationProperties();

    final PreReceiveSettings preReceive = new PreReceiveSettings();

    final TemplateWriteCoordinator coordinator = mock(TemplateWriteCoordinator.class);

    final TemplateWriteLease lease = new TemplateWriteLease(UUID.randomUUID(), CHALLENGE, "operation", "token",
            Instant.now().plusSeconds(60));

    TeacherGitProxyService service;

    JGitTeacherGitPreReceiveValidator validator;

    /** Threads for the upstream reads; null for the validator's own. */
    java.util.concurrent.ExecutorService readerThreads;

    private final WorkspaceService workspace = mock(WorkspaceService.class);

    PreReceiveHarness(Path temp, ValidationMode mode) throws Exception {
        this.root = temp;
        this.bare = temp.resolve("upstream.git");
        this.spool = temp.resolve("spool");
        Files.createDirectories(spool);
        git(temp, "init", "--bare", "-b", "main", bare.toString());
        this.upstream = new Upstream(bare);
        settings.setMode(mode);
        when(workspace.contentFacts(any())).thenReturn(new TemplateContentFacts(ProgrammingLanguage.JAVA, null,
                FrontendKind.NONE, JavaProjectLayout.INSTANCE, "", true));
        when(workspace.missingContentOf(any(), any(), any())).thenReturn(List.of());
        when(coordinator.acquire(eq(CHALLENGE), any(), any())).thenReturn(lease);
        when(coordinator.plan(eq(lease), any())).thenReturn(mock(TemplateWritePlan.class));
        when(coordinator.renew(lease)).thenReturn(lease);
        when(coordinator.complete(eq(lease), any())).thenReturn(mock(TemplateVersion.class));
        rebuild();
    }

    /** Rebuilds the proxy after a setting changed. */
    void rebuild() {
        PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);
        when(challenges.findByIdWithCatalog(CHALLENGE)).thenReturn(Optional.of(mock(PracticalChallengeEntity.class)));
        TemplateValidationService validation = new TemplateValidationService(workspace,
                new TemplateValidator(rules(), CLOCK), mock(TemplateValidationStore.class), challenges, settings, CLOCK);
        TeacherGitProperties properties = new TeacherGitProperties("https://github.com", 50_000_000L, 65_536, 64,
                1_048_576, Duration.ofSeconds(2), Duration.ofSeconds(30), spool.toString());
        TeacherGitUpstreamResolver resolver = mock(TeacherGitUpstreamResolver.class);
        when(resolver.resolve(CHALLENGE, REPOSITORY)).thenReturn(
                new TeacherGitUpstreamRepository("https://github.com/org/repo.git", "Basic secret"));
        TemplateRefReader refs = challengeId -> new TemplateRefMap(upstream.branches());
        validator = readerThreads == null
                ? new JGitTeacherGitPreReceiveValidator(validation, workspace, settings, preReceive, properties, upstream)
                : new JGitTeacherGitPreReceiveValidator(validation, workspace, settings, preReceive, properties, upstream,
                        readerThreads);
        service = new TeacherGitProxyService(properties, resolver, new FileTeacherGitStagingStore(spool, 50_000_000L),
                upstream, coordinator, refs, validator);
    }

    // ---- driving the proxy -------------------------------------------------------------------------------------

    /** Sends a receive-pack request to the proxy and returns the answer. */
    TeacherGitResult push(byte[] body) {
        return service.forward(new TeacherGitCommand(CHALLENGE, REPOSITORY, TeacherGitService.RECEIVE_PACK,
                new ByteArrayInputStream(body), body.length, "application/x-git-receive-pack-request", null, null));
    }

    static String text(TeacherGitResult result) {
        try (InputStream body = result.body()) {
            return new String(body.readAllBytes(), StandardCharsets.ISO_8859_1);
        } catch (IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    /** Files and folders that remain in the spool directory (staged pushes and temporary repositories). */
    List<String> spoolLeftovers() throws IOException {
        try (var entries = Files.list(spool)) {
            return entries.map(path -> path.getFileName().toString()).toList();
        }
    }

    // ---- building commits and packs with the git command line ----------------------------------------------------

    /**
     * Makes a commit in a scratch repository from a description of its tree, without a working tree, so paths and
     * modes the file system of the test machine would refuse can be used.
     */
    Commit commit(Consumer<Files3> content, String parent) throws Exception {
        Path scratch = root.resolve("scratch");
        if (!Files.exists(scratch)) {
            git(root, "init", "--bare", "-b", "main", scratch.toString());
            git(scratch, "config", "user.email", "teacher@example.test");
            git(scratch, "config", "user.name", "Teacher");
        }
        if (parent != null) {
            git(scratch, "fetch", "-q", bare.toString(), "+refs/heads/*:refs/remotes/up/*");
        }
        Files3 files = new Files3();
        content.accept(files);
        Path index = root.resolve("index-" + UUID.randomUUID());
        Map<String, String> environment = Map.of("GIT_INDEX_FILE", index.toString());
        for (Map.Entry<String, Entry> file : files.entries.entrySet()) {
            String sha = file.getValue().blob == null ? file.getValue().sha
                    : gitIn(scratch, environment, file.getValue().blob, "hash-object", "-w", "--stdin").trim();
            gitIn(scratch, environment, "", "-c", "core.protectNTFS=false", "-c", "core.protectHFS=false",
                    "update-index", "--add", "--cacheinfo", file.getValue().mode + "," + sha + "," + file.getKey());
        }
        String tree = gitIn(scratch, environment, "", "write-tree").trim();
        List<String> args = new ArrayList<>(List.of("commit-tree", tree, "-m", "teacher push"));
        if (parent != null) {
            args.add("-p");
            args.add(parent);
        }
        String sha = gitIn(scratch, Map.of(), "", args.toArray(String[]::new)).trim();
        Files.deleteIfExists(index);
        return new Commit(scratch, sha);
    }

    /** The commit of a valid Java template. */
    Commit validTemplate(String parent) throws Exception {
        return commit(files -> files.text("pom.xml", POM).text("README.md", "# Exercise")
                .text("src/main/java/ar/edu/utn/Main.java", "class Main {}")
                .text("src/test/java/ar/edu/utn/visible/SumaTest.java", "class SumaTest {}"), parent);
    }

    /** Puts a commit in the upstream as if it had been there already, without going through the proxy. */
    void seed(Commit commit, String ref) throws Exception {
        git(commit.repository, "push", "-q", bare.toString(), commit.sha + ":refs/heads/" + ref);
    }

    /** The body of a receive-pack request for a real thin pack from the git command line. */
    byte[] request(Commit commit, String ref, String oldSha, boolean sideband) throws Exception {
        return withPack(command(ref, oldSha, commit.sha, sideband), pack(commit, oldSha));
    }

    byte[] pack(Commit commit, String oldSha) throws Exception {
        String revs = commit.sha + "\n" + (ZERO.equals(oldSha) ? "" : "^" + oldSha + "\n");
        return gitBytes(commit.repository, revs, "pack-objects", "--revs", "--thin", "--stdout",
                "--delta-base-offset");
    }

    static byte[] command(String ref, String oldSha, String newSha, boolean sideband) {
        String capabilities = "report-status " + (sideband ? "side-band-64k " : "") + "agent=test";
        return concat(packet(oldSha + " " + newSha + " " + ref + "\0" + capabilities), "0000".getBytes(
                StandardCharsets.US_ASCII));
    }

    static byte[] withPack(byte[] command, byte[] pack) {
        return concat(command, pack);
    }

    static byte[] concat(byte[] first, byte[] second) {
        byte[] all = new byte[first.length + second.length];
        System.arraycopy(first, 0, all, 0, first.length);
        System.arraycopy(second, 0, all, first.length, second.length);
        return all;
    }

    static byte[] packet(String payload) {
        byte[] bytes = payload.getBytes(StandardCharsets.ISO_8859_1);
        return concat(String.format("%04x", bytes.length + 4).getBytes(StandardCharsets.US_ASCII), bytes);
    }

    @Override
    public void close() {
        upstream.close();
    }

    // ---- git command line --------------------------------------------------------------------------------------

    static String git(Path directory, String... args) throws Exception {
        return gitIn(directory, Map.of(), "", args);
    }

    static String gitIn(Path directory, Map<String, String> environment, String stdin, String... args)
            throws Exception {
        return new String(gitBytes(directory, environment, stdin, args), StandardCharsets.ISO_8859_1);
    }

    static byte[] gitBytes(Path directory, String stdin, String... args) throws Exception {
        return gitBytes(directory, Map.of(), stdin, args);
    }

    private static byte[] gitBytes(Path directory, Map<String, String> environment, String stdin, String... args)
            throws Exception {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile());
        builder.environment().putAll(environment);
        Process process = builder.start();
        process.getOutputStream().write(stdin.getBytes(StandardCharsets.ISO_8859_1));
        process.getOutputStream().close();
        byte[] output = process.getInputStream().readAllBytes();
        byte[] error = process.getErrorStream().readAllBytes();
        assertThat(process.waitFor(60, TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).as(new String(error, StandardCharsets.UTF_8)).isZero();
        return output;
    }

    static final String POM = "<?xml version=\"1.0\"?><project xmlns=\"http://maven.apache.org/POM/4.0.0\">"
            + "<modelVersion>4.0.0</modelVersion></project>";

    static List<TemplateValidationRule> rules() {
        return List.of(new PathSafetyRule(), new CaseCollisionRule(), new UnsupportedEntryRule(), new LimitsRule(),
                new GeneratedDirectoryRule(), new SecretRule(), new BinaryFileRule(), new ToolchainEnabledRule(),
                new RequiredFilesRule(), new PrivateMaterialRule(), new DescriptorSyntaxRule(),
                new BuildConfigRule(), new TestsPresenceRule(), new LanguageConsistencyRule());
    }

    // ---- types -------------------------------------------------------------------------------------------------

    /** A commit in a scratch repository. */
    record Commit(Path repository, String sha) {
    }

    /** The files of a commit being described. */
    static final class Files3 {

        private final Map<String, Entry> entries = new LinkedHashMap<>();

        Files3 text(String path, String content) {
            entries.put(path, new Entry("100644", content, null));
            return this;
        }

        Files3 executable(String path, String content) {
            entries.put(path, new Entry("100755", content, null));
            return this;
        }

        Files3 symlink(String path, String target) {
            entries.put(path, new Entry("120000", target, null));
            return this;
        }

        Files3 submodule(String path, String commit) {
            entries.put(path, new Entry("160000", null, commit));
            return this;
        }
    }

    private static final class Entry {

        private final String mode;

        private final String blob;

        private final String sha;

        private Entry(String fileMode, String content, String commit) {
            this.mode = fileMode;
            this.blob = content;
            this.sha = commit;
        }
    }

    /** A JGit server over a bare repository that plays the Git provider. */
    static final class Upstream implements TeacherGitUpstreamPort, AutoCloseable {

        final AtomicInteger uploadPacks = new AtomicInteger();

        final AtomicInteger receivePacks = new AtomicInteger();

        private final Repository repository;

        /** When set, the next upload-pack request fails with this status. */
        volatile int failUploadPackWith;

        /** When not negative, the upload-pack answer sends this many bytes and then stalls. */
        volatile int stallUploadPackAfter = -1;

        /** Whether the stalled answer ignores being closed or interrupted, until {@link #unstall} is released. */
        volatile boolean stallIgnoresClose;

        /** When set, the upload-pack answer is held back (uninterruptibly) until it is released, like late headers. */
        volatile CountDownLatch holdAnswer;

        /** Upload-pack answer bodies that were closed by the caller. */
        final AtomicInteger uploadPackBodiesClosed = new AtomicInteger();

        /** Releases every stalled answer. */
        final CountDownLatch unstall = new CountDownLatch(1);

        /** Called before an upload-pack request is served, so a test can hold it. */
        volatile Runnable beforeUploadPack = () -> { };

        Upstream(Path bare) throws IOException {
            this.repository = new FileRepositoryBuilder().setGitDir(bare.toFile()).setBare().build();
        }

        Map<String, String> branches() {
            Map<String, String> refs = new LinkedHashMap<>();
            try {
                for (Ref ref : repository.getRefDatabase().getRefsByPrefix(Constants.R_HEADS)) {
                    refs.put(ref.getName(), ref.getObjectId().name());
                }
            } catch (IOException unreadable) {
                throw new IllegalStateException(unreadable);
            }
            return refs;
        }

        @Override
        public TeacherGitUpstreamResponse exchange(TeacherGitUpstreamRequest request) {
            try {
                byte[] body = request.body() == null ? new byte[0] : request.body().readAllBytes();
                String url = request.url();
                if (url.endsWith("/git-upload-pack")) {
                    uploadPacks.incrementAndGet();
                    beforeUploadPack.run();
                    if (failUploadPackWith != 0) {
                        return new TeacherGitUpstreamResponse(failUploadPackWith, "text/plain",
                                new ByteArrayInputStream(new byte[0]));
                    }
                    byte[] answer = uploadPack(body);
                    holdUninterruptibly(holdAnswer);
                    InputStream stream = stallUploadPackAfter >= 0
                            ? new StalledStream(answer, stallUploadPackAfter, stallIgnoresClose, unstall)
                            : new ByteArrayInputStream(answer);
                    return new TeacherGitUpstreamResponse(200, "application/x-git-upload-pack-result",
                            new CountingStream(stream, uploadPackBodiesClosed));
                }
                if (url.endsWith("/git-receive-pack")) {
                    receivePacks.incrementAndGet();
                    return ok("application/x-git-receive-pack-result", receivePack(body));
                }
                return ok("application/x-git-" + (url.contains("receive") ? "receive" : "upload")
                        + "-pack-advertisement", advertisement(url.contains("receive")));
            } catch (IOException failure) {
                throw new IllegalStateException(failure);
            }
        }

        private static void holdUninterruptibly(CountDownLatch latch) {
            boolean interrupted = false;
            while (latch != null && latch.getCount() > 0) {
                try {
                    latch.await();
                } catch (InterruptedException interrupt) {
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        /** Counts the first close of its source and, like a real connection, refuses reads after it. */
        private static final class CountingStream extends java.io.FilterInputStream {

            private final AtomicInteger closes;

            private volatile boolean closed;

            CountingStream(InputStream source, AtomicInteger closeCounter) {
                super(source);
                this.closes = closeCounter;
            }

            @Override
            public int read() throws IOException {
                refuseWhenClosed();
                return super.read();
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                refuseWhenClosed();
                return super.read(buffer, offset, length);
            }

            private void refuseWhenClosed() throws IOException {
                if (closed) {
                    throw new IOException("the answer was closed");
                }
            }

            @Override
            public void close() throws IOException {
                if (!closed) {
                    closed = true;
                    closes.incrementAndGet();
                }
                super.close();
            }
        }

        /** Sends some bytes of an answer and then blocks, like a body whose sender went quiet. */
        private static final class StalledStream extends InputStream {

            private final byte[] data;

            private final int sendable;

            private final boolean ignoresClose;

            private final CountDownLatch release;

            private final CountDownLatch closed = new CountDownLatch(1);

            private int position;

            StalledStream(byte[] data, int sendable, boolean ignoresClose, CountDownLatch release) {
                this.data = data;
                this.sendable = Math.min(sendable, data.length);
                this.ignoresClose = ignoresClose;
                this.release = release;
            }

            @Override
            public int read() throws IOException {
                byte[] one = new byte[1];
                int read = read(one, 0, 1);
                return read < 0 ? -1 : one[0] & 0xff;
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                if (position < sendable) {
                    int count = Math.min(length, sendable - position);
                    System.arraycopy(data, position, buffer, offset, count);
                    position += count;
                    return count;
                }
                block();
                throw new IOException("the stalled answer was cut");
            }

            private void block() throws IOException {
                while (true) {
                    try {
                        if (ignoresClose) {
                            release.await();
                        } else {
                            closed.await();
                        }
                        return;
                    } catch (InterruptedException interrupted) {
                        if (!ignoresClose) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                }
            }

            @Override
            public void close() {
                closed.countDown();
            }
        }

        private static TeacherGitUpstreamResponse ok(String type, byte[] body) {
            return new TeacherGitUpstreamResponse(200, type, new ByteArrayInputStream(body));
        }

        private byte[] uploadPack(byte[] request) throws IOException {
            ByteArrayOutputStream response = new ByteArrayOutputStream();
            UploadPack server = new UploadPack(repository);
            server.setBiDirectionalPipe(false);
            server.upload(new ByteArrayInputStream(request), response, null);
            return response.toByteArray();
        }

        private byte[] receivePack(byte[] request) throws IOException {
            ByteArrayOutputStream response = new ByteArrayOutputStream();
            ReceivePack server = new ReceivePack(repository);
            server.setBiDirectionalPipe(false);
            server.receive(new ByteArrayInputStream(request), response, null);
            return response.toByteArray();
        }

        private byte[] advertisement(boolean receive) throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            PacketLineOut lines = new PacketLineOut(out);
            lines.writeString("# service=git-" + (receive ? "receive" : "upload") + "-pack\n");
            lines.end();
            if (receive) {
                ReceivePack server = new ReceivePack(repository);
                server.sendAdvertisedRefs(new PacketLineOutRefAdvertiser(lines));
            } else {
                UploadPack server = new UploadPack(repository);
                server.sendAdvertisedRefs(new PacketLineOutRefAdvertiser(lines));
            }
            return out.toByteArray();
        }

        @Override
        public void close() {
            repository.close();
        }
    }
}
