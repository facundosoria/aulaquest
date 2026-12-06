package com.utn.socialnotifications.chat.support;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.charset.StandardCharsets;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.web.servlet.setup.StandaloneMockMvcBuilder;

/**
 * Standalone MockMvc using the same snake_case naming strategy as the application.
 */
public final class WireMockMvc {

    private WireMockMvc() {
    }

    /**
     * Builds a standalone MockMvc whose JSON uses snake_case.
     *
     * @param controllers controllers under test.
     * @return builder still open for advice and filters.
     */
    public static StandaloneMockMvcBuilder standalone(final Object... controllers) {
        return MockMvcBuilders.standaloneSetup(controllers)
                .setMessageConverters(
                        new StringHttpMessageConverter(StandardCharsets.UTF_8),
                        new MappingJackson2HttpMessageConverter(Jackson2ObjectMapperBuilder.json()
                                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                                .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                                .build()));
    }
}
