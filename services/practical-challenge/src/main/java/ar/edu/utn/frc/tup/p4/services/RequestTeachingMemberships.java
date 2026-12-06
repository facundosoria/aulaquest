package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;

import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Asks the course source for a teaching membership once per HTTP request.
 * The answers live in the request attributes, so nothing outlives the request.
 * Outside a request every call goes to the source, and failures are never kept.
 */
@Component
public class RequestTeachingMemberships {

    /** Request attribute that holds the answers of the current request. */
    private static final String MEMO_ATTRIBUTE = RequestTeachingMemberships.class.getName() + ".memo";

    /** Authoritative course source of teaching assignments. */
    private final TeachingMembershipPort membershipPort;

    /**
     * Creates the memoizing view over the course source.
     * @param courseSource the authoritative course source
     */
    public RequestTeachingMemberships(TeachingMembershipPort courseSource) {
        this.membershipPort = courseSource;
    }

    /**
     * Confirms the teaching membership of a user in a cohort, reusing the answer
     * of the current request when there is one.
     * @param courseCohortId the cohort to confirm
     * @param userId the user to confirm
     * @return the confirmed membership, or empty when the source denies it
     */
    public Optional<TeachingMembership> teachingMembershipOf(String courseCohortId, String userId) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return membershipPort.teachingMembershipOf(courseCohortId, userId);
        }
        Memo memo = memoOf(attributes);
        return memo.answers.computeIfAbsent(new Key(courseCohortId, userId),
                key -> membershipPort.teachingMembershipOf(key.courseCohortId(), key.userId()));
    }

    private static Memo memoOf(RequestAttributes attributes) {
        Object existing = attributes.getAttribute(MEMO_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        if (existing instanceof Memo memo) {
            return memo;
        }
        Memo created = new Memo();
        attributes.setAttribute(MEMO_ATTRIBUTE, created, RequestAttributes.SCOPE_REQUEST);
        return created;
    }

    /**
     * The question the memo answers: one user in one cohort.
     * @param courseCohortId the cohort asked about
     * @param userId the user asked about
     */
    private record Key(String courseCohortId, String userId) {
    }

    /** The answers of one request, keyed by the question asked. */
    private static final class Memo {

        /** Answers already obtained during the request. */
        private final Map<Key, Optional<TeachingMembership>> answers = new HashMap<>();
    }
}
