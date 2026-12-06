package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure.TeacherGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol.TeacherGitRefCommand;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRef;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.PreReceiveSettings;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.PreReceiveSettings.InfrastructureErrorPolicy;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationProperties;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationService;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.ValidationMode;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationReport;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationLimits;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationStatus;

import lombok.extern.slf4j.Slf4j;

import org.eclipse.jgit.errors.MissingObjectException;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Rebuilds, in a temporary bare repository, the tree that a teacher push would leave in {@code main} and
 * {@code tests}, and runs the same static validation the post-commit one runs over it, before anything is forwarded to
 * the Git provider. The tips the provider has now are fetched through the proxy's own upstream port so a thin pack can
 * be completed; the pack is parsed with JGit under hard bounds; nothing is checked out and nothing of the repository is
 * executed. Whatever happens, the temporary files are deleted.
 *
 * <p>A problem of the content is a refusal that names the findings. A problem of the machinery (the upstream does not
 * answer, a base object is missing, time ran out) is never presented as invalid content: it is "validator
 * unavailable", and what it does to the push is decided by {@code on-infrastructure-error}.
 */
@Slf4j
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.CloseResource", "PMD.AvoidCatchingGenericException"})
public final class JGitTeacherGitPreReceiveValidator implements TeacherGitPreReceiveValidator {

    /** Code of a refusal because of the content. */
    private static final String REJECTED_CODE = "PRE_RECEIVE_REJECTED";

    /** Code of a refusal because the validator could not run. */
    private static final String UNAVAILABLE_CODE = "PRE_RECEIVE_UNAVAILABLE";

    /** Code of a refusal because the validator is at capacity. */
    private static final String BUSY_CODE = "PRE_RECEIVE_BUSY";

    /** Largest object accepted in a pack, as a multiple of the largest file of a template. */
    private static final int OBJECT_HEADROOM = 4;

    /** Reason when the time ran out. */
    private static final String TOO_LONG = "the validation took too long";

    /** Full name of the public branch. */
    private static final String MAIN_REF = "refs/heads/main";

    /** Full name of the private branch. */
    private static final String TESTS_REF = "refs/heads/tests";

    /** Threads that read the upstream, so a stalled read cannot hold the thread of the push past its deadline. */
    private static final ExecutorService SHARED_READERS = new ThreadPoolExecutor(0, Integer.MAX_VALUE, 1, TimeUnit.SECONDS,
            new SynchronousQueue<>(), task -> {
        Thread reader = new Thread(task, "pre-receive-upstream-reader");
        reader.setDaemon(true);
        return reader;
    });

    /** Runs the rules over trees in hand. */
    private final TemplateValidationService validation;

    /** Applies the completeness rule to files in hand. */
    private final WorkspaceService workspace;

    /** Validation settings. */
    private final TemplateValidationProperties settings;

    /** Pre-receive settings. */
    private final PreReceiveSettings preReceive;

    /** Teacher Git settings. */
    private final TeacherGitProperties git;

    /** Fetches the tips the provider has now. */
    private final UpstreamBaseFetcher fetcher;

    /** Bounds the pushes validated at the same time. */
    private final Semaphore permits;

    /** Test hook, run by the reading thread right after it marks itself as started. */
    private volatile Runnable afterReadStarted = () -> { };

    /** Runs the reads of the upstream. */
    private final ExecutorService readerPool;

    /** Bounds the threads that read the upstream, abandoned ones included, until they really end. */
    private final Semaphore readers;

    /**
     * Creates the validator.
     * @param templateValidation runs the rules over trees in hand
     * @param workspaceService applies the completeness rule to files in hand
     * @param validationSettings validation settings
     * @param preReceiveSettings pre-receive settings
     * @param gitSettings teacher Git settings
     * @param upstream the upstream transport
     */
    public JGitTeacherGitPreReceiveValidator(TemplateValidationService templateValidation,
            WorkspaceService workspaceService, TemplateValidationProperties validationSettings,
            PreReceiveSettings preReceiveSettings, TeacherGitProperties gitSettings, TeacherGitUpstreamPort upstream) {
        this(templateValidation, workspaceService, validationSettings, preReceiveSettings, gitSettings, upstream,
                SHARED_READERS);
    }

    JGitTeacherGitPreReceiveValidator(TemplateValidationService templateValidation,
            WorkspaceService workspaceService, TemplateValidationProperties validationSettings,
            PreReceiveSettings preReceiveSettings, TeacherGitProperties gitSettings, TeacherGitUpstreamPort upstream,
            ExecutorService readerThreads) {
        this.readerPool = readerThreads;
        this.validation = templateValidation;
        this.workspace = workspaceService;
        this.settings = validationSettings;
        this.preReceive = preReceiveSettings;
        this.git = gitSettings;
        this.fetcher = new UpstreamBaseFetcher(upstream);
        this.permits = new Semaphore(Math.max(1, preReceiveSettings.getMaxConcurrent()));
        this.readers = new Semaphore(Math.max(1, preReceiveSettings.getMaxConcurrent()));
    }

    /**
     * Replaces the hook that the reading thread runs right after it marks itself as started; visible for tests, which
     * use it to pause the reader at a precise point.
     * @param hook what to run
     */
    void setAfterReadStarted(Runnable hook) {
        this.afterReadStarted = hook;
    }

    /**
     * Pushes being validated right now.
     * @return the number of permits in use
     */
    int activePushes() {
        return Math.max(1, preReceive.getMaxConcurrent()) - permits.availablePermits();
    }

    /**
     * Upstream reading threads that are alive, abandoned ones included.
     * @return the number of reader slots in use
     */
    int liveReaders() {
        return Math.max(1, preReceive.getMaxConcurrent()) - readers.availablePermits();
    }

    @Override
    public PreReceiveVerdict check(PreReceiveInput input) {
        ValidationMode mode = validation.mode();
        if (mode == ValidationMode.OFF || !input.packPresent() || !touchesTheTemplate(input.commands())) {
            return PreReceiveVerdict.proceed();
        }
        if (!permits.tryAcquire()) {
            return busy(mode);
        }
        try {
            return validate(input, mode);
        } catch (RuntimeException unexpected) {
            log.warn("The pre-receive validation of challenge {} failed unexpectedly: {}", input.challengeId(),
                    unexpected.getClass().getSimpleName());
            return unavailable(mode, "unexpected error");
        } finally {
            permits.release();
        }
    }

    private static PreReceiveVerdict busy(ValidationMode mode) {
        return mode == ValidationMode.ON ? PreReceiveVerdict.refuse(BUSY_CODE, "validator busy, retry in a few seconds",
                List.of("Template validation is busy: retry in a few seconds.",
                        "Nothing was uploaded to the repository.")) : PreReceiveVerdict.proceed();
    }

    private PreReceiveVerdict validate(PreReceiveInput input, ValidationMode mode) {
        long deadline = System.nanoTime() + preReceive.getTimeout().toNanos();
        ValidationLimits limits = settings.limits();
        Optional<PracticalChallengeEntity> challenge = validation.challengeWithCatalog(input.challengeId());
        if (challenge.isEmpty()) {
            return unavailable(mode, "the challenge could not be read");
        }
        try (PushWorkspace pushed = PushWorkspace.open(git.spoolPath())) {
            PushWorkspace.Budget budget = new PushWorkspace.Budget(preReceive.getMaxObjects(),
                    preReceive.getMaxMetadataBytes(), limits.maxFileBytes() * OBJECT_HEADROOM, deadline);
            Optional<PreReceiveVerdict> failed = ingest(pushed, input, budget, mode);
            if (failed.isPresent()) {
                return failed.get();
            }
            if (System.nanoTime() > deadline) {
                return unavailable(mode, TOO_LONG);
            }
            TemplateValidationReport report = report(pushed, input, challenge.get(), limits);
            return verdictOf(report, mode);
        } catch (IOException | UncheckedIOException unreadable) {
            return unavailable(mode, "the pushed objects could not be read");
        }
    }

    // Primero los tips actuales (para completar un pack thin) y después el pack del cliente.
    private Optional<PreReceiveVerdict> ingest(PushWorkspace pushed, PreReceiveInput input, PushWorkspace.Budget budget,
            ValidationMode mode) {
        Optional<PreReceiveVerdict> baseFailure = ingestBase(pushed, input, budget, mode);
        if (baseFailure.isPresent()) {
            return baseFailure;
        }
        try (InputStream body = input.staged().open()) {
            body.skipNBytes(input.packOffset());
            pushed.ingest(body, true, budget);
            return Optional.empty();
        } catch (PushWorkspace.PackOverBudgetException tooBig) {
            return Optional.of(contentRefusal(mode, "INV-004 the push is larger than the limits of a template: "
                    + tooBig.getMessage()));
        } catch (MissingObjectException missingBase) {
            return Optional.of(unavailable(mode, "an object the push builds on could not be found"));
        } catch (IOException corrupt) {
            boolean late = System.nanoTime() > budget.deadlineNanos();
            return Optional.of(late ? unavailable(mode, TOO_LONG)
                    : contentRefusal(mode, "the pushed pack could not be read: it is not a valid Git pack"));
        }
    }

    // The upstream read blocks without a limit of its own (the HTTP timeout ends when the headers arrive, not when
    // the body is consumed). It runs in another thread and the push thread waits only for what is left of the
    // deadline: when it expires the stream is closed and the permit and the write guard are freed. The reading thread
    // keeps its slot and its reference to the temporary directory until it really ends, so live readers stay bounded
    // and nobody writes into a deleted directory.
    private Optional<PreReceiveVerdict> ingestBase(PushWorkspace pushed, PreReceiveInput input,
            PushWorkspace.Budget budget, ValidationMode mode) {
        if (!readers.tryAcquire()) {
            log.warn("No upstream reader is free: abandoned reads are still alive");
            return Optional.of(busy(mode));
        }
        BaseRead read = new BaseRead(pushed, readers);
        pushed.retain();
        try {
            read.task = readerPool.submit(() -> {
                try {
                    read.started.set(true);
                    afterReadStarted.run();
                    if (read.abandoned.get()) {
                        return null;
                    }
                    try (InputStream base = fetcher.fetch(input.repository(), tips(input), git.maxRequestBytes(),
                            read::opened)) {
                        if (base != null) {
                            pushed.ingest(base, false, budget);
                        }
                        return null;
                    }
                } finally {
                    read.finished.set(true);
                    read.release();
                }
            });
        } catch (RuntimeException | Error notStarted) {
            read.release();
            throw notStarted;
        }
        try {
            read.task.get(Math.max(0, budget.deadlineNanos() - System.nanoTime()), TimeUnit.NANOSECONDS);
            return Optional.empty();
        } catch (TimeoutException expired) {
            read.abandon(input.challengeId());
            return Optional.of(unavailable(mode, TOO_LONG));
        } catch (InterruptedException interrupted) {
            read.abandon(input.challengeId());
            Thread.currentThread().interrupt();
            return Optional.of(unavailable(mode, "the validation was interrupted"));
        } catch (ExecutionException failure) {
            if (System.nanoTime() > budget.deadlineNanos()) {
                return Optional.of(unavailable(mode, TOO_LONG));
            }
            log.debug("The tips of challenge {} could not be fetched: {}", input.challengeId(),
                    failure.getCause() == null ? "unknown" : failure.getCause().getClass().getSimpleName());
            return Optional.of(unavailable(mode, "the current branches could not be fetched"));
        }
    }

    private static void closeQuietly(InputStream stream) {
        try {
            stream.close();
        } catch (IOException | RuntimeException ignored) {
            // The answer is abandoned anyway.
            log.trace("The abandoned upstream answer did not close cleanly");
        }
    }

    /** The read of the tips, which the push can abandon while it is still blocked. */
    private static final class BaseRead {

        /** The workspace this read holds a reference to. */
        private final PushWorkspace workspace;

        /** The slots of readers. */
        private final Semaphore slots;

        /** Whether the reference and the slot were already given back; they are given back exactly once. */
        private final AtomicBoolean released = new AtomicBoolean();

        /** Whether the reading thread began to run. */
        private final AtomicBoolean started = new AtomicBoolean();

        /** The raw answer body, once the upstream has answered. */
        private final AtomicReference<InputStream> body = new AtomicReference<>();

        /** Whether the push gave up on this read. */
        private final AtomicBoolean abandoned = new AtomicBoolean();

        /** Whether the reading thread has ended. */
        private final AtomicBoolean finished = new AtomicBoolean();

        /** The task that reads. */
        private volatile Future<Void> task;

        BaseRead(PushWorkspace pushedWorkspace, Semaphore readerSlots) {
            this.workspace = pushedWorkspace;
            this.slots = readerSlots;
        }

        // Called by the thread that reads when it ends and, when the task was cancelled before it ever ran (so its
        // own cleanup never will), by the thread that gave up.
        void release() {
            if (released.compareAndSet(false, true)) {
                workspace.close();
                slots.release();
            }
        }

        // An answer that arrives after the push gave up is closed as soon as it arrives.
        void opened(InputStream stream) {
            body.set(stream);
            if (abandoned.get()) {
                closeQuietly(stream);
            }
        }

        void abandon(Object challengeId) {
            abandoned.set(true);
            task.cancel(true);
            if (!started.get()) {
                release();
            }
            InputStream stalled = body.get();
            if (stalled != null) {
                closeQuietly(stalled);
            }
            if (started.get() && !finished.get()) {
                log.warn("The upstream read for challenge {} was abandoned and its thread is still alive", challengeId);
            }
        }
    }

    private TemplateValidationReport report(PushWorkspace pushed, PreReceiveInput input,
            PracticalChallengeEntity challenge, ValidationLimits limits) throws IOException {
        TemplateTree main = resulting(pushed, input, MAIN_REF, TemplateTree.MAIN, limits);
        TemplateTree tests = resulting(pushed, input, TESTS_REF, TemplateTree.TESTS, limits);
        return validation.validateTrees(challenge, main, tests, pushed.blobSource(), () -> {
            try {
                return workspace.missingContentOf(challenge, pushed.files(main, limits.maxReadBytes()),
                        pushed.files(tests, limits.maxReadBytes()));
            } catch (IOException unreadable) {
                throw new UncheckedIOException(unreadable);
            }
        });
    }

    private TemplateTree resulting(PushWorkspace pushed, PreReceiveInput input, String ref, String branch,
            ValidationLimits limits) throws IOException {
        String sha = shaAfter(input, ref);
        return sha == null ? TemplateTree.absent(branch) : pushed.tree(branch, sha, limits.maxFiles());
    }

    // El árbol resultante: el sha que el push deja en la rama, o el actual si el push no la toca.
    private static String shaAfter(PreReceiveInput input, String ref) {
        for (TeacherGitRefCommand command : input.commands()) {
            if (command.refName().equals(ref)) {
                return command.isDelete() ? null : command.newSha();
            }
        }
        String current = input.observed().shaOrZero(ref);
        return TemplateRef.ZERO_SHA.equals(current) ? null : current;
    }

    private static List<String> tips(PreReceiveInput input) {
        return input.observed().refs().values().stream().filter(sha -> !TemplateRef.ZERO_SHA.equals(sha)).distinct()
                .toList();
    }

    private static boolean touchesTheTemplate(List<TeacherGitRefCommand> commands) {
        return commands.stream().anyMatch(command -> !command.isDelete()
                && (MAIN_REF.equals(command.refName()) || TESTS_REF.equals(command.refName())));
    }

    private PreReceiveVerdict verdictOf(TemplateValidationReport report, ValidationMode mode) {
        if (report.status() == ValidationStatus.ERROR) {
            return unavailable(mode, "a rule of the validation could not run");
        }
        if (mode == ValidationMode.ON && report.errorCount() > 0) {
            return PreReceiveVerdict.refuse(REJECTED_CODE, "template validation failed",
                    PreReceiveMessages.of(report, PreReceiveMessages.Style.REFUSED));
        }
        return PreReceiveVerdict.proceedWith(PreReceiveMessages.of(report,
                mode == ValidationMode.ON ? PreReceiveMessages.Style.NOTICE : PreReceiveMessages.Style.SHADOW));
    }

    private PreReceiveVerdict contentRefusal(ValidationMode mode, String reason) {
        if (mode == ValidationMode.ON) {
            return PreReceiveVerdict.refuse(REJECTED_CODE, "template validation failed", PreReceiveMessages.refusal(reason));
        }
        return PreReceiveVerdict.proceedWith(List.of("Template validation (shadow, not enforced): " + reason));
    }

    // Una falla de la maquinaria nunca se presenta como contenido inválido.
    private PreReceiveVerdict unavailable(ValidationMode mode, String reason) {
        boolean blocks = mode == ValidationMode.ON
                && preReceive.getOnInfrastructureError() == InfrastructureErrorPolicy.REJECT;
        log.warn("The pre-receive validation could not run ({}); the push {}", reason, blocks ? "is refused" : "goes on");
        return blocks ? PreReceiveVerdict.refuse(UNAVAILABLE_CODE, "validator unavailable, retry",
                PreReceiveMessages.unavailable(reason)) : PreReceiveVerdict.proceed();
    }
}
