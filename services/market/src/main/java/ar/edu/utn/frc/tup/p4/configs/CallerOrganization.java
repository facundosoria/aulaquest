package ar.edu.utn.frc.tup.p4.configs;

import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a controller parameter of type {@link java.util.UUID} that receives the
 * organization of the caller, taken only from the gateway header
 * {@link IdentityHeaders#ORGANIZATION_ID} by {@link CallerOrganizationResolver}.
 * A request without a valid header never reaches the method: it is answered
 * with the same 404 as an unknown route, and no organization is assumed.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.PARAMETER)
@Parameter(name = IdentityHeaders.ORGANIZATION_ID, in = ParameterIn.HEADER, required = true,
        description = "Organizacion del solicitante, inyectada por el API Gateway",
        schema = @Schema(type = "string", format = "uuid"),
        example = "2f9d1c6e-5a1b-4f6e-9a1d-7c3b8e2a4d10")
public @interface CallerOrganization {
}
