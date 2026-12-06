package ar.edu.utn.frc.tup.p4.assessment.session.domain;

/**
 * Where the desktop app pushes the work of a session. It is the URL of this
 * service's Git proxy, never a GitHub URL nor a credential.
 *
 * @param url the proxy URL of the repository of the session
 * @param branch the branch the app works on
 */
public record GitRemote(String url, String branch) {
}
