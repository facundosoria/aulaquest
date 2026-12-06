package ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.impl;

import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationClient;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationClient.RunsPage;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationService;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Implementation of {@link LlmCalibrationService} that delegates to the LLM
 * service client. It has no rules of its own: the profile and the runs belong
 * to T07.
 */
@Service
@RequiredArgsConstructor
public class LlmCalibrationServiceImpl implements LlmCalibrationService {

    /** Runs per page when the caller sends no size. */
    private static final int DEFAULT_PAGE_SIZE = 10;

    /** Outbound client to the institutional calibration endpoints of T07. */
    private final LlmCalibrationClient client;

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<Map<String, Object>> getInstitutionalProfile() {
        return client.findInstitutionalProfile();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public PageDto<Map<String, Object>> getRuns(PageQueryDto query) {
        int page = query.resolvedPage();
        int size = query.resolvedSize(DEFAULT_PAGE_SIZE);
        RunsPage runs = client.findRunsPage(size, (long) page * size);
        return PageDto.of(runs.items(), page, size, runs.total());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Map<String, Object> startRun(String idempotencyKey) {
        return client.startRun(idempotencyKey);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Map<String, Object> getRun(UUID runId) {
        return client.findRun(runId);
    }
}
