package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentType;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.RestrictionConditionType;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialPublished;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialRetired;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseSectionAvailabilityChanged;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.MaterialHash;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.MaterialObject;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.MaterialOwnership;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.MaterialRepository;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.MaterialSectionContent;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.MaterialSelection;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.mappers.InlineStyleSanitizer;
import ar.edu.utn.frc.tup.p4.repositories.ContentRestrictionSetRepository;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.safety.Safelist;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;

/**
 * Tells the AI tutor (llm-service) which material to read and which to forget. It
 * only builds the payload and hands it over; the dispatcher sends it after the
 * work is saved, so a broker failure never undoes what the user did.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class CourseMaterialEvents {

    /** Hash algorithm named in the contract. */
    static final String HASH_ALGORITHM = "SHA-256";

    /** Language of the material when the uploader does not say. */
    static final String DEFAULT_LANGUAGE = "es";

    /** Service that owns the file, as the contract names it. */
    static final String OWNER_SERVICE = "courses-service";

    /** Settings key containing the theoretical text map. */
    private static final String CONTENT_KEY = "content";

    /** Settings key containing the theoretical HTML/Markdown body. */
    private static final String HTML_KEY = "html";

    /** Settings key containing the theoretical body format. */
    private static final String FORMAT_KEY = "format";

    /** Default and normalized HTML format. */
    private static final String HTML_FORMAT = "HTML";

    /** Markdown format value accepted by the section settings contract. */
    private static final String MARKDOWN_FORMAT = "MARKDOWN";

    /** Records a material event the executor refused to queue. */
    private static final Logger LOG = LoggerFactory.getLogger(CourseMaterialEvents.class);

    /** Hands the payload to the dispatcher. */
    private final ApplicationEventPublisher publisher;

    /** Gives the bucket and the short-lived URL llm-service reads the file with. */
    private final ObjectStorageService storage;

    /** Reads what a teacher selected to publish of a repository. */
    private final RepositoryTrees repositoryTrees;

    /** Active restriction persistence used to resolve section availability windows. */
    private final ContentRestrictionSetRepository restrictionRepository;

    /**
     * @param eventPublisher hands the payload to the dispatcher
     * @param objectStorage bucket and read URLs
     * @param trees reads what a teacher selected to publish of a repository
     */
    public CourseMaterialEvents(ApplicationEventPublisher eventPublisher, ObjectStorageService objectStorage,
                                RepositoryTrees trees) {
        this(eventPublisher, objectStorage, trees, null);
    }

    /**
     * @param eventPublisher hands the payload to the dispatcher
     * @param objectStorage bucket and read URLs
     * @param trees reads what a teacher selected to publish of a repository
     * @param restrictionRepo active restriction repository
     */
    @Autowired
    public CourseMaterialEvents(ApplicationEventPublisher eventPublisher, ObjectStorageService objectStorage,
                                RepositoryTrees trees, ContentRestrictionSetRepository restrictionRepo) {
        this.publisher = eventPublisher;
        this.storage = objectStorage;
        this.repositoryTrees = trees;
        this.restrictionRepository = restrictionRepo;
    }

    /**
     * Announces an indexable file, link, video or repository.
     *
     * @param file the saved content, verified when it is a file
     */
    public void published(CourseContent file) {
        CourseMaterialPublished payload = publication(file);
        if (payload != null) {
            dispatch(payload);
        }
    }

    /**
     * Builds what the tutor must index, without sending it yet.
     *
     * @param file saved content
     * @return the payload, or {@code null} when the tutor must not index it
     */
    public CourseMaterialPublished publication(CourseContent file) {
        if (!file.isAnnounced()) {
            return null;
        }
        CourseSection section = file.getCourseSection();
        if (file.getType() == CourseContentType.GITHUB_REPO) {
            var version = file.getRepository();
            // A private repository is never announced, even if a historical row
            // still carries an indexing status from an old refresh.
            if (version == null || version.isPrivate()) {
                return null;
            }
            return repositoryEvent(file, section);
        }
        return file.isFile() ? fileEvent(file, section) : webEvent(file, section);
    }

    private Instant[] sectionAvailability(CourseSection section) {
        if (section == null || restrictionRepository == null) {
            return new Instant[]{null, null};
        }
        return restrictionRepository.findByCourseSectionIdAndActiveTrue(section.getId())
                .flatMap(set -> set.getActiveConditions().stream()
                        .filter(cond -> cond.getType() == RestrictionConditionType.DATE)
                        .findFirst())
                .map(cond -> new Instant[]{
                        cond.getAvailableFrom() != null ? cond.getAvailableFrom().toInstant() : null,
                        cond.getAvailableUntil() != null ? cond.getAvailableUntil().toInstant() : null
                })
                .orElseGet(() -> new Instant[]{null, null});
    }

    private CourseMaterialPublished fileEvent(CourseContent file, CourseSection section) {
        String uri = storage.presignDownload(file.getObjectKey(), file.getOriginalName(), false,
                CourseContentService.DOWNLOAD_TTL);
        Instant[] window = sectionAvailability(section);
        return new CourseMaterialPublished(
                file.getId(), file.getMaterialVersion(), CourseEventTypes.SOURCE_FILE,
                new MaterialObject(storage.bucket(), file.getObjectKey(), uri),
                new MaterialHash(HASH_ALGORITHM, file.getContentHash()),
                file.getSizeBytes(), file.getContentType(), file.getOriginalName(), null, null,
                file.getCourseCohort().getId(), section == null ? null : section.getId(),
                section == null ? null : section.getTitle(), file.getTitle(), DEFAULT_LANGUAGE,
                new MaterialOwnership(file.getCreatedUser(), OWNER_SERVICE), Instant.now(), file.getTitle(), null,
                null, null, null, window[0], window[1]);
    }

    private CourseMaterialPublished webEvent(CourseContent link, CourseSection section) {
        String source = link.getType() == CourseContentType.VIDEO_EXTERNAL
                ? CourseEventTypes.SOURCE_VIDEO : CourseEventTypes.SOURCE_LINK;
        Instant[] window = sectionAvailability(section);
        return new CourseMaterialPublished(
                link.getId(), link.getMaterialVersion(), source,
                null, null, null, null, null, link.getExternalUrl(),
                link.getTranscriptUrl(),
                link.getCourseCohort().getId(), section == null ? null : section.getId(),
                section == null ? null : section.getTitle(), link.getTitle(), DEFAULT_LANGUAGE,
                new MaterialOwnership(link.getCreatedUser(), OWNER_SERVICE), Instant.now(), link.getTitle(), null,
                null, null, null, window[0], window[1]);
    }

    private CourseMaterialPublished repositoryEvent(CourseContent repository, CourseSection section) {
        var version = repository.getRepository();
        RepositorySelection selection = repositoryTrees.selectionOf(repository.getId());
        MaterialSelection wireSelection = selection.isAll()
                ? null : new MaterialSelection(selection.includes(), selection.excludes());
        Instant[] window = sectionAvailability(section);
        return new CourseMaterialPublished(
                repository.getId(), repository.getMaterialVersion(), CourseEventTypes.SOURCE_REPOSITORY,
                null, null, null, null, null, version.permalink(), null,
                repository.getCourseCohort().getId(), section == null ? null : section.getId(),
                section == null ? null : section.getTitle(), repository.getTitle(), DEFAULT_LANGUAGE,
                new MaterialOwnership(repository.getCreatedUser(), OWNER_SERVICE), Instant.now(), repository.getTitle(),
                new MaterialRepository("GITHUB", version.owner(), version.name(), version.ref(),
                        version.commitSha(), null, null, wireSelection),
                null, null, null, window[0], window[1]);
    }

    /**
     * Tells the tutor to stop using a file that was announced.
     *
     * @param file the file about to be deleted
     * @param actor user who deletes it
     */
    public void retired(CourseContent file, UUID actor) {
        CourseMaterialRetired payload = retirement(file, actor);
        if (payload != null) {
            dispatch(payload);
        }
    }

    /**
     * Builds the retirement of the announced version, without sending it yet.
     *
     * @param file content whose current version must be forgotten
     * @param actor user or service doing it, may be {@code null}
     * @return the payload, or {@code null} when the content was not announced
     */
    public CourseMaterialRetired retirement(CourseContent file, UUID actor) {
        if (!file.isAnnounced()) {
            return null;
        }
        return new CourseMaterialRetired(file.getId(), file.getMaterialVersion(),
                file.getCourseCohort().getId(), actor, Instant.now());
    }

    /**
     * Handles a version change as one unit: the dispatcher sends the retirement
     * first and only announces the replacement when it reached the broker.
     *
     * @param retired version to forget, or {@code null} when there was none
     * @param published replacement, or {@code null} when nothing is announced
     */
    public void replaced(CourseMaterialRetired retired, CourseMaterialPublished published) {
        if (retired == null && published == null) {
            return;
        }
        dispatch(new CourseMaterialReplacement(retired, published));
    }

    /**
     * Announces a prepared published material payload.
     *
     * @param payload material payload to announce
     */
    public void publish(CourseMaterialPublished payload) {
        if (payload != null) {
            dispatch(payload);
        }
    }

    /**
     * Announces a prepared retirement payload.
     *
     * @param payload retirement payload to announce
     */
    public void retire(CourseMaterialRetired payload) {
        if (payload != null) {
            dispatch(payload);
        }
    }

    /**
     * Determines whether the settings map contains non-empty theoretical text.
     *
     * @param settings raw section settings map
     * @return true when non-empty text exists
     */
    public static boolean hasTheoreticalText(Map<String, Object> settings) {
        if (settings == null) {
            return false;
        }
        Object contentObj = settings.get(CONTENT_KEY);
        if (!(contentObj instanceof Map<?, ?> contentMap)) {
            return false;
        }
        Object htmlObj = contentMap.get(HTML_KEY);
        if (htmlObj == null) {
            return false;
        }
        String text = htmlObj.toString().trim();
        if (text.isEmpty()) {
            return false;
        }
        Object formatObj = contentMap.get(FORMAT_KEY);
        String format = formatObj == null ? HTML_FORMAT : formatObj.toString();
        if (MARKDOWN_FORMAT.equalsIgnoreCase(format)) {
            return !text.isBlank();
        }
        return !Jsoup.parse(text).text().isBlank();
    }

    /**
     * Extracts the raw theoretical text/HTML from settings if present.
     *
     * @param settings section settings
     * @return raw content string or null
     */
    public static String extractTheoreticalText(Map<String, Object> settings) {
        if (settings == null) {
            return null;
        }
        Object contentObj = settings.get(CONTENT_KEY);
        if (!(contentObj instanceof Map<?, ?> contentMap)) {
            return null;
        }
        Object htmlObj = contentMap.get(HTML_KEY);
        return htmlObj == null ? null : htmlObj.toString();
    }

    /**
     * Extracts the theoretical format ("HTML" or "MARKDOWN") from settings.
     *
     * @param settings section settings
     * @return format string
     */
    public static String extractTheoreticalFormat(Map<String, Object> settings) {
        if (settings == null) {
            return HTML_FORMAT;
        }
        Object contentObj = settings.get(CONTENT_KEY);
        if (!(contentObj instanceof Map<?, ?> contentMap)) {
            return HTML_FORMAT;
        }
        Object formatObj = contentMap.get(FORMAT_KEY);
        return formatObj == null ? HTML_FORMAT : formatObj.toString();
    }

    /**
     * Checks if the theoretical text or format has meaningfully changed between two settings snapshots.
     *
     * @param beforeSettings settings before update
     * @param afterSettings settings after update
     * @return true if theoretical content is equivalent
     */
    public static boolean theoreticalContentEquals(Map<String, Object> beforeSettings,
                                                   Map<String, Object> afterSettings) {
        String beforeText = extractTheoreticalText(beforeSettings);
        String afterText = extractTheoreticalText(afterSettings);
        String beforeFormat = extractTheoreticalFormat(beforeSettings);
        String afterFormat = extractTheoreticalFormat(afterSettings);
        return Objects.equals(beforeText, afterText) && Objects.equals(beforeFormat, afterFormat);
    }

    /**
     * Builds what the tutor must index for a theoretical section.
     *
     * @param section the section entity
     * @param actor user or service publishing the section
     * @return payload or null if no theoretical text is present
     */
    public CourseMaterialPublished sectionPublication(CourseSection section, UUID actor) {
        if (section == null || !hasTheoreticalText(section.getSettings())) {
            return null;
        }
        Map<String, Object> settings = section.getSettings();
        Map<?, ?> contentMap = (Map<?, ?>) settings.get(CONTENT_KEY);
        String text = contentMap.get(HTML_KEY) == null ? "" : contentMap.get(HTML_KEY).toString();
        Object formatObj = contentMap.get(FORMAT_KEY);
        String format = formatObj == null ? HTML_FORMAT : formatObj.toString();

        if (MARKDOWN_FORMAT.equalsIgnoreCase(format)) {
            format = MARKDOWN_FORMAT;
        } else {
            format = HTML_FORMAT;
            Safelist safelist = Safelist.relaxed()
                    .addAttributes(":all", "style")
                    .removeTags("script", "iframe")
                    .removeProtocols("a", "href", "javascript");
            text = Jsoup.clean(text, "", safelist, new Document.OutputSettings().prettyPrint(false));
            text = InlineStyleSanitizer.sanitize(text);
        }
        final int maxContentLength = 100000;
        if (text.length() > maxContentLength) {
            text = text.substring(0, maxContentLength);
        }

        CourseSection parent = section.getParentSection();
        String unit = parent != null ? parent.getTitle() : section.getTitle();
        Integer unitOrder = parent != null ? parent.getOrderIndex() : section.getOrderIndex();
        UUID parentSectionId = parent != null ? parent.getId() : null;
        Instant[] window = sectionAvailability(section);

        return new CourseMaterialPublished(
                section.getId(),
                (int) section.getRevision(),
                CourseEventTypes.SOURCE_SECTION,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                section.getCourseCohort().getId(),
                section.getId(),
                unit,
                unit,
                DEFAULT_LANGUAGE,
                new MaterialOwnership(actor, OWNER_SERVICE),
                Instant.now(),
                section.getTitle(),
                null,
                parentSectionId,
                unitOrder,
                new MaterialSectionContent(format, text),
                window[0],
                window[1]);
    }

    /**
     * Announces a change in a section's availability window.
     *
     * @param courseCohortId cohort identifier
     * @param sectionId section identifier
     * @param availableFrom opening instant in UTC, or null
     * @param availableUntil closing instant in UTC, or null
     */
    public void sectionAvailabilityChanged(UUID courseCohortId, UUID sectionId,
                                           Instant availableFrom, Instant availableUntil) {
        dispatch(new CourseSectionAvailabilityChanged(courseCohortId, sectionId,
                availableFrom, availableUntil, Instant.now()));
    }

    /**
     * Builds the retirement of a theoretical section.
     *
     * @param section the section entity
     * @param revision revision version to retire
     * @param actor user or service performing the retirement
     * @return the retirement payload
     */
    public CourseMaterialRetired sectionRetirement(CourseSection section, long revision, UUID actor) {
        if (section == null) {
            return null;
        }
        return new CourseMaterialRetired(
                section.getId(),
                (int) revision,
                section.getCourseCohort().getId(),
                actor,
                Instant.now());
    }

    // A full material queue must not turn a request that already committed into
    // a 500: the event is lost, but the user is not told the save failed.
    private void dispatch(Object event) {
        try {
            publisher.publishEvent(event);
        } catch (RejectedExecutionException rejected) {
            LOG.error("A material event was rejected by the executor and will not be sent", rejected);
        }
    }
}
