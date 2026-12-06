package ar.edu.utn.frc.tup.p4.sql.application;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.inline.application.InlineKeyReadiness;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlAnswerKey;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Executable readiness is certified remotely; only complete results are cached. */
@Component
public final class SqlKeyReadiness implements InlineKeyReadiness {
    /** Bound for content-addressed certifications. */
    private static final int MAX_REMEMBERED = 128;
    /** Remote certification port. */
    private final SqlExecutionPort executor;
    /** Complete certifications only, never infrastructure failures. */
    private final Map<CertificationKey, List<String>> remembered = new ConcurrentHashMap<>();

    /** @param remote remote-only SQL port */
    public SqlKeyReadiness(SqlExecutionPort remote) {
        executor = remote;
    }

    @Override
    public boolean appliesTo(ChallengeType type) {
        return type == ChallengeType.SQL_QUERY;
    }

    @Override
    public List<String> problems(AnswerKey key) {
        return problems(key, null);
    }

    @Override
    public List<String> problems(AnswerKey key, UUID organizationId) {
        CertificationKey cacheKey = new CertificationKey(organizationId, key.sql());
        List<String> cached = remembered.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        List<String> checked = List.copyOf(executor.certify(key.sql(), organizationId));
        if (remembered.size() >= MAX_REMEMBERED) {
            remembered.clear();
        }
        remembered.put(cacheKey, checked);
        return checked;
    }

    private record CertificationKey(UUID organizationId, SqlAnswerKey answerKey) {
    }
}
