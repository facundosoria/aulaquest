package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * Announces the HTML pages and Markdown files that were published while those
 * types were not yet indexable. Runs once the application is ready; after the
 * first announcement the row keeps a status and is not selected again.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class MaterialIndexingBackfillJob {

    /** Types that became indexable after the first release. */
    private static final Set<String> BACKFILL_TYPES = Set.of("text/html", "text/markdown");

    /** Records the backfill result. */
    private static final Logger LOG = LoggerFactory.getLogger(MaterialIndexingBackfillJob.class);

    /** Content persistence. */
    private final CourseContentRepository contents;

    /** Announces the material to the AI tutor. */
    private final CourseMaterialEvents events;

    /**
     * @param contentRepository content persistence
     * @param materialEvents announces the material to the AI tutor
     */
    public MaterialIndexingBackfillJob(CourseContentRepository contentRepository,
                                       CourseMaterialEvents materialEvents) {
        this.contents = contentRepository;
        this.events = materialEvents;
    }

    /** Runs the one-time backfill after startup; a failure is logged and does not stop the app. */
    @EventListener(ApplicationReadyEvent.class)
    public void run() {
        try {
            int announced = backfill();
            if (announced > 0) {
                LOG.info("Announced {} HTML/Markdown materials for indexing", announced);
            }
        } catch (RuntimeException failure) {
            LOG.error("The HTML/Markdown indexing backfill failed", failure);
        }
    }

    /**
     * Announces every ready HTML/Markdown row that has no indexing status yet.
     *
     * @return how many rows were announced
     */
    int backfill() {
        List<CourseContent> rows = contents.findReadyWithoutIndexing(BACKFILL_TYPES);
        int announced = 0;
        for (CourseContent content : rows) {
            try {
                content.announce();
                CourseContent saved = contents.save(content);
                events.published(saved);
                announced++;
            } catch (RuntimeException failure) {
                LOG.warn("Could not announce material {} for indexing", content.getId(), failure);
            }
        }
        return announced;
    }
}
