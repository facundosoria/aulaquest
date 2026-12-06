package ar.edu.utn.frc.tup.p4.assessment.stacklayer.application;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.domain.StackLayerEntry;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.domain.StackLayerUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.infrastructure.StackLayerProperties;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.FileSystemResource;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Implementation of {@link StackLayerService} that serves signed manifests and blobs
 * from the configured server volume.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public final class StackLayerServiceImpl implements StackLayerService {

    /** Allowed architecture identifier pattern. */
    private static final Pattern ARCH_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]+$");

    /** Allowed sha256 hex string pattern. */
    private static final Pattern SHA256_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

    /** Architectures a session may download, the Mac's: Apple silicon and Intel. */
    private static final List<String> SESSION_ARCHES = List.of("aarch64", "x86_64");

    /** Module configuration properties. */
    private final StackLayerProperties properties;

    /** Session store to look up session and attempt bindings. */
    private final SessionStore sessionStore;

    /** JSON mapper for parsing stored manifests and stack snapshots. */
    private final JsonMapper jsonMapper;

    /** Attempts, to find the challenge of a session. */
    private final AttemptJpaRepository attempts;

    @Override
    public Optional<byte[]> getManifest(UUID sessionId, String attemptId, String arch) {
        if (!properties.isEnabled() || sessionFor(sessionId, attemptId).isEmpty() || !validArch(arch)) {
            return Optional.empty();
        }
        return volume().legacyManifest(arch);
    }

    @Override
    public Optional<List<StackLayerEntry>> getManifests(UUID sessionId, String attemptId, String arch) {
        if (!properties.isEnabled()) {
            return Optional.empty();
        }
        Optional<AssessmentSessionEntity> session = sessionFor(sessionId, attemptId);
        if (session.isEmpty() || !validArch(arch)) {
            return Optional.empty();
        }
        StackLayerVolume volume = volume();
        String challengeId = challengeOf(attemptId);
        return Optional.of(familiesOf(session.get()).stream()
                .map(family -> new StackLayerEntry(family, volume.sessionManifest(challengeId, family, arch)
                        .orElseThrow(() -> new StackLayerUnavailableException(family, arch))))
                .toList());
    }

    @Override
    public Optional<StackLayerBlob> getBlob(UUID sessionId, String attemptId, String sha256) {
        if (!properties.isEnabled() || sha256 == null || !SHA256_PATTERN.matcher(sha256).matches()) {
            return Optional.empty();
        }
        Optional<AssessmentSessionEntity> session = sessionFor(sessionId, attemptId);
        if (session.isEmpty()) {
            return Optional.empty();
        }
        StackLayerVolume volume = volume();
        if (!sessionNames(volume, session.get(), challengeOf(attemptId), sha256)) {
            return Optional.empty();
        }
        Optional<Path> blobPath = volume.blob(sha256);
        if (blobPath.isEmpty()) {
            return Optional.empty();
        }
        try {
            long size = Files.size(blobPath.get());
            if (size > properties.maxBytes()) {
                log.warn("Requested blob {} size {} exceeds maximum allowed {}", sha256, size, properties.maxBytes());
                return Optional.empty();
            }
            return Optional.of(new StackLayerBlob(new FileSystemResource(blobPath.get()), size));
        } catch (IOException e) {
            log.error("Failed to inspect blob file at {}", blobPath.get(), e);
            return Optional.empty();
        }
    }

    /**
     * Whether one of the manifests this session can receive names the blob: a session never downloads a
     * layer of another challenge.
     * @param volume the volume
     * @param session the session
     * @param challengeId the session's challenge, or null
     * @param sha256 the blob digest
     * @return whether the session may download it
     */
    private boolean sessionNames(StackLayerVolume volume, AssessmentSessionEntity session, String challengeId,
            String sha256) {
        List<String> families = familiesOf(session);
        return SESSION_ARCHES.stream().anyMatch(arch -> families.stream()
                .map(family -> volume.sessionManifest(challengeId, family, arch))
                .flatMap(Optional::stream)
                .map(volume::layerSha)
                .flatMap(Optional::stream)
                .anyMatch(sha256::equalsIgnoreCase)
                || volume.legacyManifest(arch).flatMap(volume::layerSha).filter(sha256::equalsIgnoreCase).isPresent());
    }

    /**
     * The toolchain aliases of the stack the session paired with, in order and without repeats. A session
     * stored before the snapshot existed gets Maven, the only layer the v1 manifest served.
     * @param session the session that asked
     * @return the toolchain aliases of its stack
     */
    private List<String> familiesOf(AssessmentSessionEntity session) {
        String snapshot = session.getStackSnapshot();
        if (snapshot == null || snapshot.isBlank()) {
            return List.of(StackLayerVolume.LEGACY_FAMILY);
        }
        JsonNode stack;
        try {
            stack = jsonMapper.readTree(snapshot);
        } catch (RuntimeException unreadable) {
            throw new IllegalStateException("Stored stack snapshot of session " + session.getId()
                    + " is not valid JSON", unreadable);
        }
        Set<String> families = new LinkedHashSet<>();
        for (JsonNode toolchain : stack.path("toolchains")) {
            String alias = toolchain.path("alias").asString();
            if (alias != null && StackLayerVolume.ALIAS_PATTERN.matcher(alias).matches()) {
                families.add(alias);
            }
        }
        if (families.isEmpty()) {
            throw new IllegalStateException("Stored stack snapshot of session " + session.getId()
                    + " names no toolchain");
        }
        return List.copyOf(families);
    }

    /**
     * The practical challenge of an attempt, whose own layers win over the base ones.
     * @param attemptId the attempt
     * @return the challenge id, or null when it cannot be resolved
     */
    private String challengeOf(String attemptId) {
        return attempts.findByIdWithChallenge(attemptId)
                .map(AttemptEntity::getPracticalChallenge)
                .map(challenge -> challenge.getId())
                .orElse(null);
    }

    private StackLayerVolume volume() {
        return new StackLayerVolume(properties.root(), jsonMapper);
    }

    private static boolean validArch(String arch) {
        return arch != null && ARCH_PATTERN.matcher(arch).matches();
    }

    private Optional<AssessmentSessionEntity> sessionFor(UUID sessionId, String attemptId) {
        return sessionStore.findById(sessionId)
                .filter(session -> session.getAttemptId().equals(attemptId));
    }
}
