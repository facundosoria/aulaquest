package ar.edu.utn.frc.tup.p4.workspace.application;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Configuration of the base template snapshot cache, bound from the
 * {@code app.templates.snapshot} prefix.
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.templates.snapshot")
public class TemplateSnapshotProperties {

    /** Default number of snapshots kept in memory. */
    private static final int DEFAULT_MAX_ENTRIES = 4;

    /** Default lifetime of the resolved head of an unpinned base template. */
    private static final Duration DEFAULT_HEAD_TTL = Duration.ofSeconds(60);

    /**
     * Maximum number of snapshots kept in memory, least recently used evicted
     * first. A snapshot is immutable per (organization, base repository, base
     * commit), so the bound only caps memory and never affects correctness.
     */
    private int maxEntries = DEFAULT_MAX_ENTRIES;

    /**
     * How long the head commit resolved for a base template without a commit
     * pin is reused before it is resolved again. Pinned bases are not affected.
     */
    private Duration headTtl = DEFAULT_HEAD_TTL;
}
