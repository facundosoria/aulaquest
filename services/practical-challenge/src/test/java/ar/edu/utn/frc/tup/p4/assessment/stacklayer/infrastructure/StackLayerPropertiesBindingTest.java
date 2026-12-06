package ar.edu.utn.frc.tup.p4.assessment.stacklayer.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/** Binds the stack-layer settings the way Spring does at startup. */
class StackLayerPropertiesBindingTest {

    private static final String PREFIX = "app.assessment.stack-layer";

    @Test
    @DisplayName("binds the root and falls back to the documented size limits")
    void bindsWithDefaults() {
        StackLayerProperties bound = bind(Map.of(PREFIX + ".root", "/stack-layer"));

        assertThat(bound.root()).isEqualTo("/stack-layer");
        assertThat(bound.maxBytes()).isEqualTo(2147483648L);
        assertThat(bound.maxBlobBytes()).isEqualTo(1073741824L);
        assertThat(bound.isEnabled()).isTrue();
    }

    @Test
    @DisplayName("binds explicit size limits")
    void bindsExplicitLimits() {
        StackLayerProperties bound = bind(Map.of(PREFIX + ".root", "/v", PREFIX + ".max-bytes", "10",
                PREFIX + ".max-blob-bytes", "20"));

        assertThat(bound.maxBytes()).isEqualTo(10L);
        assertThat(bound.maxBlobBytes()).isEqualTo(20L);
    }

    private static StackLayerProperties bind(Map<String, String> source) {
        return new Binder(new MapConfigurationPropertySource(source))
                .bind(PREFIX, StackLayerProperties.class).get();
    }
}
