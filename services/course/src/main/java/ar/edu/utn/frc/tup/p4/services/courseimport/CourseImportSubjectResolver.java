package ar.edu.utn.frc.tup.p4.services.courseimport;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseBaseRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.services.NameKeys;
import ar.edu.utn.frc.tup.p4.services.courseBase.CourseBaseService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Resolves the subject (Course Base) of an import: an existing one by id, or one
 * created with the data of the document. Creating requires the Course Base write
 * permission; a subject whose normalized name (no accents, case-insensitive)
 * already exists in the institution is reused instead of duplicated, and the
 * institution row is locked so two concurrent imports cannot both create it.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class CourseImportSubjectResolver {

    /** Permission of {@code POST /course-bases}. */
    public static final String COURSE_BASE_WRITE = "course.course-base.write";

    /** Legacy roles of the Course Base write permission. */
    private static final String[] COURSE_BASE_WRITE_ROLES = {"GESTOR", "ADMIN"};

    /** The course bases. */
    private final CourseBaseRepository courseBases;
    /** The institutions. */
    private final InstitutionRepository institutions;
    /** The course base service. */
    private final CourseBaseService courseBaseService;
    /** The users. */
    private final CurrentUserProvider users;
    /** The evaluator. */
    private final ObjectProvider<PermissionEvaluator> evaluator;
    /** The authz properties. */
    private final ObjectProvider<AuthzProperties> authzProperties;

    /**
     * Creates the resolver.
     * @param courseBaseRepository Course Base persistence
     * @param institutionRepository institution persistence
     * @param service Course Base creation service
     * @param currentUser authenticated user
     * @param permissionEvaluator platform permission evaluator
     * @param properties authz configuration
     */
    public CourseImportSubjectResolver(CourseBaseRepository courseBaseRepository,
            InstitutionRepository institutionRepository, CourseBaseService service, CurrentUserProvider currentUser,
            ObjectProvider<PermissionEvaluator> permissionEvaluator, ObjectProvider<AuthzProperties> properties) {
        this.courseBases = courseBaseRepository;
        this.institutions = institutionRepository;
        this.courseBaseService = service;
        this.users = currentUser;
        this.evaluator = permissionEvaluator;
        this.authzProperties = properties;
    }

    /**
     * Resolves without writing: the id of an existing subject, the id of the
     * subject a create block would reuse, or null when it would be created.
     * @param payload canonical document
     * @return subject id or null
     */
    public UUID check(CourseImportPayloadDto payload) {
        UUID id = existingId(payload);
        if (id != null) {
            return requireExisting(id);
        }
        CourseImportPayloadDto.SubjectCreate create = payload.subject().create();
        Institution institution = institution(create, false);
        Optional<CourseBase> match = sameName(institution.getId(), create.name());
        if (match.isPresent()) {
            return match.get().getId();
        }
        requireCreatePermission();
        return null;
    }

    /**
     * Locks the institution row of the subject before the import is looked up, so two
     * creates of the same import run one after the other: the second one then sees the
     * committed import and replays it or answers 409. A subject given by id locks the
     * institution of that subject; a subject to create locks its institution. When the
     * institution cannot be determined nothing is locked, and resolution reports it later.
     * @param payload canonical document
     */
    public void lockInstitution(CourseImportPayloadDto payload) {
        UUID id = existingId(payload);
        UUID institutionId = null;
        if (id != null) {
            institutionId = courseBases.findByIdAndActiveTrue(id)
                    .map(base -> base.getInstitution().getId()).orElse(null);
        } else if (payload.subject() != null && payload.subject().create() != null) {
            institutionId = createInstitutionId(payload.subject().create());
        }
        if (institutionId != null) {
            institutions.findLockedActiveById(institutionId);
        }
    }

    /**
     * Resolves inside the import transaction, creating the subject when needed.
     * @param payload canonical document
     * @return subject id
     */
    public UUID resolve(CourseImportPayloadDto payload) {
        return resolve(payload, true);
    }

    /**
     * Resolves for the worker: permission was checked at enqueue.
     * @param payload canonical document
     * @return subject id
     */
    public UUID resolveForJob(CourseImportPayloadDto payload) {
        return resolve(payload, false);
    }

    private UUID resolve(CourseImportPayloadDto payload, boolean enforceCreatePermission) {
        UUID id = existingId(payload);
        if (id != null) {
            return requireExisting(id);
        }
        CourseImportPayloadDto.SubjectCreate create = payload.subject().create();
        Institution institution = institution(create, true);
        Optional<CourseBase> match = sameName(institution.getId(), create.name());
        if (match.isPresent()) {
            return match.get().getId();
        }
        if (enforceCreatePermission) {
            requireCreatePermission();
        }
        CreateCourseBaseRequestDto request = new CreateCourseBaseRequestDto();
        request.setInstitutionId(institution.getId());
        request.setName(create.name());
        request.setShortName(create.shortName());
        request.setShortDescription(create.shortDescription());
        request.setLongDescription(create.longDescription());
        return courseBaseService.create(request).getId();
    }

    private static UUID existingId(CourseImportPayloadDto payload) {
        if (payload.subject() != null && payload.subject().id() != null) {
            return payload.subject().id();
        }
        return payload.subject() == null ? payload.courseBaseId() : null;
    }

    private UUID requireExisting(UUID id) {
        CourseBase base = courseBases.findByIdAndActiveTrue(id).orElseThrow(() -> CourseImportErrors.of(
                HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_IMPORT_SUBJECT_NOT_FOUND, "path", "subject.id",
                "Course Base not found or inactive"));
        OrganizationScope.requireVisible(base.getOrganizationId());
        return base.getId();
    }

    private UUID createInstitutionId(CourseImportPayloadDto.SubjectCreate create) {
        if (create.institutionId() != null) {
            return create.institutionId();
        }
        List<Institution> active = institutions.findAllByActiveTrue();
        return active.size() == 1 ? active.get(0).getId() : null;
    }

    private Institution institution(CourseImportPayloadDto.SubjectCreate create, boolean lock) {
        UUID id = createInstitutionId(create);
        if (id == null) {
            throw CourseImportDocument.invalid(CourseErrorCodeDto.COURSE_IMPORT_INVALID,
                    "subject.create.institution_id", "institution_id is required");
        }
        Optional<Institution> found = lock ? institutions.findLockedActiveById(id) : institutions.findByIdAndActiveTrue(id);
        return found.orElseThrow(() -> CourseImportDocument.invalid(CourseErrorCodeDto.COURSE_IMPORT_INVALID,
                "subject.create.institution_id", "institution must exist and be active"));
    }

    private Optional<CourseBase> sameName(UUID institutionId, String name) {
        String key = NameKeys.normalize(name);
        UUID organization = OrganizationScope.current();
        return courseBases.findAllByInstitutionIdAndActiveTrue(institutionId).stream()
                .filter(base -> organization == null || organization.equals(base.getOrganizationId()))
                .filter(base -> key != null && key.equals(NameKeys.normalize(base.getName())))
                .findFirst();
    }

    private void requireCreatePermission() {
        PermissionEvaluator permissions = evaluator.getIfAvailable();
        AuthzProperties properties = authzProperties.getIfAvailable();
        boolean allowed;
        if (permissions != null && properties != null) {
            try {
                permissions.require(AuthzIdentity.current(properties.getHeaders()), COURSE_BASE_WRITE,
                        COURSE_BASE_WRITE_ROLES);
                allowed = true;
            } catch (PermissionDeniedException denied) {
                allowed = false;
            }
        } else {
            allowed = users.isGestor() || users.isAdmin();
        }
        if (!allowed) {
            throw CourseImportErrors.of(HttpStatus.FORBIDDEN, CourseErrorCodeDto.COURSE_IMPORT_SUBJECT_CREATE_FORBIDDEN,
                    "path", "subject.create", "Creating a subject requires " + COURSE_BASE_WRITE);
        }
    }
}
