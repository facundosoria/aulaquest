package ar.edu.utn.frc.tup.p4.services.courseBase;

import ar.edu.utn.frc.tup.p4.dtos.CourseBasePageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseBaseResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseBaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateCourseBaseRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.mappers.CourseCohortMapper;
import ar.edu.utn.frc.tup.p4.mappers.WireKeys;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.services.InMemoryPagination;
import ar.edu.utn.frc.tup.p4.services.NameConflictException;
import ar.edu.utn.frc.tup.p4.services.NameKeys;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Manages Course Base creation, edition, queries, and activation state.
 */
@Service
public class CourseBaseService {

    /** Position of each status in the courses of a subject: the ones in use first. */
    private static final Map<CohortStatus, Integer> STATUS_ORDER = Map.of(
            CohortStatus.ACTIVE, 0, CohortStatus.DRAFT, 1, CohortStatus.ARCHIVED, 2);

    /** Courses of a subject: by status, then the newest first. */
    private static final Comparator<CourseCohort> COHORT_ORDER = Comparator
            .comparing((CourseCohort cohort) -> STATUS_ORDER.getOrDefault(cohort.getStatus(), STATUS_ORDER.size()))
            .thenComparing(CourseCohort::getStartDate, Comparator.nullsLast(Comparator.reverseOrder()));

    /** Listing order: by name ignoring case and accents, then by the exact name. */
    private static final Comparator<CourseBase> BY_NAME = Comparator
            .comparing((CourseBase courseBase) -> NameKeys.normalize(courseBase.getName()),
                    Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(CourseBase::getName);

    /** Course Base persistence access. */
    private final CourseBaseRepository courseBaseRepository;

    /** Course Cohort persistence access. */
    private final CourseCohortRepository courseCohortRepository;

    /** Institution persistence access. */
    private final InstitutionRepository institutionRepository;

    /** Authenticated user identity access. */
    private final CurrentUserProvider currentUserProvider;

    /** Maps the courses of a subject to their list items. */
    private final CourseCohortMapper courseCohortMapper;

    /**
     * Creates the service with its persistence dependencies.
     * @param courseBases persistence for Course Bases
     * @param courseCohorts persistence for Course Cohorts
     * @param institutions persistence for institutions
     * @param userProvider authenticated user identity access
     * @param cohortMapper maps the courses of a subject to their list items
     */
    public CourseBaseService(CourseBaseRepository courseBases,
                             CourseCohortRepository courseCohorts,
                             InstitutionRepository institutions,
                             CurrentUserProvider userProvider,
                             CourseCohortMapper cohortMapper) {
        this.courseBaseRepository = courseBases;
        this.courseCohortRepository = courseCohorts;
        this.institutionRepository = institutions;
        this.currentUserProvider = userProvider;
        this.courseCohortMapper = cohortMapper;
    }

    /**
     * Persists a new active Course Base for an active institution.
     * @param request the Course Base data
     * @return the persisted Course Base
     */
    @Transactional
    public CourseBaseResponseDto create(CreateCourseBaseRequestDto request) {
        requireName(request.getName());

        Institution institution = institutionRepository.findByIdAndActiveTrue(request.getInstitutionId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "institution must exist and be active"));
        String name = request.getName().trim();
        String shortName = trimToNull(request.getShortName());
        ensureUnique(institution.getId(), name, shortName, null);
        UUID userId = currentUserProvider.getUserId();

        CourseBase courseBase = courseBaseRepository.save(new CourseBase(institution, shortName, name,
                trimToNull(request.getShortDescription()), trimToNull(request.getLongDescription()), userId,
                OrganizationScope.forCreation()));
        return toResponse(courseBase);
    }

    /**
     * Replaces the names and descriptions of an active Course Base. Blank
     * optional fields are cleared.
     * @param id Course Base identifier
     * @param request the new Course Base data
     * @return the updated Course Base
     */
    @Transactional
    public CourseBaseResponseDto update(UUID id, UpdateCourseBaseRequestDto request) {
        requireName(request.getName());

        CourseBase courseBase = courseBaseRepository.findByIdAndActiveTrue(id).orElseThrow(this::notFound);
        OrganizationScope.requireVisible(courseBase.getOrganizationId());
        String name = request.getName().trim();
        String shortName = trimToNull(request.getShortName());
        ensureUnique(courseBase.getInstitution().getId(), name, shortName, courseBase.getId());

        courseBase.update(shortName, name, trimToNull(request.getShortDescription()),
                trimToNull(request.getLongDescription()), currentUserProvider.getUserId());
        return toResponse(courseBase);
    }

    /**
     * Finds a Course Base by its identifier.
     * @param id Course Base identifier
     * @return the Course Base, or null when it does not exist
     */
    @Transactional(readOnly = true)
    public CourseBaseResponseDto findById(UUID id) {
        return courseBaseRepository.findByIdAndActiveTrue(id)
                .filter(base -> visible(base.getOrganizationId()))
                .map(this::toResponse).orElse(null);
    }

    /**
     * Gets an active Course Base by its identifier.
     * @param id Course Base identifier
     * @return the active Course Base
     */
    @Transactional(readOnly = true)
    public CourseBaseResponseDto getById(UUID id) {
        CourseBaseResponseDto courseBase = findById(id);
        if (courseBase == null) {
            throw notFound();
        }
        return courseBase;
    }

    /**
     * Lists the Course Bases of an active institution ordered by name.
     * @param institutionId institution identifier
     * @param includeInactive whether inactive Course Bases are listed too
     * @return Course Bases for the institution
     */
    @Transactional(readOnly = true)
    public List<CourseBaseResponseDto> findAllByInstitutionId(UUID institutionId, boolean includeInactive) {
        return findEntitiesByInstitutionId(institutionId, includeInactive).stream()
                .map(this::toResponse)
                .toList();
    }

    private List<CourseBase> findEntitiesByInstitutionId(UUID institutionId, boolean includeInactive) {
        institutionRepository.findByIdAndActiveTrue(institutionId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Institution not found"));
        List<CourseBase> courseBases = includeInactive
                ? courseBaseRepository.findAllByInstitutionId(institutionId)
                : courseBaseRepository.findAllByInstitutionIdAndActiveTrue(institutionId);
        return courseBases.stream()
                .filter(base -> visible(base.getOrganizationId()))
                .sorted(BY_NAME)
                .toList();
    }

    /**
     * Lists the Course Bases of an active institution ordered by name with pagination.
     * @param institutionId institution identifier
     * @param includeInactive whether inactive Course Bases are listed too
     * @param pageable pagination parameters
     * @return paginated Course Bases for the institution
     */
    @Transactional(readOnly = true)
    public CourseBasePageResponseDto findAllByInstitutionId(
            UUID institutionId, boolean includeInactive, Pageable pageable) {
        List<CourseBase> all = findEntitiesByInstitutionId(institutionId, includeInactive);
        int totalElements = all.size();
        int pageSize = pageable.getPageSize();
        int pageNumber = pageable.getPageNumber();
        int totalPages = InMemoryPagination.calculateTotalPages(totalElements, pageSize);

        List<CourseBase> paged = InMemoryPagination.slice(all, pageable);
        List<CourseBaseResponseDto> content = paged.stream().map(this::toResponse).toList();

        return new CourseBasePageResponseDto()
                .content(content)
                .page(pageNumber)
                .size(pageSize)
                .totalElements((long) totalElements)
                .totalPages(totalPages);
    }

    /**
     * Lists the courses of a Course Base, active or not, that were not
     * removed: active first, then drafts and archived ones, the newest first
     * within each status.
     * @param id Course Base identifier
     * @return the courses of the Course Base
     */
    @Transactional(readOnly = true)
    public List<CourseCohortItemResponseDto> findCohorts(UUID id) {
        CourseBase courseBase = courseBaseRepository.findById(id).orElseThrow(this::notFound);
        OrganizationScope.requireVisible(courseBase.getOrganizationId());
        return courseCohortRepository.findAllByCourseBaseIdAndActiveTrue(id).stream()
                .sorted(COHORT_ORDER)
                .map(this::toCourseItem)
                .toList();
    }

    /**
     * The course as listed inside its subject: the selector item plus the
     * settings with wire keys, which carry the display name.
     * @param cohort a course of the subject
     * @return its list item
     */
    private CourseCohortItemResponseDto toCourseItem(CourseCohort cohort) {
        CourseCohortItemResponseDto item = courseCohortMapper.mapCohortToItemDto(cohort);
        return cohort.getSettings() == null ? item
                : item.settings(WireKeys.toWire(WireKeys.toDocument(cohort.getSettings())));
    }

    /**
     * Ensures a Course Base is inactive. An active one is rejected while it
     * has associated active cohorts.
     * @param id Course Base identifier
     */
    @Transactional
    public void delete(UUID id) {
        CourseBase courseBase = courseBaseRepository.findById(id).orElseThrow(this::notFound);
        OrganizationScope.requireVisible(courseBase.getOrganizationId());
        if (!courseBase.isActive()) {
            return;
        }
        if (courseCohortRepository.existsByCourseBaseIdAndActiveTrue(id)) {
            throw new CourseBaseConflictException(CourseErrorCodeDto.COURSE_BASE_HAS_COHORTS,
                    "The Course Base has associated cohorts");
        }
        courseBase.deactivate(currentUserProvider.getUserId());
    }

    /**
     * Ensures a Course Base is active.
     * @param id Course Base identifier
     */
    @Transactional
    public void activate(UUID id) {
        CourseBase courseBase = courseBaseRepository.findById(id).orElseThrow(this::notFound);
        OrganizationScope.requireVisible(courseBase.getOrganizationId());
        if (!courseBase.isActive()) {
            ensureUnique(courseBase.getInstitution().getId(), courseBase.getName(),
                    courseBase.getShortName(), courseBase.getId());
            courseBase.activate(currentUserProvider.getUserId());
        }
    }

    /**
     * Rejects with 409 a name or short name already used by another active
     * Course Base of the institution, compared through {@link NameKeys}.
     * @param institutionId institution identifier
     * @param name Course Base name
     * @param shortName Course Base short name, not checked when null
     * @param excludedId Course Base left out of the comparison, or null
     */
    private void ensureUnique(UUID institutionId, String name, String shortName, UUID excludedId) {
        String nameKey = NameKeys.normalize(name);
        String shortNameKey = NameKeys.normalize(shortName);
        List<CourseBase> others = courseBaseRepository.findAllByInstitutionIdAndActiveTrue(institutionId)
                .stream()
                .filter(other -> visible(other.getOrganizationId()))
                .filter(other -> excludedId == null || !excludedId.equals(other.getId()))
                .toList();
        if (nameKey != null
                && others.stream().anyMatch(other -> nameKey.equals(NameKeys.normalize(other.getName())))) {
            throw new NameConflictException(NameConflictException.Code.COURSE_BASE_NAME_TAKEN,
                    "An active Course Base with this name already exists in the institution");
        }
        if (shortNameKey != null
                && others.stream().anyMatch(other -> shortNameKey.equals(NameKeys.normalize(other.getShortName())))) {
            throw new NameConflictException(NameConflictException.Code.COURSE_BASE_SHORT_NAME_TAKEN,
                    "An active Course Base with this short name already exists in the institution");
        }
    }

    private static void requireName(String name) {
        if (!StringUtils.hasText(name)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name must not be blank");
        }
    }

    private static String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private CourseBaseResponseDto toResponse(CourseBase courseBase) {
        return new CourseBaseResponseDto()
                .id(courseBase.getId())
                .institutionId(courseBase.getInstitution().getId())
                .shortName(courseBase.getShortName())
                .name(courseBase.getName())
                .shortDescription(courseBase.getShortDescription())
                .longDescription(courseBase.getLongDescription())
                .active(courseBase.isActive())
                .createdAt(courseBase.getCreatedDatetime().atOffset(ZoneOffset.UTC));
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Course Base not found");
    }

    private boolean visible(UUID resourceOrganizationId) {
        UUID requestOrganizationId = OrganizationScope.current();
        return requestOrganizationId == null || requestOrganizationId.equals(resourceOrganizationId);
    }
}
