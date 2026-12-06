package ar.edu.utn.frc.tup.p4.community.controllers;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class PingControllerTest {

    @Test
    void pingDeclaresTheServiceUp() {
        Map<String, String> body = new PingController().ping();

        assertThat(body).containsEntry("service", "community-service")
                        .containsEntry("status", "UP");
    }
}
