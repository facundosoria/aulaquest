package com.utn.socialnotifications.bienestar.service;

import com.utn.socialnotifications.bienestar.model.WellbeingConfig;
import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.repository.WellbeingConfigRepository;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * Reads the editable wellbeing parameters.
 *
 * <p>The calculation stamps the version it used, so an edit never rewrites the past: every stored
 * result keeps pointing at the parameters that produced it.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public final class WellbeingConfigService {

    /** Configuration storage. */
    private final WellbeingConfigRepository repository;

    /**
     * Creates the service.
     *
     * @param configRepository configuration storage.
     */
    public WellbeingConfigService(final WellbeingConfigRepository configRepository) {
        this.repository = Objects.requireNonNull(configRepository, "configRepository must not be null");
    }

    /**
     * Reads the current parameters.
     *
     * @return immutable snapshot of the configuration.
     * @throws IllegalStateException when the seed row is missing.
     */
    public WellbeingParams currentParams() {
        final WellbeingConfig config = repository.findById(WellbeingConfig.SINGLE_ROW_ID)
                .orElseThrow(() -> new IllegalStateException(
                        "wellbeing_config row is missing; V49 seeds it and the service cannot calculate without it"));
        return WellbeingParams.from(config);
    }
}
