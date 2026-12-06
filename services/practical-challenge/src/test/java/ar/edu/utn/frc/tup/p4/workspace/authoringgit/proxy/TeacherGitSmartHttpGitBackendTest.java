package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitAccessMode;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitChallengeAccess;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitChallengeAccessPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitCredentialPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitPrincipal;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityReason;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityRecorder;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitProxyService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure.FileTeacherGitStagingStore;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure.TeacherGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure.TeacherGitUpstreamResolver;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web.TeacherGitAuthenticationFilter;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web.TeacherGitController;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web.TeacherGitRouteValidator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefChange;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefConflictException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersion;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersionSource;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersionState;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteBusyException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCompletion;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteIntent;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteLease;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWritePlan;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteRecoveryException;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Faithful Smart HTTP integration: a disposable local bare repository is served
 * by the real {@code git http-backend}, the proxy runs over HTTP, and the real
 * {@code git} client performs clone and push. No production credential or
 * network is used.
 */
class TeacherGitSmartHttpGitBackendTest {

    private static final String GIT_HTTP_BACKEND = "/usr/lib/git-core/git-http-backend";

    private static final String CHALLENGE = "challenge-1";

    private static final String BEARER = "test-bearer";

    @Test
    void cloneAndPushCreateUpdateDeleteForceAndMultiRef(@TempDir Path temp) throws Exception {
        assumeGitBackend();
        try (Scenario scenario = new Scenario(temp)) {
            Path clone = scenario.cloneRepository("clone");
            assertThat(Files.readString(clone.resolve("hello.txt"))).isEqualTo("hello\n");

            commit(clone, "hello.txt", "first\n", "first");
            git(clone, "push", "origin", "main");
            assertThat(scenario.refs()).containsKey("refs/heads/main");

            git(clone, "checkout", "-b", "feature/x");
            commit(clone, "feature.txt", "feature\n", "feature");
            git(clone, "push", "origin", "feature/x");
            assertThat(scenario.refs()).containsKey("refs/heads/feature/x");

            git(clone, "checkout", "main");
            commit(clone, "main.txt", "second\n", "second");
            git(clone, "push", "origin", "main");
            String second = scenario.refs().get("refs/heads/main");
            assertThat(second).isNotBlank();

            git(clone, "reset", "--hard", "HEAD~1");
            git(clone, "push", "--force", "origin", "main");
            assertThat(scenario.refs().get("refs/heads/main")).isNotEqualTo(second);

            git(clone, "checkout", "-b", "feature/delete-me");
            commit(clone, "delete.txt", "delete\n", "delete");
            git(clone, "push", "origin", "feature/delete-me");
            git(clone, "push", "origin", "--delete", "feature/delete-me");
            assertThat(scenario.refs()).doesNotContainKey("refs/heads/feature/delete-me");

            git(clone, "checkout", "-b", "feature/a");
            commit(clone, "a.txt", "a\n", "a");
            git(clone, "checkout", "-b", "feature/b");
            commit(clone, "b.txt", "b\n", "b");
            git(clone, "push", "origin", "feature/a", "feature/b");
            assertThat(scenario.refs()).containsKeys("refs/heads/feature/a", "refs/heads/feature/b");
            assertThat(scenario.coordinator.completedPushes()).isGreaterThanOrEqualTo(7);
            assertThat(scenario.spoolEntries()).isZero();
        }
    }

    @Test
    void readOnlyCredentialClonesAndFetchesButCannotPush(@TempDir Path temp) throws Exception {
        assumeGitBackend();
        try (Scenario scenario = new Scenario(temp, TeacherGitAccessMode.READ_ONLY)) {
            Path clone = scenario.cloneRepository("read-only");
            assertThat(Files.readString(clone.resolve("hello.txt"))).isEqualTo("hello\n");
            git(clone, "fetch", "origin");
            String before = scenario.refs().get("refs/heads/main");

            commit(clone, "read-only.txt", "denied\n", "read-only");
            Result push = gitResult(clone, "push", "origin", "main");

            assertThat(push.exit()).isNotZero();
            assertThat(push.output()).containsIgnoringCase("403");
            assertThat(scenario.upstream.receivePackRequests()).isZero();
            assertThat(scenario.refs().get("refs/heads/main")).isEqualTo(before);
            assertThat(scenario.recorder.events()).contains(
                    "GIT_DISCOVERY:SUCCEEDED:null", "GIT_READ:SUCCEEDED:null",
                    "GIT_DISCOVERY:REJECTED:READ_ONLY");
            assertThat(scenario.recorder.events()).doesNotContain("GIT_WRITE:SUCCEEDED:null");
        }
    }

    @Test
    void stalePushIsRejectedBeforeTheUpstreamWrite(@TempDir Path temp) throws Exception {
        assumeGitBackend();
        try (Scenario scenario = new Scenario(temp)) {
            Path first = scenario.cloneRepository("first");
            String staleSha = scenario.refs().get("refs/heads/main");
            commit(first, "first.txt", "first\n", "first");
            git(first, "push", "origin", "main");
            int upstreamWrites = scenario.upstream.receivePackRequests();

            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = HttpRequest.newBuilder(URI.create(scenario.cloneUrl() + "/git-receive-pack"))
                    .header("Authorization", scenario.basicAuthorization())
                    .header("Content-Type", "application/x-git-receive-pack-request")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(stalePush(staleSha)))
                    .build();
            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(new String(response.body(), StandardCharsets.UTF_8)).contains("ng refs/heads/main");
            assertThat(scenario.upstream.receivePackRequests()).isEqualTo(upstreamWrites);
            assertThat(scenario.coordinator.failedPushes()).isEqualTo(1);
            assertThat(scenario.recorder.events()).contains("GIT_WRITE:REJECTED:CAS_CONFLICT");
        }
    }

    @Test
    void partialUpstreamRejectionIsVersionedAsTheActualMap(@TempDir Path temp) throws Exception {
        assumeGitBackend();
        try (Scenario scenario = new Scenario(temp)) {
            scenario.bare.rejectBranch("refs/heads/rejected");
            Path clone = scenario.cloneRepository("partial");
            git(clone, "checkout", "-b", "accepted");
            commit(clone, "accepted.txt", "accepted\n", "accepted");
            git(clone, "checkout", "-b", "rejected");
            commit(clone, "rejected.txt", "rejected\n", "rejected");

            Result result = gitResult(clone, "push", "origin", "accepted", "rejected");

            assertThat(result.exit()).isNotZero();
            assertThat(result.output()).contains("rejected");
            assertThat(scenario.refs()).containsKey("refs/heads/accepted");
            assertThat(scenario.refs()).doesNotContainKey("refs/heads/rejected");
            assertThat(scenario.coordinator.lastActual().refs()).containsKey("refs/heads/accepted");
            assertThat(scenario.coordinator.lastActual().refs()).doesNotContainKey("refs/heads/rejected");
        }
    }

    @Test
    void aTimedOutPushIsFramedAsASidebandFatalNotAnUnwrappedErr(@TempDir Path temp) throws Exception {
        assumeGitBackend();
        try (Scenario scenario = new Scenario(temp, 10 * 1024 * 1024, 1000, 200)) {
            Path clone = scenario.cloneRepository("timeout");
            commit(clone, "timeout.txt", "timeout\n", "timeout");

            Result result = gitResult(clone, "push", "origin", "main");

            assertThat(result.exit()).isNotZero();
            assertThat(result.output()).doesNotContain("bad band");
            assertThat(result.output()).containsIgnoringCase("fatal");
        }
    }

    @Test
    void malformedReceivePackGetsAPlainGitRefusal(@TempDir Path temp) throws Exception {
        assumeGitBackend();
        try (Scenario scenario = new Scenario(temp)) {
            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = HttpRequest.newBuilder(URI.create(scenario.cloneUrl() + "/git-receive-pack"))
                    .header("Authorization", scenario.basicAuthorization())
                    .header("Content-Type", "application/x-git-receive-pack-request")
                    .POST(HttpRequest.BodyPublishers.ofString("zzzz"))
                    .build();

            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());

            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(new String(response.body(), StandardCharsets.UTF_8)).contains("malformed");
            assertThat(new String(response.body(), StandardCharsets.UTF_8)).doesNotContain("{");
        }
    }

    @Test
    void refusesAnOversizedChunkedBodyBeforeUpstream(@TempDir Path temp) throws Exception {
        assumeGitBackend();
        try (Scenario scenario = new Scenario(temp, 32)) {
            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = HttpRequest.newBuilder(URI.create(scenario.cloneUrl() + "/git-receive-pack"))
                    .header("Authorization", scenario.basicAuthorization())
                    .header("Content-Type", "application/x-git-receive-pack-request")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(new byte[4096]))
                    .build();

            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());

            assertThat(response.statusCode()).isEqualTo(413);
            assertThat(scenario.upstream.receivePackRequests()).isZero();
            assertThat(scenario.spoolEntries()).isZero();
        }
    }

    private static byte[] stalePush(String staleSha) {
        String newSha = "2222222222222222222222222222222222222222";
        byte[] payload = (staleSha + " " + newSha + " refs/heads/main\u0000 report-status side-band-64k\n")
                .getBytes(StandardCharsets.UTF_8);
        byte[] header = String.format("%04x", payload.length + 4).getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(header);
        body.writeBytes(payload);
        body.writeBytes("0000".getBytes(StandardCharsets.US_ASCII));
        return body.toByteArray();
    }

    private static void commit(Path repository, String file, String content, String message) throws Exception {
        Files.writeString(repository.resolve(file), content);
        git(repository, "add", file);
        git(repository, "commit", "-m", message);
    }

    private static void assumeGitBackend() {
        Assumptions.assumeTrue(Files.isExecutable(Path.of(GIT_HTTP_BACKEND)), "git-http-backend is not available");
        Assumptions.assumeTrue(commandAvailable("git"), "git is not available");
    }

    private static boolean commandAvailable(String command) {
        try {
            Process process = new ProcessBuilder(command, "--version").start();
            return process.waitFor(5, TimeUnit.SECONDS) && process.exitValue() == 0;
        } catch (IOException | InterruptedException unavailable) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static void git(Path directory, String... args) throws Exception {
        Result result = gitResult(directory, args);
        if (result.exit() != 0) {
            throw new IllegalStateException("git " + String.join(" ", args) + " failed: " + result.output());
        }
    }

    private static Result gitResult(Path directory, String... args) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.add("-c");
        command.add("http.extraHeader=Authorization: Basic " + basic());
        command.add("-c");
        command.add("credential.helper=");
        command.add("-c");
        command.add("http.version=HTTP/1.1");
        command.addAll(List.of(args));
        ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile())
                .redirectErrorStream(true);
        builder.environment().put("HOME", directory.resolve(".home").toString());
        builder.environment().put("GIT_CONFIG_NOSYSTEM", "1");
        builder.environment().put("GIT_TERMINAL_PROMPT", "0");
        Process process = builder.start();
        byte[] output = process.getInputStream().readAllBytes();
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("git command timed out");
        }
        return new Result(process.exitValue(), new String(output, StandardCharsets.UTF_8));
    }

    private static String basic() {
        return Base64.getEncoder().encodeToString(("teacher-git:" + BEARER).getBytes(StandardCharsets.UTF_8));
    }

    /** One isolated scenario: bare repository, CGI upstream, proxy and coordinator. */
    private static final class Scenario implements AutoCloseable {

        private final Path root;
        private final BareRepository bare;
        private final GitHttpBackend upstream;
        private final HttpServer proxy;
        private final TestCoordinator coordinator = new TestCoordinator();
        private final Path spool;
        private final RecordingRecorder recorder = new RecordingRecorder();
        private final TeacherGitAuthenticationFilter filter;
        private final TeacherGitController controller;

        private Scenario(Path temp) throws Exception {
            this(temp, 10 * 1024 * 1024, 0, 30_000, TeacherGitAccessMode.READ_WRITE);
        }

        private Scenario(Path temp, TeacherGitAccessMode accessMode) throws Exception {
            this(temp, 10 * 1024 * 1024, 0, 30_000, accessMode);
        }

        private Scenario(Path temp, int maxRequest) throws Exception {
            this(temp, maxRequest, 0, 30_000, TeacherGitAccessMode.READ_WRITE);
        }

        private Scenario(Path temp, int maxRequest, long reportDelayMs, long requestTimeoutMs) throws Exception {
            this(temp, maxRequest, reportDelayMs, requestTimeoutMs, TeacherGitAccessMode.READ_WRITE);
        }

        private Scenario(Path temp, int maxRequest, long reportDelayMs, long requestTimeoutMs,
                TeacherGitAccessMode accessMode) throws Exception {
            this.root = temp;
            this.spool = temp.resolve("spool");
            this.bare = BareRepository.create(temp.resolve("bare"));
            this.upstream = new GitHttpBackend(temp.resolve("repos"), bare.path(), reportDelayMs);
            Path repository = bare.path();
            TeacherGitUpstreamResolver resolver = org.mockito.Mockito.mock(TeacherGitUpstreamResolver.class);
            org.mockito.Mockito.when(resolver.resolve(CHALLENGE, "https://github.com/org/repository"))
                    .thenReturn(new TeacherGitUpstreamRepository(upstream.url() + "/repo.git", "Basic ignored"));
            TeacherGitProperties properties = new TeacherGitProperties("http://127.0.0.1", maxRequest, 1024, 64,
                    1024 * 1024, Duration.ofMillis(200), Duration.ofMillis(requestTimeoutMs), spool.toString());
            TestRefReader refReader = new TestRefReader(repository);
            TeacherGitProxyService service = new TeacherGitProxyService(properties, resolver,
                    new FileTeacherGitStagingStore(spool, maxRequest), new ar.edu.utn.frc.tup.p4.workspace
                    .authoringgit.proxy.infrastructure.HttpTeacherGitUpstreamAdapter(properties),
                    coordinator, refReader);
            TeacherGitPrincipal principal = new TeacherGitPrincipal(UUID.randomUUID(), "professor", CHALLENGE,
                    "laptop", "https://github.com/org/repository", java.time.Instant.now().plusSeconds(3600),
                    accessMode);
            TeacherGitChallengeAccess access = new TeacherGitChallengeAccess(CHALLENGE, "professor",
                    "https://github.com/org/repository", "repository");
            TeacherGitCredentialPort credentials = bearer -> BEARER.equals(bearer)
                    ? Optional.of(principal) : Optional.empty();
            TeacherGitChallengeAccessPort challenges = (challengeId, owner) -> CHALLENGE.equals(challengeId)
                    ? Optional.of(access) : Optional.empty();
            this.filter = new TeacherGitAuthenticationFilter(
                    new TeacherGitRouteValidator("/api/practical-challenge"), credentials, challenges, recorder);
            this.controller = new TeacherGitController(service, recorder);
            this.proxy = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            proxy.createContext("/", this::handle);
            proxy.start();
        }

        private void handle(HttpExchange exchange) throws IOException {
            try {
                MockHttpServletRequest request = servletRequest(exchange);
                MockHttpServletResponse response = new MockHttpServletResponse();
                filter.doFilter(request, response, (servletRequest, servletResponse) ->
                        controller.proxy((HttpServletRequest) servletRequest, (HttpServletResponse) servletResponse));
                response.getHeaderNames().forEach(name -> exchange.getResponseHeaders().add(name, response.getHeader(name)));
                send(exchange, response.getStatus(), response.getContentAsByteArray());
            } catch (RuntimeException | jakarta.servlet.ServletException refused) {
                send(exchange, 400, String.valueOf(refused.getMessage()).getBytes(StandardCharsets.UTF_8));
            }
        }

        private static MockHttpServletRequest servletRequest(HttpExchange exchange) {
            MockHttpServletRequest request = new MockHttpServletRequest(exchange.getRequestMethod(),
                    exchange.getRequestURI().getRawPath()) {
                @Override
                public ServletInputStream getInputStream() {
                    InputStream delegate = exchange.getRequestBody();
                    return new ServletInputStream() {
                        @Override
                        public int read() throws IOException {
                            return delegate.read();
                        }

                        @Override
                        public int read(byte[] buffer, int offset, int length) throws IOException {
                            return delegate.read(buffer, offset, length);
                        }

                        @Override
                        public boolean isFinished() {
                            return false;
                        }

                        @Override
                        public boolean isReady() {
                            return true;
                        }

                        @Override
                        public void setReadListener(ReadListener listener) {
                            throw new UnsupportedOperationException("Asynchronous reads are not used");
                        }
                    };
                }

                @Override
                public long getContentLengthLong() {
                    String header = exchange.getRequestHeaders().getFirst("Content-Length");
                    return header == null ? -1 : Long.parseLong(header);
                }
            };
            request.setQueryString(exchange.getRequestURI().getRawQuery());
            for (String header : new String[]{"Authorization", "Content-Type", "Accept", "Git-Protocol"}) {
                String value = exchange.getRequestHeaders().getFirst(header);
                if (value != null) {
                    request.addHeader(header, value);
                }
            }
            return request;
        }

        private Path cloneRepository(String name) throws Exception {
            Path destination = root.resolve(name);
            git(root, "clone", cloneUrl(), destination.toString());
            git(destination, "config", "user.name", "Teacher");
            git(destination, "config", "user.email", "teacher@example.test");
            return destination;
        }

        private String cloneUrl() {
            return "http://127.0.0.1:" + proxy.getAddress().getPort()
                    + "/api/practical-challenge/challenges/" + CHALLENGE
                    + "/git-local/repository.git";
        }

        private String basicAuthorization() {
            return "Basic " + basic();
        }

        private Map<String, String> refs() {
            return bare.refs();
        }

        private int spoolEntries() throws IOException {
            if (!Files.isDirectory(spool)) {
                return 0;
            }
            try (var entries = Files.list(spool)) {
                return (int) entries.count();
            }
        }

        @Override
        public void close() {
            proxy.stop(0);
            upstream.close();
        }
    }

    /** Records the semantic operation events emitted by the real filter and controller. */
    private static final class RecordingRecorder implements TeacherGitActivityRecorder {

        private final List<String> events = new ArrayList<>();

        @Override
        public void recordGitOperation(UUID authorizationId, TeacherGitActivityAction action,
                TeacherGitActivityOutcome outcome, TeacherGitActivityReason reason) {
            events.add(action + ":" + outcome + ":" + reason);
        }

        private List<String> events() {
            return events;
        }
    }

    /** Reads refs from the disposable bare repository, without a provider. */
    private static final class TestRefReader implements TemplateRefReader {

        private final Path repository;

        private TestRefReader(Path repository) {
            this.repository = repository;
        }

        @Override
        public TemplateRefMap readBranchRefs(String challengeId) {
            return new TemplateRefMap(refsOf(repository));
        }
    }

    /** Minimal in-memory coordinator: validates the base and records the actual map. */
    private static final class TestCoordinator implements TemplateWriteCoordinator {

        private final AtomicInteger completed = new AtomicInteger();
        private final AtomicInteger failed = new AtomicInteger();
        private TemplateRefMap lastActual = TemplateRefMap.empty();
        private boolean pending;

        @Override
        public TemplateWriteLease acquire(String challengeId, String operationId, TemplateVersionSource source) {
            if (pending) {
                throw new TemplateWriteBusyException("busy");
            }
            pending = true;
            return new TemplateWriteLease(UUID.randomUUID(), challengeId, operationId, UUID.randomUUID().toString(),
                    java.time.Instant.now().plusSeconds(60));
        }

        @Override
        public TemplateWritePlan plan(TemplateWriteLease lease, TemplateWriteIntent intent) {
            for (Map.Entry<String, String> required : intent.requiredObservedRefs().entrySet()) {
                if (!required.getValue().equals(intent.observedRefs().shaOrZero(required.getKey()))) {
                    pending = false;
                    throw new TemplateRefConflictException("stale");
                }
            }
            return new TemplateWritePlan(null, intent.observedRefs());
        }

        @Override
        public TemplateWriteLease renew(TemplateWriteLease lease) {
            return lease;
        }

        @Override
        public TemplateWriteLease recordCandidate(TemplateWriteLease lease, String refName, String candidateSha) {
            return lease;
        }

        @Override
        public TemplateVersion complete(TemplateWriteLease lease, TemplateWriteCompletion completion) {
            pending = false;
            lastActual = completion.actualRefs();
            completed.incrementAndGet();
            return new TemplateVersion(lease.versionId(), lease.challengeId(), completed.get(),
                    TemplateVersionSource.GIT, lease.operationId(), TemplateVersionState.ACCEPTED,
                    completion.actualRefs(), java.time.Instant.now(), java.time.Instant.now(), null);
        }

        @Override
        public TemplateVersion fail(TemplateWriteLease lease, String failureCode) {
            pending = false;
            failed.incrementAndGet();
            return new TemplateVersion(lease.versionId(), lease.challengeId(), 0,
                    TemplateVersionSource.GIT, lease.operationId(), TemplateVersionState.FAILED,
                    TemplateRefMap.empty(), java.time.Instant.now(), java.time.Instant.now(), failureCode);
        }

        @Override
        public TemplateVersion finalizeAfterQuiescence(TemplateWriteLease lease, TemplateWriteCompletion completion,
                String operatorId, String reason) {
            return complete(lease, completion);
        }

        @Override
        public Optional<TemplateVersion> find(String challengeId, String operationId) {
            return Optional.empty();
        }

        @Override
        public List<TemplateVersion> history(String challengeId, int limit) {
            return List.of();
        }

        @Override
        public Optional<TemplateVersion> latestAccepted(String challengeId) {
            return Optional.empty();
        }

        @Override
        public Optional<TemplateVersion> recordProvisionedBaseline(String challengeId, TemplateRefMap observed) {
            return Optional.empty();
        }

        private int completedPushes() {
            return completed.get();
        }

        private int failedPushes() {
            return failed.get();
        }

        private TemplateRefMap lastActual() {
            return lastActual;
        }
    }

    /** Disposable bare repository with an initial main branch. */
    private static final class BareRepository {

        private final Path path;

        private BareRepository(Path path) {
            this.path = path;
        }

        private static BareRepository create(Path path) throws Exception {
            Path seed = path.resolveSibling(path.getFileName() + "-seed");
            Files.createDirectories(seed);
            git(seed, "init", "-q", "-b", "main");
            git(seed, "config", "user.name", "Teacher");
            git(seed, "config", "user.email", "teacher@example.test");
            Files.writeString(seed.resolve("hello.txt"), "hello\n");
            git(seed, "add", "hello.txt");
            git(seed, "commit", "-m", "initial");
            git(seed, "init", "--bare", "-q", path.toString());
            git(seed, "remote", "add", "origin", path.toString());
            git(seed, "push", "-q", "origin", "main");
            git(path, "config", "http.receivepack", "true");
            git(path, "config", "receive.denyDeleteCurrent", "ignore");
            git(path, "symbolic-ref", "HEAD", "refs/heads/main");
            return new BareRepository(path);
        }

        private Path path() {
            return path;
        }

        private Map<String, String> refs() {
            return refsOf(path);
        }

        private void rejectBranch(String refName) throws IOException {
            Path hooks = path.resolve("hooks");
            Files.createDirectories(hooks);
            Path hook = hooks.resolve("update");
            Files.writeString(hook, "#!/bin/sh\n[ \"$1\" = \"" + refName + "\" ] && exit 1\nexit 0\n");
            hook.toFile().setExecutable(true);
        }
    }

    /** Real git-http-backend behind a tiny CGI bridge. */
    private static final class GitHttpBackend {

        private final HttpServer server;
        private final Path projectRoot;
        private final AtomicInteger receivePackRequests = new AtomicInteger();
        private final long reportDelayMs;

        private GitHttpBackend(Path projectRoot, Path bare, long reportDelay) throws IOException {
            this.projectRoot = projectRoot;
            this.reportDelayMs = reportDelay;
            Files.createDirectories(projectRoot);
            Files.createSymbolicLink(projectRoot.resolve("repo.git"), bare);
            this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", this::handle);
            server.start();
        }

        private void handle(HttpExchange exchange) throws IOException {
            try {
                if (exchange.getRequestURI().getPath().endsWith("/git-receive-pack")
                        && "POST".equals(exchange.getRequestMethod())) {
                    receivePackRequests.incrementAndGet();
                }
                ProcessBuilder builder = new ProcessBuilder(GIT_HTTP_BACKEND)
                        .redirectError(ProcessBuilder.Redirect.DISCARD);
                Map<String, String> environment = builder.environment();
                environment.put("GIT_PROJECT_ROOT", projectRoot.toString());
                environment.put("GIT_HTTP_EXPORT_ALL", "1");
                environment.put("REQUEST_METHOD", exchange.getRequestMethod());
                environment.put("PATH_INFO", exchange.getRequestURI().getPath());
                environment.put("QUERY_STRING", Optional.ofNullable(exchange.getRequestURI().getRawQuery()).orElse(""));
                environment.put("CONTENT_TYPE", Optional.ofNullable(
                        exchange.getRequestHeaders().getFirst("Content-Type")).orElse(""));
                String protocol = exchange.getRequestHeaders().getFirst("Git-Protocol");
                if (protocol != null) {
                    environment.put("GIT_PROTOCOL", protocol);
                }
                byte[] requestBody = exchange.getRequestBody().readAllBytes();
                environment.put("CONTENT_LENGTH", String.valueOf(requestBody.length));
                Process process = builder.start();
                try (var stdin = process.getOutputStream()) {
                    stdin.write(requestBody);
                }
                byte[] output = process.getInputStream().readAllBytes();
                process.waitFor(30, TimeUnit.SECONDS);
                if (reportDelayMs > 0 && exchange.getRequestURI().getPath().endsWith("/git-receive-pack")) {
                    try {
                        Thread.sleep(reportDelayMs);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
                CgiResponse response = CgiResponse.parse(output);
                response.headers().forEach((name, value) -> exchange.getResponseHeaders().add(name, value));
                send(exchange, response.status(), response.body());
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                send(exchange, 500, new byte[0]);
            }
        }

        private String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        private int receivePackRequests() {
            return receivePackRequests.get();
        }

        private void close() {
            server.stop(0);
        }
    }

    /** Parsed CGI response. */
    private record CgiResponse(int status, Map<String, String> headers, byte[] body) {

        private static CgiResponse parse(byte[] output) {
            int separator = indexOf(output, "\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            int separatorLength = 4;
            if (separator < 0) {
                separator = indexOf(output, "\n\n".getBytes(StandardCharsets.US_ASCII));
                separatorLength = 2;
            }
            if (separator < 0) {
                return new CgiResponse(500, Map.of(), output);
            }
            String headerText = new String(output, 0, separator, StandardCharsets.ISO_8859_1);
            Map<String, String> headers = new LinkedHashMap<>();
            int status = 200;
            for (String line : headerText.split("\\R")) {
                int colon = line.indexOf(':');
                if (colon <= 0) {
                    continue;
                }
                String name = line.substring(0, colon).trim();
                String value = line.substring(colon + 1).trim();
                if ("Status".equalsIgnoreCase(name)) {
                    status = Integer.parseInt(value.split(" ")[0]);
                } else {
                    headers.put(name, value);
                }
            }
            byte[] body = java.util.Arrays.copyOfRange(output, separator + separatorLength, output.length);
            return new CgiResponse(status, headers, body);
        }

        private static int indexOf(byte[] bytes, byte[] needle) {
            outer:
            for (int index = 0; index + needle.length <= bytes.length; index++) {
                for (int part = 0; part < needle.length; part++) {
                    if (bytes[index + part] != needle[part]) {
                        continue outer;
                    }
                }
                return index;
            }
            return -1;
        }
    }

    /** Git command result. */
    private record Result(int exit, String output) {
    }

    private static Map<String, String> refsOf(Path repository) {
        Path gitDir = Files.isDirectory(repository.resolve(".git")) ? repository.resolve(".git") : repository;
        try {
            Process process = new ProcessBuilder("git", "--git-dir", gitDir.toString(), "show-ref", "--heads")
                    .redirectErrorStream(true).start();
            byte[] output = process.getInputStream().readAllBytes();
            int exit = process.waitFor();
            Map<String, String> refs = new LinkedHashMap<>();
            if (exit == 1 && new String(output, StandardCharsets.UTF_8).isBlank()) {
                return refs;
            }
            for (String line : new String(output, StandardCharsets.UTF_8).split("\\R")) {
                if (line.isBlank()) {
                    continue;
                }
                int space = line.indexOf(' ');
                refs.put(line.substring(space + 1), line.substring(0, space));
            }
            return refs;
        } catch (IOException | InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(failure);
        }
    }

    private static void send(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body.length);
        try (var output = exchange.getResponseBody()) {
            output.write(body);
        }
    }
}
