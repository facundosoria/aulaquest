package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import java.util.UUID;

/**
 * Supplies the outbound service credential for the peer call.
 *
 * <p>Credentials are delivered by the identity owner and never stored in the repository.
 * An implementation must fail closed when no valid credential is available instead of
 * sending an anonymous request.
 */
@SuppressWarnings("PMD.CommentSize")
public interface ServiceTokenProvider {

    /**
     * Value of the {@code Authorization} header, when the deployment uses one.
     * @param organizationId persisted owner of the resource being accessed
     * @return a bearer header value, or {@code null} when only the Gateway identity is used
     */
    String authorizationHeader(UUID organizationId);
}
