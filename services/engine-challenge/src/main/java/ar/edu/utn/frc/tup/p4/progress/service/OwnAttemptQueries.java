package ar.edu.utn.frc.tup.p4.progress.service;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.StudentAttemptPageResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.StudentAttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Pages a student's own attempts across courses and challenges. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class OwnAttemptQueries {
    /** Own-history page query. */
    private final AttemptRepository attemptRepository;
    /** Challenge types of the listed attempts. */
    private final ChallengeRepository challengeRepository;
    /** Pinned versions that give each attempt its historical title. */
    private final ChallengeVersionRepository challengeVersionRepository;
    /** Shared history items with visibility and penalty rules. */
    private final ProgressQueries progressQueries;

    /** Reads a bounded page of the student's own attempts across all challenge contexts.
     * @param requesterId authenticated student, never supplied by a query parameter
     * @param roles authenticated roles
     * @param organizationId the student's organization
     * @param status optional lifecycle filter
     * @param type optional challenge type filter
     * @param search title fragment
     * @param pageable requested page
     * @return history using pinned titles and existing result visibility rules
     */
    @Transactional(readOnly = true)
    public StudentAttemptPageResponse getOwnAttempts(
            UUID requesterId, Collection<String> roles, UUID organizationId, AttemptStatus status,
            ChallengeType type, String search, Pageable pageable) {
        String escapedSearch = search == null ? "" : search.strip().toLowerCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_");
        Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        Page<AttemptEntity> page = attemptRepository.findOwnHistory(
                requesterId, organizationId, status, type, escapedSearch, ordered);
        List<AttemptEntity> attempts = page.getContent();
        Map<UUID, ChallengeEntity> challenges = challengeRepository.findAllById(
                attempts.stream().map(AttemptEntity::getChallengeId).distinct().toList())
                .stream().collect(Collectors.toMap(ChallengeEntity::getId, Function.identity()));
        Map<UUID, ChallengeVersionEntity> versions = challengeVersionRepository.findAllById(
                attempts.stream().map(AttemptEntity::getChallengeVersionId)
                        .filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(ChallengeVersionEntity::getId, Function.identity()));
        // This is an owner view: a loose permission never bypasses student result visibility.
        Collection<String> ownerRoles = roles != null && roles.contains("ROLE_STUDENT")
                ? roles : List.of("ROLE_STUDENT");
        List<AttemptDetailResponse> details = progressQueries.historyDetails(attempts, ownerRoles,
                attempt -> challenges.containsKey(attempt.getChallengeId())
                        && challenges.get(attempt.getChallengeId()).getType() == ChallengeType.PRACTICAL);
        Map<UUID, AttemptDetailResponse> byAttempt = details.stream()
                .collect(Collectors.toMap(AttemptDetailResponse::attemptId, Function.identity()));
        List<StudentAttemptResponse> content = attempts.stream().map(attempt -> {
            ChallengeEntity challenge = challenges.get(attempt.getChallengeId());
            ChallengeVersionEntity version = versions.get(attempt.getChallengeVersionId());
            return new StudentAttemptResponse(attempt.getChallengeId(), attempt.getCourseId(),
                    version == null ? null : version.getTitle(),
                    challenge == null ? null : challenge.getType(), byAttempt.get(attempt.getId()));
        }).toList();
        return new StudentAttemptPageResponse(content, page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
