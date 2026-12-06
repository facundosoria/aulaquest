package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.configs.filters.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.OrganizationContextMissingException;
import ar.edu.utn.frc.tup.p4.exceptions.OrganizationMismatchException;
import ar.edu.utn.frc.tup.p4.exceptions.OrganizationRequiredException;
import lombok.NoArgsConstructor;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.util.UUID;

/**
 * Resolves the {@link CallerOrganization} parameter, which marks a tenant
 * route, from the gateway header {@link IdentityHeaders#ORGANIZATION_ID}. It
 * never looks at the body or the path, and it has no default.
 *
 * <p>Reception rule (organization contract V4, section 2): the header is the
 * only source. The {@code organization_id} query parameter is only compared:
 * absent passes, equal passes, a different one is
 * {@link OrganizationMismatchException} ({@code 403 organization-mismatch})
 * and a malformed one is {@link InvalidRequestException} ({@code 400}). A
 * missing, blank or malformed header is
 * {@link OrganizationRequiredException} ({@code 403 organization-required})
 * for a service, and {@link OrganizationContextMissingException} (the
 * unknown-route {@code 404}) for a person, whose organization is the one of
 * their token that the Gateway wrote in the header.</p>
 */
@NoArgsConstructor
public class CallerOrganizationResolver implements HandlerMethodArgumentResolver {

    /**
     * Name of the query parameter that is only compared with the header.
     */
    public static final String ORGANIZATION_QUERY = "organization_id";

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(CallerOrganization.class)
                && UUID.class.equals(parameter.getParameterType());
    }

    /**
     * {@inheritDoc}
     *
     * @throws OrganizationContextMissingException when a person has no valid header
     * @throws OrganizationRequiredException when a service has no valid header
     * @throws OrganizationMismatchException when the query differs from the header
     * @throws InvalidRequestException when the query is not a UUID
     */
    @Override
    @SuppressWarnings("PMD.PreserveStackTrace") // a service caller without organization is its own 400
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        UUID organization;
        try {
            organization = parse(webRequest.getHeader(IdentityHeaders.ORGANIZATION_ID));
        } catch (OrganizationContextMissingException ex) {
            if (GatewayIdentityFilter.PRINCIPAL_TYPE_SERVICE
                    .equals(webRequest.getHeader(IdentityHeaders.PRINCIPAL_TYPE))) {
                throw new OrganizationRequiredException();
            }
            throw ex;
        }
        compareQuery(organization, webRequest.getParameterValues(ORGANIZATION_QUERY));
        return organization;
    }

    /**
     * Compares the query parameter, when present, with the header.
     *
     * @param organization organization of the header
     * @param queryValues values of {@code organization_id} in the query, may be null
     * @throws OrganizationMismatchException when a value differs
     * @throws InvalidRequestException when a value is not a UUID
     */
    static void compareQuery(UUID organization, String... queryValues) {
        if (queryValues == null) {
            return;
        }
        for (String raw : queryValues) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            UUID queried;
            try {
                queried = UUID.fromString(raw.trim());
                // fromString accepts short groups: require the canonical form, as the header does
                if (!queried.toString().equalsIgnoreCase(raw.trim())) {
                    throw new IllegalArgumentException("not canonical");
                }
            } catch (IllegalArgumentException ex) {
                throw new InvalidRequestException(ORGANIZATION_QUERY, "organization_id debe ser un UUID.",
                        MarketErrorCode.VALIDATION_INVALID_FORMAT, null, ex);
            }
            if (!queried.equals(organization)) {
                throw new OrganizationMismatchException();
            }
        }
    }

    /**
     * Parses the raw header value.
     *
     * @param header raw {@code X-Organization-Id} value, may be null
     * @return the organization of the caller
     * @throws OrganizationContextMissingException when absent or malformed
     */
    static UUID parse(String header) {
        if (header == null || header.isBlank()) {
            throw new OrganizationContextMissingException();
        }
        String value = header.trim();
        try {
            UUID parsed = UUID.fromString(value);
            // fromString accepts short groups: require the canonical form
            if (!parsed.toString().equalsIgnoreCase(value)) {
                throw new OrganizationContextMissingException();
            }
            return parsed;
        } catch (IllegalArgumentException ex) {
            throw new OrganizationContextMissingException(ex);
        }
    }
}
