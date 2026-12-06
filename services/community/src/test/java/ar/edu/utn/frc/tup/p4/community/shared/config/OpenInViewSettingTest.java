package ar.edu.utn.frc.tup.p4.community.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.ResourcePropertySource;

/** Open-in-view holds a connection per request; the shipped config must turn it off. */
class OpenInViewSettingTest {

    @Test
    void shippedPropertiesDisableOpenInView() throws IOException {
        final ResourcePropertySource properties = new ResourcePropertySource("classpath:application.properties");

        assertThat(properties.getProperty("spring.jpa.open-in-view")).isEqualTo("false");
    }
}
