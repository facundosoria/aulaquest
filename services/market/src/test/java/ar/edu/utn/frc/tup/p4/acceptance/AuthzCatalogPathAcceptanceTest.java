package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * With {@code authz.catalog-path} set (the mount of {@code permissions.json} is still open: question 11), the
 * application starts only if every {@code @RequirePermission} code is declared in the catalogue. The file here
 * holds the 22 codes of the plan and the new routes; the starter's own validator is also shown refusing a code that is not in it.
 */
@SpringBootTest
@DisplayName("authz.catalog-path: every annotated code must be in the catalogue")
class AuthzCatalogPathAcceptanceTest {

    private static final Path CATALOGUE = writeCatalogue(MarketPermissions.ALL.stream()
            .map(code -> "{\"code\": \"" + code + "\", \"scope\": \"organization\"}")
            .collect(Collectors.joining(",\n  ")));

    @Autowired private AuthzProperties properties;

    @DynamicPropertySource
    static void catalogue(DynamicPropertyRegistry registry) {
        registry.add("authz.catalog-path", CATALOGUE::toString);
    }

    @Test
    @DisplayName("The application starts with the 22 codes in the catalogue and every route annotation accepted")
    void startsWithTheCatalogueOfThePlan() {
        assertThat(properties.getCatalogPath()).isEqualTo(CATALOGUE.toString());
    }

    @Test
    @DisplayName("A code missing from the catalogue stops the startup and names the code")
    void aCodeOutsideTheCatalogueStopsTheStartup() {
        Path withoutOffers = writeCatalogue("{\"code\": \"" + MarketPermissions.STORE_READ + "\"}");

        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(AuthzAutoConfiguration.class))
                .withUserConfiguration(InventedCode.class)
                .withPropertyValues("authz.catalog-path=" + withoutOffers)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("market.invented.read");
                });
    }

    private static Path writeCatalogue(String entries) {
        try {
            Path file = Files.createTempFile("permissions", ".json");
            file.toFile().deleteOnExit();
            Files.writeString(file, "{\"permissions\": [\n  " + entries + "\n]}", StandardCharsets.UTF_8);
            return file;
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** A bean that asks for a code nobody declared. */
    public static class InventedCode {
        @RequirePermission("market.invented.read")
        public String read() {
            return "x";
        }
    }
}
