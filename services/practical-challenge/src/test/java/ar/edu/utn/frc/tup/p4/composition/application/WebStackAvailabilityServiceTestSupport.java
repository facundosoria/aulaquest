package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;

import java.io.IOException;
import java.io.InputStream;

/** Loads the shared stack contract fixture for tests. */
final class WebStackAvailabilityServiceTestSupport {

    private WebStackAvailabilityServiceTestSupport() {
    }

    static WebStackContract contract() {
        try (InputStream in = WebStackAvailabilityServiceTestSupport.class
                .getResourceAsStream("/fullstack/web-stacks-v1.json")) {
            return WebStackContractReader.parse(in.readAllBytes());
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
