package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Builds the challenge list query with only the clauses the filter asks for.
 * Query text never carries user input: values travel as bound parameters.
 */
class ChallengeListQueriesImpl implements ChallengeListQueries {

    /** Escape character of the search pattern; it is neither a letter nor a wildcard. */
    private static final char ESCAPE = '!';
    /** Initial capacity of the query text. */
    private static final int QUERY_CAPACITY = 1024;
    /** Search condition over title and description. */
    private static final String SEARCH_CLAUSE = " AND (LOWER(v.title) LIKE :pattern ESCAPE '" + ESCAPE + "'"
            + " OR LOWER(COALESCE(v.description, '')) LIKE :pattern ESCAPE '" + ESCAPE + "')";

    /** Challenges with their current version. */
    private static final String BASE = """
            FROM ChallengeEntity c, ChallengeVersionEntity v
            WHERE v.challengeId = c.id
              AND v.versionNumber = c.currentVersion
              AND c.currentVersion IS NOT NULL
            """;

    /** Runs the query built for each request. */
    private final EntityManager entityManager;

    /**
     * Creates the fragment.
     *
     * @param manager entity manager that runs the list query
     */
    ChallengeListQueriesImpl(EntityManager manager) {
        this.entityManager = manager;
    }

    @Override
    public Page<ChallengeListing> findForList(ChallengeListFilter filter, Pageable pageable) {
        StringBuilder from = new StringBuilder(QUERY_CAPACITY).append(BASE);
        Map<String, Object> parameters = new LinkedHashMap<>();
        if (!filter.includeArchived()) {
            from.append(" AND c.archivedAt IS NULL");
        }
        equalTo(from, parameters, "c.organizationId", "organizationId", filter.organizationId());
        equalTo(from, parameters, "c.authorId", "authorId", filter.authorId());
        equalTo(from, parameters, "c.courseCohortId", "courseCohortId", filter.courseCohortId());
        equalTo(from, parameters, "c.status", "status", filter.status());
        equalTo(from, parameters, "c.type", "type", filter.type());
        equalTo(from, parameters, "v.difficulty", "difficulty", filter.difficulty());
        if (filter.mandatoryOnly()) {
            from.append(" AND v.mandatory = TRUE");
        }
        if (Boolean.TRUE.equals(filter.hasContent())) {
            from.append(" AND v.contentReference IS NOT NULL AND v.contentReference <> ''");
        } else if (Boolean.FALSE.equals(filter.hasContent())) {
            from.append(" AND (v.contentReference IS NULL OR v.contentReference = '')");
        }
        if (filter.search() != null) {
            from.append(SEARCH_CLAUSE);
            parameters.put("pattern", pattern(filter.search()));
        }
        TypedQuery<ChallengeListing> select = entityManager.createQuery(
                "SELECT new " + ChallengeListing.class.getName() + "(c, v) " + from
                        + " ORDER BY c.createdAt DESC, c.id DESC", ChallengeListing.class);
        TypedQuery<Long> count = entityManager.createQuery("SELECT COUNT(c) " + from, Long.class);
        parameters.forEach((name, value) -> {
            select.setParameter(name, value);
            count.setParameter(name, value);
        });
        select.setFirstResult((int) pageable.getOffset());
        select.setMaxResults(pageable.getPageSize());
        return PageableExecutionUtils.getPage(select.getResultList(), pageable, count::getSingleResult);
    }

    private static void equalTo(StringBuilder from, Map<String, Object> parameters, String field, String name,
            Object value) {
        if (value != null) {
            from.append(" AND ").append(field).append(" = :").append(name);
            parameters.put(name, value);
        }
    }

    private static String pattern(String search) {
        String escape = String.valueOf(ESCAPE);
        String escaped = search.toLowerCase(Locale.ROOT)
                .replace(escape, escape.repeat(2))
                .replace("%", escape + "%")
                .replace("_", escape + "_");
        return "%" + escaped + "%";
    }
}
