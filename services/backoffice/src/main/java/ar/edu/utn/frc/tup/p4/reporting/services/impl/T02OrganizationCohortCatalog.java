package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.configs.t02.T02ClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.T02CourseCohortDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.T02OrganizationCohortPageDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Paginates an organization's non-deleted cohorts from course-service (T02).
 * Fails closed with 503 on any page failure or cross-organization mismatch.
 */
@Slf4j
@RequiredArgsConstructor
final class T02OrganizationCohortCatalog {

    /** Query parameter naming the requested zero-based page index. */
    private static final String PAGE_PARAM = "page";

    /** Query parameter naming the requested page size. */
    private static final String SIZE_PARAM = "size";

    /** Zero-based index of the initial catalog page. */
    private static final int FIRST_PAGE = 0;

    /** HTTP client for course-service; each call attaches its own token. */
    private final RestClient courses;

    /** Provider of per-organization service tokens. */
    private final ServiceTokenProvider tokens;

    /** Audience, scope and endpoint path for T02 catalog calls. */
    private final T02ClientProperties properties;

    /**
     * Reads every catalog page for the organization in stable order.
     * @param organizationId target organization identifier
     * @return distinct cohorts belonging to the organization
     */
    List<T02CourseCohortDto> listOrganizationCohorts(final UUID organizationId) {
        final Map<String, T02CourseCohortDto> cohorts = new LinkedHashMap<>();
        int pageIndex = FIRST_PAGE;
        Integer expectedTotalPages = null;
        long expectedTotalElements = T02CatalogPageValidator.EMPTY_TOTAL_ELEMENTS;
        do {
            final T02OrganizationCohortPageDto page = fetchPage(organizationId, pageIndex);
            final int totalPages = T02CatalogPageValidator.validatePageBounds(page, pageIndex, expectedTotalPages);
            final long totalElements = T02CatalogPageValidator.validateTotalElements(
                    page, expectedTotalPages != null, expectedTotalElements);
            T02CatalogPageValidator.validatePageContent(totalPages, totalElements, page.getContent());
            if (expectedTotalPages == null) {
                expectedTotalPages = totalPages;
                expectedTotalElements = totalElements;
            }
            T02CatalogPageValidator.collectPageItems(page.getContent(), organizationId, cohorts);
            pageIndex++;
        } while (pageIndex < expectedTotalPages);
        if (cohorts.size() != expectedTotalElements) {
            log.warn("Courses returned cohort count inconsistent with total_elements in the organization catalog");
            throw T02CatalogPageValidator.unavailable(null);
        }
        return new ArrayList<>(cohorts.values());
    }

    private T02OrganizationCohortPageDto fetchPage(final UUID organizationId, final int pageIndex) {
        final String scope = properties.getCohortScope();
        try {
            final String token = tokens.tokenForOrganization(properties.getAudience(), scope, organizationId);
            final T02OrganizationCohortPageDto page = courses.get()
                    .uri(builder -> builder.path(properties.getOrganizationCohortsPath())
                            .queryParam(OrganizationContext.ORGANIZATION_QUERY_PARAM, organizationId)
                            .queryParam(PAGE_PARAM, pageIndex)
                            .queryParam(SIZE_PARAM, T02CatalogPageValidator.PAGE_SIZE)
                            .build())
                    .headers(headers -> headers.setBearerAuth(token))
                    .retrieve()
                    .body(T02OrganizationCohortPageDto.class);
            if (page == null) {
                log.warn("Courses answered the organization catalog without a body: the report is not accepted");
                throw T02CatalogPageValidator.unavailable(null);
            }
            return page;
        } catch (HttpClientErrorException rejected) {
            if (rejected.getStatusCode().isSameCodeAs(HttpStatus.UNAUTHORIZED)) {
                tokens.invalidateForOrganization(properties.getAudience(), scope, organizationId);
            }
            log.warn("Courses answered {} to the organization catalog: the report is not accepted",
                    rejected.getStatusCode().value());
            throw T02CatalogPageValidator.unavailable(rejected);
        } catch (RestClientException failure) {
            log.warn("Courses is unavailable for the organization catalog: {}", failure.getClass().getSimpleName());
            throw T02CatalogPageValidator.unavailable(failure);
        } catch (ServiceTokenException noToken) {
            log.warn("No service token for the organization catalog in Courses");
            throw T02CatalogPageValidator.unavailable(noToken);
        }
    }
}
