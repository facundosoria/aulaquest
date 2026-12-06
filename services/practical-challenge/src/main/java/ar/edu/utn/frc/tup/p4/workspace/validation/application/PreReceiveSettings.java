package ar.edu.utn.frc.tup.p4.workspace.validation.application;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Settings of the validation that runs in the proxy of the teacher push, before the push is forwarded to the Git
 * provider, bound from {@code app.template-validation.pre-receive}. The mode ({@code off}, {@code shadow},
 * {@code on}) is the one of {@code app.template-validation.mode}; the limits of the template are the ones of
 * {@link TemplateValidationProperties}.
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.template-validation.pre-receive")
@SuppressWarnings("PMD.CommentSize")
public class PreReceiveSettings {

    /** Default most pushes validated at the same time. */
    private static final int DEFAULT_MAX_CONCURRENT = 2;

    /** Default seconds one validation may take. */
    private static final long DEFAULT_TIMEOUT_SECONDS = 30L;

    /** Default most objects in a pushed pack. */
    private static final int DEFAULT_MAX_OBJECTS = 5_000;

    /** Default most bytes the commits and trees of a pushed pack may expand to. */
    private static final long DEFAULT_MAX_METADATA_BYTES = 4_194_304L;

    /** Most pushes validated at the same time; the others are told to retry. */
    private int maxConcurrent = DEFAULT_MAX_CONCURRENT;

    /** Time one validation may take, from the first byte read to the verdict. */
    private Duration timeout = Duration.ofSeconds(DEFAULT_TIMEOUT_SECONDS);

    /** What an infrastructure failure (not a problem of the content) does when the mode is {@code on}. */
    private InfrastructureErrorPolicy onInfrastructureError = InfrastructureErrorPolicy.REJECT;

    /** Most objects a pushed pack may hold. */
    private int maxObjects = DEFAULT_MAX_OBJECTS;

    /** Most bytes the commits and trees of a pushed pack may expand to, summed; files are bounded one by one. */
    private long maxMetadataBytes = DEFAULT_MAX_METADATA_BYTES;

    /** What an infrastructure failure of the validation does to a push when the mode is {@code on}. */
    public enum InfrastructureErrorPolicy {

        /** The push is refused with "validator unavailable, retry": the gate is never skipped. */
        REJECT,

        /** The push goes on without the validation, which is logged. */
        ALLOW
    }
}
