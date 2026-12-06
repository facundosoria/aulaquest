package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Keeps, next to each published file, what llm-service answered about it. An
 * answer for something this service never announced is ignored, not an error:
 * the topic is shared and the message may be a duplicate or a stale one.
 */
@Service
public class MaterialIndexingService {

    /** Records the answers that match nothing. */
    private static final Logger LOG = LoggerFactory.getLogger(MaterialIndexingService.class);

    /** Content persistence. */
    private final CourseContentRepository contents;

    /**
     * @param contentRepository content persistence
     */
    public MaterialIndexingService(CourseContentRepository contentRepository) {
        this.contents = contentRepository;
    }

    /**
     * The tutor indexed the file.
     *
     * @param materialId content identifier
     * @param version version llm-service answered for
     */
    @Transactional
    public void indexed(UUID materialId, int version) {
        announced(materialId, version).ifPresent(CourseContent::markIndexed);
    }

    /**
     * The tutor gave up on the file.
     * @param materialId content identifier
     * @param version version llm-service answered for
     * @param reason stable code of the failure
     * @param subReason stable sub-code that narrows the reason, or null
     * @param hint human-readable hint on how to fix it, or null
     */
    @Transactional
    public void failed(UUID materialId, int version, String reason, String subReason, String hint) {
        announced(materialId, version)
                .ifPresent(content -> content.markIndexingFailed(reason, subReason, hint));
    }

    private Optional<CourseContent> announced(UUID materialId, int version) {
        Optional<CourseContent> content = contents.findById(materialId).filter(CourseContent::isAnnounced);
        if (content.isEmpty() || version != content.get().getMaterialVersion()) {
            LOG.warn("Ignored an indexing answer for material {} version {}", materialId, version);
            return Optional.empty();
        }
        if (OrganizationScope.current() != null) {
            OrganizationScope.requireVisible(content.get().getCourseCohort().getOrganizationId());
        }
        return content;
    }
}
