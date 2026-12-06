package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.external.UserRosterByIdDto;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository.MissingStudentNumber;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Completes the legajo of the enrollments that have none. Students invited with an
 * email-only roster typed it in Users, which now returns it from the lookup by id.
 * Only empty legajos are written, so running it again is harmless.
 */
@Service
public class StudentNumberBackfillService {

    /** Enrollments read per page, one Users lookup per organization of the page. */
    static final int PAGE_SIZE = 200;

    /** Below every identifier, so the first page starts at the beginning. */
    private static final UUID BEFORE_FIRST = new UUID(0L, 0L);

    /** Records each pass and the lookups that failed. */
    private static final Logger LOG = LoggerFactory.getLogger(StudentNumberBackfillService.class);

    /** Enrollment persistence access. */
    private final EnrollmentRepository enrollments;

    /** Reads the legajo of each account from Users. */
    private final UsersProfileClient users;

    /**
     * Creates the service.
     * @param enrollmentRepository Enrollment persistence access
     * @param usersProfileClient reads the legajo of each account from Users
     */
    public StudentNumberBackfillService(EnrollmentRepository enrollmentRepository,
                                        UsersProfileClient usersProfileClient) {
        this.enrollments = enrollmentRepository;
        this.users = usersProfileClient;
    }

    /**
     * Walks the active enrollments without legajo once and stores the one Users knows.
     * @return how many enrollments got their legajo
     */
    public int backfill() {
        UUID after = BEFORE_FIRST;
        int filled = 0;
        while (true) {
            List<MissingStudentNumber> page =
                    enrollments.findMissingStudentNumber(after, PageRequest.of(0, PAGE_SIZE));
            filled += fill(page);
            if (page.size() < PAGE_SIZE) {
                LOG.info("Legajo backfill finished: {} enrollments completed", filled);
                return filled;
            }
            after = page.get(page.size() - 1).getId();
        }
    }

    private int fill(List<MissingStudentNumber> page) {
        long withoutOrganization = page.stream().filter(row -> row.getOrganizationId() == null).count();
        if (withoutOrganization > 0) {
            LOG.warn("Skipping {} enrollments without organization in the legajo backfill",
                    withoutOrganization);
        }
        Map<UUID, List<MissingStudentNumber>> byOrganization = page.stream()
                .filter(row -> row.getOrganizationId() != null)
                .collect(Collectors.groupingBy(MissingStudentNumber::getOrganizationId,
                        LinkedHashMap::new, Collectors.toList()));
        int filled = 0;
        for (Map.Entry<UUID, List<MissingStudentNumber>> group : byOrganization.entrySet()) {
            Map<UUID, String> legajos = legajos(group.getValue(), group.getKey());
            for (MissingStudentNumber row : group.getValue()) {
                String legajo = legajos.get(row.getStudentId());
                if (legajo != null) {
                    filled += enrollments.fillMissingStudentNumber(row.getId(), legajo);
                }
            }
        }
        return filled;
    }

    // A failed lookup leaves the rows of that organization for the next pass.
    private Map<UUID, String> legajos(List<MissingStudentNumber> rows, UUID organizationId) {
        List<UUID> studentIds = rows.stream().map(MissingStudentNumber::getStudentId)
                .filter(Objects::nonNull).distinct().toList();
        Map<UUID, String> legajos = new HashMap<>();
        try {
            for (UserRosterByIdDto account : users.fetchRosterByIds(studentIds, organizationId)) {
                String legajo = account.found() ? Enrollment.acceptedStudentNumber(account.legajo()) : null;
                if (legajo != null) {
                    legajos.put(account.userId(), legajo);
                }
            }
        } catch (RuntimeException failure) {
            LOG.warn("Could not read the legajos of organization {}: {}", organizationId, failure.getMessage());
        }
        return legajos;
    }
}
