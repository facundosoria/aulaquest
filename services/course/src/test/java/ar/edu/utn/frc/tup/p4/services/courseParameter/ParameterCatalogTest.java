package ar.edu.utn.frc.tup.p4.services.courseParameter;

import ar.edu.utn.frc.tup.p4.events.DeclaredParameter;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pins the catalog version whenever its complete declaration changes. */
class ParameterCatalogTest {

    private final ParameterCatalog catalog = new ParameterCatalog();
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void catalogVersionCatalogChangedVersionMustIncrease() throws IOException {
        Snapshot snapshot = mapper.readValue(getClass().getResourceAsStream("/parameter-catalog.snapshot.json"),
                Snapshot.class);
        List<DeclaredParameter> current = catalog.toDeclaredParameters();

        if (current.equals(snapshot.parameters())) {
            assertEquals(snapshot.catalogVersion(), ParameterCatalog.CATALOG_VERSION);
        } else {
            assertTrue(ParameterCatalog.CATALOG_VERSION > snapshot.catalogVersion(),
                    "El catálogo cambió: subí CATALOG_VERSION y actualizá el snapshot.");
        }
    }

    private record Snapshot(@JsonProperty("catalog_version") int catalogVersion,
                            List<DeclaredParameter> parameters) {
    }
}
