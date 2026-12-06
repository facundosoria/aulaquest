package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.dtos.events.DeclaredParameterDto;
import ar.edu.utn.frc.tup.p4.dtos.events.ParameterCatalogDeclaredPayloadDto;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The single place that lists the dynamic parameters Mercado declares to
 * Backoffice (tpi-market#273, section 4.1). The same entries give the
 * factory value the service uses when it reads a key, so the declared
 * default and the real one cannot differ.
 *
 * <p>The list is empty for now: Mercado does not read any dynamic parameter
 * yet, and an empty snapshot is valid ("no ofrezco ninguno"). Every change to
 * the list, including a {@code PLANNED} entry turning {@code READY}, raises
 * {@link #CATALOG_VERSION} and updates
 * {@code src/test/resources/parameter-catalog.snapshot.json}.</p>
 */
@Component
@NoArgsConstructor
public class ParameterCatalog {

    /**
     * Version of the list below. Raised by hand on every change and never
     * lowered, not even when a deployment is rolled back: Backoffice ignores
     * a version lower than or equal to the last one it processed.
     */
    public static final int CATALOG_VERSION = 1;

    /**
     * Owner of the catalog in Backoffice; also the Kafka key of the event.
     */
    public static final String OWNER_MICROSERVICE = "T09_MARKET";

    /**
     * Mandatory prefix of every key Mercado declares.
     */
    public static final String KEY_PREFIX = "t09.";

    /**
     * Envelope {@code event_type} of the catalog snapshot.
     */
    public static final String EVENT_TYPE = "PARAMETER_CATALOG_DECLARED";

    /**
     * Lists the parameters Mercado declares.
     *
     * @return the declared parameters, empty while Mercado reads none
     */
    public List<DeclaredParameterDto> declaredParameters() {
        return List.of();
    }

    /**
     * Builds the full snapshot published on startup.
     *
     * @return the payload of {@code PARAMETER_CATALOG_DECLARED}
     */
    public ParameterCatalogDeclaredPayloadDto snapshot() {
        return new ParameterCatalogDeclaredPayloadDto(OWNER_MICROSERVICE, CATALOG_VERSION, declaredParameters());
    }
}
