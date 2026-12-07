package ar.edu.utn.frc.tup.p4.assessment.git.application;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.AssessmentRepositoryPort;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitEvidencePort;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitReceivePackStatusParser;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitService;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitUpstreamPort;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitUpstreamRepository;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitUpstreamRequest;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitUpstreamResponse;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.PktLineRefUpdateParser;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.RefUpdate;
import ar.edu.utn.frc.tup.p4.assessment.git.infrastructure.AssessmentGitProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService.DeadlineUploadClaim;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;

import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Set;

/**
 * Orchestrates a local Git Smart HTTP relay (GIT-001, GIT-002, GIT-022). The
 * repository comes from the session's attempt, the credential stays server-side,
 * and the request and response are streamed. Ordinarily ref updates are only
 * observed. A deadline upload is checked against its authorized ref and SHA
 * before the request is relayed.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class GitProxyService {

    /** Status from which an upstream answer is treated as a failure and discarded. */
    private static final int FIRST_ERROR_STATUS = 400;

    /** Size of the buffer used to relay a streaming body. */
    private static final int RELAY_BUFFER_BYTES = 8192;

    /** Resolves the upstream repository of the attempt. */
    private final AssessmentRepositoryPort repositories;

    /** Streams the conversation upstream. */
    private final GitUpstreamPort upstream;

    /** Records the Git activity as evidence. */
    private final GitEvidencePort evidence;

    /** Configured pack limit. */
    private final AssessmentGitProperties properties;

    /** Reads the ref commands of a push. */
    private final PktLineRefUpdateParser refParser;

    /** Reads the per-ref result returned inside a successful receive-pack response. */
    private final GitReceivePackStatusParser statusParser;

    /** The delivery branch also read by the deadline freeze. */
    private static final String DELIVERY_REF = "refs/heads/" + WorkspaceService.MAIN_BRANCH;

    /** Client trigger values defined by the module team */
    private static final Set<String> CLIENT_TRIGGERS = Set.of("STUDENT", "AUTO_PERIODIC", "SUBMIT");

    /** Validates the reserved ref before a deadline receive is relayed. */
    private final DeadlineGitReceiveGuard deadlineGuard;

    /** Authorizes the final relay and records its accepted commit. */
    private final DeadlineUploadClaimService uploads;

    /** Time source for checks after reading the bounded command prefix. */
    private final Clock clock;

    /**
     * Creates the service.
     * @param repositoryPort resolves the upstream repository
     * @param upstreamPort streams the conversation upstream
     * @param evidencePort records the Git activity
     * @param gitProperties the proxy configuration
     * @param deadlineUploads the upload reservations
     * @param timeSource the authoritative time
     */
    public GitProxyService(AssessmentRepositoryPort repositoryPort, GitUpstreamPort upstreamPort,
            GitEvidencePort evidencePort, AssessmentGitProperties gitProperties,
            DeadlineUploadClaimService deadlineUploads, Clock timeSource) {
        this.repositories = repositoryPort;
        this.upstream = upstreamPort;
        this.evidence = evidencePort;
        this.properties = gitProperties;
        this.refParser = new PktLineRefUpdateParser();
        this.statusParser = new GitReceivePackStatusParser();
        this.deadlineGuard = new DeadlineGitReceiveGuard(refParser);
        this.uploads = deadlineUploads;
        this.clock = timeSource;
    }

    /**
     * Relays one Git request and returns the streaming answer.
     * @param command the validated request
     * @return the streaming answer to relay to the client
     * @throws GitProxyException when the request must be refused or upstream fails
     */
    @SuppressWarnings("PMD.CloseResource")
    public GitForwardResult forward(GitForwardCommand command) {
        requireDurableEvidence(command.sessionId());
        rejectOversizedDeclaredBody(command.bodyLength());
        GitUpstreamRepository repository = repositories.resolve(command.attemptId())
                .orElseThrow(() -> new GitProxyException(GitProxyFailure.NOT_CONFIGURED,
                        "The attempt has no Git repository configured"));
        GitService service = command.request().service();
        // The upstream body publisher consumes and closes the borrowed servlet stream.
        InputStream body = checkedBody(command, service);
        GitUpstreamRequest upstreamRequest = new GitUpstreamRequest(service.httpMethod(),
                repository.gitUrl() + service.smartSuffix(), headersOf(command), body,
                command.bodyLength(), repository.authorization());
        GitUpstreamResponse response = upstream.exchange(upstreamRequest);
        if (response.status() >= FIRST_ERROR_STATUS) {
            discard(response);
            throw new GitProxyException(GitProxyFailure.UPSTREAM_ERROR,
                    "The upstream Git provider refused the request");
        }
        response = observe(command, response);
        return new GitForwardResult(response.status(), response.contentType(), response.body());
    }

    private InputStream checkedBody(GitForwardCommand command, GitService service) {
        DeadlineUploadClaim upload = command.deadlineUpload();
        if (upload == null) {
            return command.body();
        }
        if (!service.isReceive()) {
            throw new GitProxyException(GitProxyFailure.ACCESS_DENIED);
        }
        InputStream body = service == GitService.RECEIVE_PACK
                ? deadlineGuard.check(command.body(), properties.observationBytes(), DELIVERY_REF, upload.commitSha())
                : command.body();
        // Reading the commands may have taken time. Never start an upstream transfer with stale authority.
        if (uploads.findAuthorizedUpload(command.attemptId(), command.sessionId(), upload.uploadId(), clock.instant())
                .filter(upload::equals).isEmpty()) {
            throw new GitProxyException(GitProxyFailure.ACCESS_DENIED);
        }
        return body;
    }

    private void requireDurableEvidence(UUID sessionId) {
        if (!evidence.isDurable(sessionId)) {
            throw new GitProxyException(GitProxyFailure.EVIDENCE_BACKEND_UNAVAILABLE,
                    "Git is unavailable until a durable evidence backend is configured");
        }
    }

    private void rejectOversizedDeclaredBody(long declaredLength) {
        if (declaredLength > properties.maxPackBytes()) {
            throw new GitProxyException(GitProxyFailure.PACK_TOO_LARGE,
                    "The pack exceeds the configured maximum");
        }
    }

    private static Map<String, String> headersOf(GitForwardCommand command) {
        Map<String, String> headers = new LinkedHashMap<>();
        putIfPresent(headers, "Content-Type", command.contentType());
        putIfPresent(headers, "Accept", command.accept());
        putIfPresent(headers, "Git-Protocol", command.gitProtocol());
        return headers;
    }

    private static void putIfPresent(Map<String, String> headers, String name, String value) {
        if (value != null && !value.isBlank()) {
            headers.put(name, value);
        }
    }

    private GitUpstreamResponse observe(GitForwardCommand command, GitUpstreamResponse response) {
        if (command.request().service() == GitService.RECEIVE_PACK) {
            return recordPush(command, response);
        }
        if (!command.request().service().isReceive()) {
            recordFetch(command.sessionId());
        }
        return response;
    }

    private GitUpstreamResponse recordPush(GitForwardCommand command, GitUpstreamResponse response) {
        byte[] prefix = response.requestPrefix();
        PktLineRefUpdateParser.ParsedRequest parsed = refParser.parseRequest(prefix);
        List<RefUpdate> updates = parsed.updates();
        if (parsed.complete() && updates.isEmpty()) {
            // A command section that is only its flush updates no ref. Git sends exactly that as a probe before a
            // push larger than http.postBuffer (1 MiB), to check the credentials before it streams the pack, and the
            // upstream answers it without a report-status. There is no push to prove, so nothing is recorded and the
            // answer is relayed as it is; recording it as indeterminate would refuse the real push that follows and
            // every later Git request of the session.
            return response;
        }
        if (!parsed.complete()) {
            throw indeterminate(command.sessionId(), updates, "REF_UPDATES_INCOMPLETE",
                    "The push command section exceeded the observation limit or was malformed", null);
        }
        byte[] statusBody;
        try {
            statusBody = readReceiveStatus(response);
        } catch (GitProxyException unreadable) {
            throw indeterminate(command.sessionId(), updates, "REPORT_STATUS_UNREADABLE",
                    unreadable.getMessage(), unreadable);
        }
        GitReceivePackStatusParser.ReportStatus status = statusParser.parse(statusBody);
        if (!status.reported() || !status.complete()
                || status.unpackOk() && !status.reportedRefs().containsAll(
                        updates.stream().map(RefUpdate::refName).toList())) {
            throw indeterminate(command.sessionId(), updates, "REPORT_STATUS_INCOMPLETE",
                    "The upstream push result could not be proven from a complete report-status", null);
        }
        List<RefUpdate> accepted = status.unpackOk() ? updates.stream()
                .filter(update -> status.acceptedRefs().contains(update.refName())).toList() : List.of();
        long packBytes = packBytes(response, parsed.packOffset());
        try {
            if (!accepted.isEmpty()) {
                recordAccepted(command, accepted, packBytes);
            }
        } catch (RuntimeException failure) {
            throw new GitProxyException(GitProxyFailure.EVIDENCE_INDETERMINATE,
                    "The upstream may have accepted this push; its durable evidence receipt is indeterminate", failure);
        }
        return new GitUpstreamResponse(response.status(), response.contentType(),
                new ByteArrayInputStream(statusBody), prefix, response.requestBytes());
    }

    private void recordAccepted(GitForwardCommand command, List<RefUpdate> accepted, long packBytes) {
        DeadlineUploadClaim upload = command.deadlineUpload();
        String trigger = upload == null ? normalizedTrigger(command.clientTrigger()) : "SUBMIT";
        evidence.recordPushAccepted(command.sessionId(), accepted, trigger, packBytes);
        if (upload != null) {
            uploads.confirmAccepted(command.attemptId(), command.sessionId(), upload.uploadId());
        }
    }

    private GitProxyException indeterminate(UUID sessionId, List<RefUpdate> updates,
            String reasonCode, String message, RuntimeException cause) {
        try {
            evidence.recordPushIndeterminate(sessionId, updates, reasonCode);
        } catch (RuntimeException receiptFailure) {
            if (cause != null) {
                receiptFailure.addSuppressed(cause);
            }
            return new GitProxyException(GitProxyFailure.EVIDENCE_INDETERMINATE,
                    "The upstream may have accepted this push and its indeterminate receipt could not be stored",
                    receiptFailure);
        }
        return cause == null
                ? new GitProxyException(GitProxyFailure.EVIDENCE_INDETERMINATE, message)
                : new GitProxyException(GitProxyFailure.EVIDENCE_INDETERMINATE, message, cause);
    }

    private byte[] readReceiveStatus(GitUpstreamResponse response) {
        int limit = properties.observationBytes();
        try (InputStream body = response.body()) {
            byte[] buffered = body.readNBytes(limit + 1);
            if (buffered.length > limit) {
                throw new GitProxyException(GitProxyFailure.EVIDENCE_INDETERMINATE,
                        "The upstream push result exceeded the observation limit");
            }
            return buffered;
        } catch (IOException failure) {
            throw new GitProxyException(GitProxyFailure.EVIDENCE_INDETERMINATE,
                    "The upstream push result could not be read", failure);
        }
    }

    private long packBytes(GitUpstreamResponse response, int offset) {
        if (offset < 0) {
            return 0L;
        }
        return Math.max(0L, response.requestBytes() - offset);
    }

    private static String normalizedTrigger(String value) {
        return value != null && CLIENT_TRIGGERS.contains(value) ? value : null;
    }

    private void recordFetch(UUID sessionId) {
        try {
            evidence.recordFetch(sessionId);
        } catch (RuntimeException failure) {
            throw new GitProxyException(GitProxyFailure.EVIDENCE_INDETERMINATE,
                    "The fetch was served but its durable evidence receipt is indeterminate", failure);
        }
    }

    private static void discard(GitUpstreamResponse response) {
        try {
            response.body().close();
        } catch (IOException ignored) {
            // The body is being discarded; a close failure changes nothing.
        }
    }

    /**
     * Relays an upstream body to a client sink with a fixed buffer, so no pack is
     * ever held whole.
     * @param source the upstream body
     * @param sink the client output
     * @throws IOException when either side fails
     */
    public static void relay(InputStream source, OutputStream sink) throws IOException {
        byte[] buffer = new byte[RELAY_BUFFER_BYTES];
        int read = source.read(buffer);
        while (read >= 0) {
            sink.write(buffer, 0, read);
            read = source.read(buffer);
        }
        sink.flush();
    }
}
