package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanTemplateViews;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanTemplateEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanTemplateNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanTemplateJpaRepository;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;
import lombok.RequiredArgsConstructor;
import org.hibernate.StaleStateException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * A professor's private library of reusable grading plan documents. A template is only a stored, named
 * document: applying it copies the document into the editor and saves it through the regular plan save, so
 * nothing references a template and it can be renamed, rewritten or deleted freely. Every lookup is scoped
 * by the owner and a foreign id answers exactly like an unknown one.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class GradingPlanTemplateService {
    /** Most templates one professor may keep. */
    public static final int MAX_TEMPLATES_PER_PROFESSOR = 50;
    /** Unique index on the owner and the lower-cased name, PostgreSQL only. */
    private static final String NAME_INDEX = "uq_grading_plan_template_name";
    /** Logger of the skipped unreadable rows. */
    private static final Logger LOGGER = LoggerFactory.getLogger(GradingPlanTemplateService.class);
    /** Internal codec, the same one the plan versions use. */
    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** Owner-scoped storage. */
    private final GradingPlanTemplateJpaRepository templates;
    /** The very same document validation and defaults as the plan save. */
    private final GradingPlanNormalizer normalizer;

    /**
     * Lists the caller's templates, newest update first.
     * @param caller authenticated professor
     * @param language optional language name, case-insensitive; null lists every language
     * @return the caller's templates only
     */
    @Transactional(readOnly = true)
    public List<GradingPlanTemplateViews.Template> list(String caller, String language) {
        var found = language == null
                ? templates.findAllByOwnerProfessorIdOrderByUpdatedAtDescCreatedAtDesc(caller)
                : templates.findAllByOwnerProfessorIdAndLanguageOrderByUpdatedAtDescCreatedAtDesc(caller,
                        parse(language));
        List<GradingPlanTemplateViews.Template> readable = new ArrayList<>();
        for (var entity : found) {
            try {
                readable.add(view(entity));
            } catch (JacksonException unreadable) {
                // One stale or corrupt row must not hide the rest; the document itself is never logged.
                LOGGER.warn("Skipping grading plan template {} of professor {}: its stored document cannot be read",
                        entity.getId(), entity.getOwnerProfessorId());
            }
        }
        return readable;
    }

    /**
     * Saves a new template after validating its document like a plan save.
     * @param caller authenticated professor
     * @param request name and complete document
     * @return the saved template
     */
    @Transactional
    public GradingPlanTemplateViews.Template create(String caller, GradingPlanTemplateViews.WriteRequest request) {
        String name = name(request);
        var document = normalizer.normalize(request.document());
        if (templates.countByOwnerProfessorId(caller) >= MAX_TEMPLATES_PER_PROFESSOR) {
            throw new InvalidEvaluationRubricException("You can keep at most " + MAX_TEMPLATES_PER_PROFESSOR
                    + " grading plan templates; delete one first");
        }
        if (templates.existsByOwnerProfessorIdAndNameIgnoreCase(caller, name)) {
            throw new InvalidEvaluationRubricException(duplicateName(name));
        }
        var entity = new GradingPlanTemplateEntity(caller, name, document.language(), content(document));
        return view(flush(() -> templates.saveAndFlush(entity), name));
    }

    /**
     * Renames and rewrites one of the caller's templates.
     * @param caller authenticated professor
     * @param templateId template identity
     * @param request name and complete document
     * @return the updated template
     * @throws GradingPlanTemplateNotFoundException if it is not the caller's, or does not exist
     */
    @Transactional
    public GradingPlanTemplateViews.Template update(String caller, UUID templateId,
                                                    GradingPlanTemplateViews.WriteRequest request) {
        var entity = owned(caller, templateId);
        String name = name(request);
        var document = normalizer.normalize(request.document());
        if (templates.existsByOwnerProfessorIdAndNameIgnoreCaseAndIdNot(caller, name, templateId)) {
            throw new InvalidEvaluationRubricException(duplicateName(name));
        }
        entity.replace(name, document.language(), content(document));
        try {
            return view(flush(() -> templates.saveAndFlush(entity), name));
        } catch (ObjectOptimisticLockingFailureException | StaleStateException deletedMeanwhile) {
            // A concurrent delete removed the row between the lookup and the update.
            throw new GradingPlanTemplateNotFoundException(deletedMeanwhile);
        }
    }

    /**
     * Deletes one of the caller's templates; nothing references it, so the row is removed.
     * @param caller authenticated professor
     * @param templateId template identity
     * @throws GradingPlanTemplateNotFoundException if it is not the caller's, or does not exist
     */
    @Transactional
    public void delete(String caller, UUID templateId) {
        var entity = owned(caller, templateId);
        try {
            templates.delete(entity);
            templates.flush();
        } catch (ObjectOptimisticLockingFailureException | StaleStateException deletedMeanwhile) {
            throw new GradingPlanTemplateNotFoundException(deletedMeanwhile);
        }
    }

    // Plan instruction sections have no size bound, so the stored document gets one here only.
    private static String content(GradingPlanDocument document) {
        String content = JSON.writeValueAsString(document);
        if (content.length() > GradingPlanLimits.MAX_TEMPLATE_DOCUMENT_LENGTH) {
            throw new InvalidEvaluationRubricException("The grading plan is too large to keep as a template: "
                    + "its document may have at most " + GradingPlanLimits.MAX_TEMPLATE_DOCUMENT_LENGTH
                    + " characters once serialized");
        }
        return content;
    }

    private GradingPlanTemplateEntity owned(String caller, UUID templateId) {
        return templates.findByIdAndOwnerProfessorId(templateId, caller)
                .orElseThrow(GradingPlanTemplateNotFoundException::new);
    }

    // Two concurrent writes of one name: the unique index answers like the pre-check does.
    private static GradingPlanTemplateEntity flush(java.util.function.Supplier<GradingPlanTemplateEntity> write,
                                                   String name) {
        try {
            return write.get();
        } catch (DataIntegrityViolationException concurrent) {
            String cause = concurrent.getMostSpecificCause().getMessage();
            if (cause != null && cause.contains(NAME_INDEX)) {
                throw new InvalidEvaluationRubricException(duplicateName(name), concurrent);
            }
            // Any other integrity failure is a server fault, not the shared "already exists" conflict.
            throw new IllegalStateException("The grading plan template could not be stored", concurrent);
        }
    }

    private static String name(GradingPlanTemplateViews.WriteRequest request) {
        if (request == null || request.document() == null) {
            throw new InvalidEvaluationRubricException("A template name and a complete grading plan are required");
        }
        String name = request.name() == null ? "" : request.name().strip();
        if (name.isEmpty() || name.length() > GradingPlanTemplateEntity.NAME_LENGTH) {
            throw new InvalidEvaluationRubricException("The template name must have 1 to "
                    + GradingPlanTemplateEntity.NAME_LENGTH + " characters");
        }
        return name;
    }

    private static ProgrammingLanguage parse(String language) {
        try {
            return ProgrammingLanguage.valueOf(language.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw new InvalidEvaluationRubricException("The language filter must be one of "
                    + List.of(ProgrammingLanguage.values()), unknown);
        }
    }

    private static String duplicateName(String name) {
        return "You already have a grading plan template named '" + name + "'";
    }

    private static GradingPlanTemplateViews.Template view(GradingPlanTemplateEntity entity) {
        return new GradingPlanTemplateViews.Template(entity.getId(), entity.getName(), entity.getLanguage(),
                JSON.readValue(entity.getDocumentContent(), GradingPlanDocument.class), entity.getCreatedAt(),
                entity.getUpdatedAt());
    }
}
