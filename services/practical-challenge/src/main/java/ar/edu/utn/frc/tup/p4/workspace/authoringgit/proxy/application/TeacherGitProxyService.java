package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityReason;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol.TeacherGitProtocolException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol.TeacherGitRefPolicyException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol.TeacherGitRefCommand;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol.TeacherGitRefKind;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol.TeacherGitRefPolicy;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol.TeacherGitCommandParser;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol.TeacherGitCommandSection;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol.TeacherGitReportStatus;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol.TeacherGitReportStatusParser;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol.TeacherGitReportStatusWriter;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure.TeacherGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure.TeacherGitRequestTooLargeException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure.TeacherGitStagingStore;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure.TeacherGitUpstreamException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure.TeacherGitUpstreamResolver;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive.PreReceiveInput;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive.PreReceiveVerdict;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive.TeacherGitPreReceiveValidator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web.TeacherGitHttpStatus;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web.TeacherGitService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRef;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefChange;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefChangeKind;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefConflictException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersionSource;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteBusyException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCompletion;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteIntent;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteLease;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteRecoveryException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Orchestrates one teacher Git Smart HTTP request. A push is staged, parsed and
 * prevalidated in full, then journaled through the shared template write
 * coordinator before the single upstream replay. Success is returned only after
 * a complete report-status and a fresh full ref read prove the actual map.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.PreserveStackTrace", "PMD.CloseResource", "PMD.UseTryWithResources"})
public final class TeacherGitProxyService {

    /** Size of the buffer used to relay a fetch body. */
    private static final int RELAY_BUFFER_BYTES = 8192;

    /** Daemon executor used to bound a report-body read. */
    private static final java.util.concurrent.ExecutorService REPORT_READER =
            java.util.concurrent.Executors.newCachedThreadPool(task -> {
                Thread thread = new Thread(task, "teacher-git-report");
                thread.setDaemon(true);
                return thread;
            });

    /** Content type of a receive-pack request. */
    private static final String RECEIVE_REQUEST_TYPE = "application/x-git-receive-pack-request";

    /** Content type of a receive-pack answer. */
    private static final String RECEIVE_RESULT_TYPE = "application/x-git-receive-pack-result";

    /** Failure code of a stale observation. */
    private static final String STALE_CODE = "STALE_REF";

    /** Failure code of an unreadable observation. */
    private static final String REF_READ_CODE = "REF_READ_FAILED";

    /** Safe message of a recoverable stale push. */
    private static final String STALE_MESSAGE = "The remote branches changed; fetch and retry";

    /** Safe message of a refused deletion of the template or tests branch. */
    private static final String PROTECTED_BRANCH_MESSAGE = "Las ramas main y tests de un desafío no se pueden "
            + "borrar: contienen la plantilla y los tests privados.";

    /** Teacher Git configuration. */
    private final TeacherGitProperties properties;

    /** Canonical upstream resolver. */
    private final TeacherGitUpstreamResolver resolver;

    /** Bounded staging store. */
    private final TeacherGitStagingStore staging;

    /** Strict command parser. */
    private final TeacherGitCommandParser commandParser;

    /** Strict report parser. */
    private final TeacherGitReportStatusParser reportParser;

    /** Upstream transport. */
    private final TeacherGitUpstreamPort upstream;

    /** Shared template write coordinator. */
    private final TemplateWriteCoordinator coordinator;

    /** Authoritative full ref reader. */
    private final TemplateRefReader refReader;

    /** Validates the template a push would produce before anything is forwarded. */
    private final TeacherGitPreReceiveValidator preReceive;

    /**
     * Creates the service without a pre-receive validation.
     * @param gitProperties teacher Git configuration
     * @param upstreamResolver canonical upstream resolver
     * @param stagingStore bounded staging store
     * @param upstreamPort upstream transport
     * @param writeCoordinator shared version/CAS coordinator
     * @param templateRefReader authoritative full ref reader
     */
    public TeacherGitProxyService(TeacherGitProperties gitProperties, TeacherGitUpstreamResolver upstreamResolver,
            TeacherGitStagingStore stagingStore, TeacherGitUpstreamPort upstreamPort,
            TemplateWriteCoordinator writeCoordinator, TemplateRefReader templateRefReader) {
        this(gitProperties, upstreamResolver, stagingStore, upstreamPort, writeCoordinator, templateRefReader,
                TeacherGitPreReceiveValidator.none());
    }

    /**
     * Creates the service.
     * @param gitProperties teacher Git configuration
     * @param upstreamResolver canonical upstream resolver
     * @param stagingStore bounded staging store
     * @param upstreamPort upstream transport
     * @param writeCoordinator shared version/CAS coordinator
     * @param templateRefReader authoritative full ref reader
     * @param preReceiveValidator validates the template a push would produce before it is forwarded
     */
    public TeacherGitProxyService(TeacherGitProperties gitProperties, TeacherGitUpstreamResolver upstreamResolver,
            TeacherGitStagingStore stagingStore, TeacherGitUpstreamPort upstreamPort,
            TemplateWriteCoordinator writeCoordinator, TemplateRefReader templateRefReader,
            TeacherGitPreReceiveValidator preReceiveValidator) {
        this.preReceive = preReceiveValidator;
        this.properties = gitProperties;
        this.resolver = upstreamResolver;
        this.staging = stagingStore;
        this.upstream = upstreamPort;
        this.coordinator = writeCoordinator;
        this.refReader = templateRefReader;
        this.commandParser = new TeacherGitCommandParser();
        this.reportParser = new TeacherGitReportStatusParser();
    }

    /**
     * Serves one authenticated request.
     * @param command the request context and body
     * @return the client answer
     */
    public TeacherGitResult forward(TeacherGitCommand command) {
        try {
            return command.service() == TeacherGitService.RECEIVE_PACK ? receive(command) : relay(command);
        } catch (TeacherGitAccessException unavailable) {
            return text(TeacherGitHttpStatus.BAD_GATEWAY, unavailable.getMessage(),
                    TeacherGitActivityOutcome.FAILED, TeacherGitActivityReason.CHALLENGE_ACCESS_DENIED);
        } catch (TeacherGitRequestTooLargeException tooLarge) {
            return text(TeacherGitHttpStatus.PAYLOAD_TOO_LARGE, tooLarge.getMessage(),
                    TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.INVALID_PROTOCOL);
        }
    }

    private TeacherGitResult relay(TeacherGitCommand command) {
        rejectOversizedDeclaredBody(command.bodyLength());
        TeacherGitUpstreamRepository repository = resolver.resolve(command.challengeId(),
                command.canonicalRepositoryUrl());
        TeacherGitUpstreamResponse response = upstream.exchange(new TeacherGitUpstreamRequest(
                command.service().httpMethod(), repository.gitUrl() + command.service().smartSuffix(),
                headersOf(command), command.body(), command.bodyLength(), repository.authorization()));
        if (response.status() >= TeacherGitHttpStatus.FIRST_NON_SUCCESS) {
            discard(response);
            return text(TeacherGitHttpStatus.BAD_GATEWAY, "The upstream Git provider refused the request",
                    TeacherGitActivityOutcome.FAILED, TeacherGitActivityReason.UPSTREAM);
        }
        return new TeacherGitResult(response.status(), response.contentType(), response.body(),
                TeacherGitActivityOutcome.SUCCEEDED, null);
    }

    private TeacherGitResult receive(TeacherGitCommand command) {
        if (command.contentType() == null || !command.contentType().toLowerCase(java.util.Locale.ROOT)
                .startsWith(RECEIVE_REQUEST_TYPE)) {
            return text(TeacherGitHttpStatus.UNSUPPORTED_MEDIA_TYPE, "The receive-pack content type is required",
                    TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.INVALID_PROTOCOL);
        }
        TeacherGitUpstreamRepository repository;
        try {
            repository = resolver.resolve(command.challengeId(), command.canonicalRepositoryUrl());
        } catch (TeacherGitAccessException unavailable) {
            return text(TeacherGitHttpStatus.UNAVAILABLE, unavailable.getMessage(),
                    TeacherGitActivityOutcome.FAILED, TeacherGitActivityReason.CHALLENGE_ACCESS_DENIED);
        }
        try (TeacherGitStagingStore.StagedRequest staged = staging.stage(command.body(), command.bodyLength())) {
            TeacherGitCommandSection section = parse(staged);
            return receiveStaged(command, repository, staged, section);
        } catch (TeacherGitRequestTooLargeException tooLarge) {
            return text(TeacherGitHttpStatus.PAYLOAD_TOO_LARGE, tooLarge.getMessage(),
                    TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.INVALID_PROTOCOL);
        } catch (IOException stagingFailure) {
            return text(TeacherGitHttpStatus.UNAVAILABLE, "The push could not be staged",
                    TeacherGitActivityOutcome.FAILED, TeacherGitActivityReason.INTERRUPTED);
        } catch (TeacherGitRefPolicyException policy) {
            return text(TeacherGitHttpStatus.BAD_REQUEST, policy.getMessage(),
                    TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.REF_POLICY);
        } catch (TeacherGitProtocolException malformed) {
            return text(TeacherGitHttpStatus.BAD_REQUEST, malformed.getMessage(),
                    TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.INVALID_PROTOCOL);
        }
    }

    private TeacherGitCommandSection parse(TeacherGitStagingStore.StagedRequest staged) {
        int prefixLimit = properties.maxCommandBytes() + 1;
        byte[] prefix;
        try {
            prefix = staged.readPrefix(prefixLimit);
        } catch (IOException unreadable) {
            throw new TeacherGitProtocolException("The push command section could not be read");
        }
        try {
            return commandParser.parse(prefix, properties.maxRefs());
        } catch (TeacherGitProtocolException malformed) {
            if (prefix.length > properties.maxCommandBytes()) {
                throw new TeacherGitRequestTooLargeException("The push command section exceeds the configured maximum");
            }
            throw malformed;
        }
    }

    private TeacherGitResult receiveStaged(TeacherGitCommand command, TeacherGitUpstreamRepository repository,
            TeacherGitStagingStore.StagedRequest staged, TeacherGitCommandSection section) {
        List<TeacherGitRefCommand> commands = section.commands();
        if (commands.stream().anyMatch(TeacherGitRefPolicy::deletesProtectedBranch)) {
            return refusal(commands, section, PROTECTED_BRANCH_MESSAGE,
                    TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.REF_POLICY);
        }
        String operationId = UUID.randomUUID().toString();
        TemplateWriteLease lease;
        try {
            lease = coordinator.acquire(command.challengeId(), operationId, TemplateVersionSource.GIT);
        } catch (TemplateWriteBusyException busy) {
            return refusal(commands, section, STALE_MESSAGE,
                    TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.CAS_CONFLICT);
        } catch (TemplateWriteRecoveryException recovery) {
            return gitError(section, "The previous template write is still being reconciled",
                    TeacherGitActivityOutcome.FAILED, TeacherGitActivityReason.UNVERIFIED_RESULT);
        }
        TemplateRefMap observed;
        try {
            observed = refReader.readBranchRefs(command.challengeId());
        } catch (RuntimeException readFailure) {
            safeFail(lease, REF_READ_CODE);
            return refusal(commands, section, "The remote branches could not be read",
                    TeacherGitActivityOutcome.FAILED, TeacherGitActivityReason.UNVERIFIED_RESULT);
        }
        if (observed == null) {
            safeFail(lease, REF_READ_CODE);
            return refusal(commands, section, "The remote branches could not be read",
                    TeacherGitActivityOutcome.FAILED, TeacherGitActivityReason.UNVERIFIED_RESULT);
        }
        if (!oldShasMatch(commands, observed)) {
            safeFail(lease, STALE_CODE);
            return refusal(commands, section, STALE_MESSAGE,
                    TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.CAS_CONFLICT);
        }
        try {
            coordinator.plan(lease, intent(commands, observed));
        } catch (TemplateRefConflictException conflict) {
            safeFail(lease, STALE_CODE);
            return refusal(commands, section, STALE_MESSAGE,
                    TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.CAS_CONFLICT);
        } catch (TemplateWriteBusyException busy) {
            safeFail(lease, "LEASE_LOST");
            return refusal(commands, section, "The challenge is being written by another operation",
                    TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.CAS_CONFLICT);
        }
        PreReceiveVerdict verdict = preReceive.check(new PreReceiveInput(command.challengeId(), repository, staged,
                section.consumedBytes(), section.packPresent(), commands, observed));
        boolean sideband = TeacherGitRefPolicy.wantsSideband(section.capabilities());
        if (verdict.reject()) {
            // Nada se reenvía: el lease se libera y el profesor ve el motivo en su terminal.
            safeFail(lease, verdict.code());
            return new TeacherGitResult(TeacherGitHttpStatus.OK, RECEIVE_RESULT_TYPE,
                    new ByteArrayInputStream(TeacherGitReportStatusWriter.rejection(
                            commands.stream().map(TeacherGitRefCommand::refName).toList(), verdict.summary(),
                            verdict.lines(), sideband)),
                    TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.PRE_RECEIVE);
        }
        TemplateWriteLease renewed;
        try {
            renewed = coordinator.renew(lease);
        } catch (RuntimeException renewalFailure) {
            return gitError(section, "The challenge write guard could not be renewed",
                    TeacherGitActivityOutcome.FAILED, TeacherGitActivityReason.UNVERIFIED_RESULT);
        }
        return replay(command, repository, staged, section, renewed, observed,
                TeacherGitReportStatusWriter.notice(verdict.lines(), sideband));
    }

    private TeacherGitResult replay(TeacherGitCommand command, TeacherGitUpstreamRepository repository,
            TeacherGitStagingStore.StagedRequest staged, TeacherGitCommandSection section,
            TemplateWriteLease lease, TemplateRefMap observed, byte[] notice) {
        List<TeacherGitRefCommand> commands = section.commands();
        TeacherGitUpstreamResponse upstreamResponse;
        try (InputStream body = staged.open()) {
            upstreamResponse = upstream.exchange(new TeacherGitUpstreamRequest(
                    TeacherGitService.RECEIVE_PACK.httpMethod(),
                    repository.gitUrl() + TeacherGitService.RECEIVE_PACK.smartSuffix(),
                    headersOf(command), body, staged.length(), repository.authorization()));
        } catch (IOException | TeacherGitUpstreamException transport) {
            return unknownOutcome(section, TeacherGitActivityReason.UNVERIFIED_RESULT);
        }
        if (upstreamResponse.status() >= TeacherGitHttpStatus.FIRST_NON_SUCCESS) {
            discard(upstreamResponse);
            return unknownOutcome(section, TeacherGitActivityReason.UPSTREAM);
        }
        byte[] reportBody;
        InputStream responseBody = upstreamResponse.body();
        try {
            reportBody = readBounded(responseBody);
            if (reportBody.length > properties.maxReportBytes()) {
                return unknownOutcome(section, TeacherGitActivityReason.UNVERIFIED_RESULT);
            }
        } catch (IOException unreadable) {
            return unknownOutcome(section, TeacherGitActivityReason.UNVERIFIED_RESULT);
        } finally {
            closeQuietly(responseBody);
        }
        TeacherGitReportStatus report = reportParser.parse(reportBody);
        if (report.errorPacket()) {
            return gitError(section, "The upstream Git provider refused the push",
                    TeacherGitActivityOutcome.FAILED, TeacherGitActivityReason.UPSTREAM);
        }
        if (report.definitivelyRejected()) {
            safeFail(lease, "UPSTREAM_UNPACK_FAILED");
            return gitError(section, "The upstream Git provider refused the push",
                    TeacherGitActivityOutcome.FAILED, TeacherGitActivityReason.UPSTREAM);
        }
        List<String> requested = commands.stream().map(TeacherGitRefCommand::refName).toList();
        if (!report.provesReported(requested)) {
            return unknownOutcome(section, TeacherGitActivityReason.UNVERIFIED_RESULT);
        }
        if (report.provesAllRejected(requested)) {
            safeFail(lease, "UPSTREAM_REJECTED");
            return new TeacherGitResult(TeacherGitHttpStatus.OK, RECEIVE_RESULT_TYPE,
                    new ByteArrayInputStream(TeacherGitReportStatusWriter.concat(notice, reportBody)),
                    TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.UPSTREAM);
        }
        TemplateWriteLease completionLease;
        try {
            completionLease = coordinator.renew(lease);
        } catch (RuntimeException renewalFailure) {
            return unknownOutcome(section, TeacherGitActivityReason.UNVERIFIED_RESULT);
        }
        TemplateRefMap actual;
        try {
            actual = refReader.readBranchRefs(command.challengeId());
        } catch (RuntimeException readFailure) {
            return unknownOutcome(section, TeacherGitActivityReason.UNVERIFIED_RESULT);
        }
        if (actual == null) {
            return unknownOutcome(section, TeacherGitActivityReason.UNVERIFIED_RESULT);
        }
        if (!actualMatchesReport(observed, commands, report, actual)) {
            return unknownOutcome(section, TeacherGitActivityReason.UNVERIFIED_RESULT);
        }
        try {
            coordinator.complete(completionLease, new TemplateWriteCompletion(actual, false));
        } catch (RuntimeException completionFailure) {
            return unknownOutcome(section, TeacherGitActivityReason.UNVERIFIED_RESULT);
        }
        return new TeacherGitResult(TeacherGitHttpStatus.OK, RECEIVE_RESULT_TYPE,
                new ByteArrayInputStream(TeacherGitReportStatusWriter.concat(notice, reportBody)),
                TeacherGitActivityOutcome.SUCCEEDED, null);
    }

    private static TemplateWriteIntent intent(List<TeacherGitRefCommand> commands, TemplateRefMap observed) {
        Map<String, String> required = new LinkedHashMap<>();
        List<TemplateRefChange> changes = new ArrayList<>();
        for (TeacherGitRefCommand command : commands) {
            required.put(command.refName(), observed.shaOrZero(command.refName()));
            String oldSha = command.kind() == TeacherGitRefKind.CREATE ? TemplateRef.ZERO_SHA : command.oldSha();
            changes.add(new TemplateRefChange(command.refName(), oldSha,
                    command.isDelete() ? null : command.newSha(), kindOf(command)));
        }
        return new TemplateWriteIntent(observed, required, changes);
    }

    private static TemplateRefChangeKind kindOf(TeacherGitRefCommand command) {
        return switch (command.kind()) {
            case CREATE -> TemplateRefChangeKind.CREATE;
            case UPDATE -> TemplateRefChangeKind.UPDATE;
            case DELETE -> TemplateRefChangeKind.DELETE;
        };
    }

    private static boolean oldShasMatch(List<TeacherGitRefCommand> commands, TemplateRefMap observed) {
        for (TeacherGitRefCommand command : commands) {
            String current = observed.shaOrZero(command.refName());
            if (command.kind() == TeacherGitRefKind.CREATE) {
                if (!TemplateRef.ZERO_SHA.equals(current)) {
                    return false;
                }
            } else if (!command.oldSha().equals(current)) {
                return false;
            }
        }
        return true;
    }

    private static boolean actualMatchesReport(TemplateRefMap observed, List<TeacherGitRefCommand> commands,
            TeacherGitReportStatus report, TemplateRefMap actual) {
        Map<String, String> expected = new LinkedHashMap<>(observed.refs());
        Set<String> requested = commands.stream().map(TeacherGitRefCommand::refName)
                .collect(java.util.stream.Collectors.toSet());
        for (TeacherGitRefCommand command : commands) {
            if (report.acceptedRefs().contains(command.refName())) {
                if (command.isDelete()) {
                    expected.remove(command.refName());
                } else {
                    expected.put(command.refName(), command.newSha());
                }
            } else if (command.kind() == TeacherGitRefKind.CREATE) {
                expected.remove(command.refName());
            } else {
                expected.put(command.refName(), command.oldSha());
            }
        }
        for (String ref : actual.refs().keySet()) {
            if (!requested.contains(ref) && !expected.containsKey(ref)) {
                return false;
            }
        }
        return new TemplateRefMap(expected).sameAs(actual);
    }

    private static Map<String, String> headersOf(TeacherGitCommand command) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", command.contentType());
        headers.put("Accept", command.accept());
        headers.put("Git-Protocol", command.gitProtocol());
        headers.values().removeIf(value -> value == null || value.isBlank());
        return headers;
    }

    private TeacherGitResult refusal(List<TeacherGitRefCommand> commands, TeacherGitCommandSection section,
            String reason, TeacherGitActivityOutcome outcome, TeacherGitActivityReason auditReason) {
        byte[] body = TeacherGitReportStatusWriter.rejection(
                commands.stream().map(TeacherGitRefCommand::refName).toList(),
                reason, TeacherGitRefPolicy.wantsSideband(section.capabilities()));
        return new TeacherGitResult(TeacherGitHttpStatus.OK, RECEIVE_RESULT_TYPE, new ByteArrayInputStream(body),
                outcome, auditReason);
    }

    private static TeacherGitResult unknownOutcome(TeacherGitCommandSection section,
            TeacherGitActivityReason reason) {
        return gitError(section, "The push outcome could not be proven; fetch and retry",
                TeacherGitActivityOutcome.FAILED, reason);
    }

    private static TeacherGitResult gitError(TeacherGitCommandSection section, String message,
            TeacherGitActivityOutcome outcome, TeacherGitActivityReason reason) {
        boolean sideband = TeacherGitRefPolicy.wantsSideband(section.capabilities());
        return new TeacherGitResult(TeacherGitHttpStatus.OK, RECEIVE_RESULT_TYPE,
                new ByteArrayInputStream(TeacherGitReportStatusWriter.fatal(message, sideband)), outcome, reason);
    }

    private static TeacherGitResult text(int status, String message, TeacherGitActivityOutcome outcome,
            TeacherGitActivityReason reason) {
        String safe = message == null ? "Teacher Git request refused" : message;
        return new TeacherGitResult(status, "text/plain; charset=UTF-8",
                new ByteArrayInputStream(safe.getBytes(StandardCharsets.UTF_8)), outcome, reason);
    }

    private void rejectOversizedDeclaredBody(long declaredLength) {
        if (declaredLength > properties.maxRequestBytes()) {
            throw new TeacherGitRequestTooLargeException("The push request exceeds the configured maximum");
        }
    }

    private byte[] readBounded(InputStream responseBody) throws IOException {
        java.util.concurrent.Future<byte[]> future = REPORT_READER.submit(
                () -> responseBody.readNBytes(properties.maxReportBytes() + 1));
        try {
            return future.get(properties.requestTimeout().toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException timeout) {
            future.cancel(true);
            closeQuietly(responseBody);
            throw new IOException("The upstream push result was not received in time");
        } catch (java.util.concurrent.ExecutionException failed) {
            throw new IOException("The upstream push result could not be read", failed.getCause());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            closeQuietly(responseBody);
            throw new IOException("The upstream push result read was interrupted");
        }
    }

    private static void closeQuietly(InputStream body) {
        try {
            body.close();
        } catch (IOException ignored) {
            // The body is being discarded; a close failure changes nothing.
        }
    }

    private void safeFail(TemplateWriteLease lease, String code) {
        try {
            coordinator.fail(lease, code);
        } catch (RuntimeException ignored) {
            // The pending row stays for reconciliation; the client still gets a recoverable refusal.
        }
    }

    private static void discard(TeacherGitUpstreamResponse response) {
        try {
            response.body().close();
        } catch (IOException ignored) {
            // The body is being discarded; a close failure changes nothing.
        }
    }

    /**
     * Relays a streaming fetch answer.
     * @param source upstream body
     * @param sink client output
     * @throws IOException when either side fails
     */
    public static void relay(InputStream source, java.io.OutputStream sink) throws IOException {
        byte[] buffer = new byte[RELAY_BUFFER_BYTES];
        int read = source.read(buffer);
        while (read >= 0) {
            sink.write(buffer, 0, read);
            read = source.read(buffer);
        }
        sink.flush();
    }
}
