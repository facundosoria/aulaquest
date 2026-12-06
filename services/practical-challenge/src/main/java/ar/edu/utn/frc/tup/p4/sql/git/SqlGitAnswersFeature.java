package ar.edu.utn.frc.tup.p4.sql.git;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Switch of the SQL answers kept in the Git repository of the student. It is on by default: every SQL exercise is
 * solved in the desktop app, on the file its key names or the default one, and the environment can turn it off.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
public class SqlGitAnswersFeature {

    /**
     * Whether the new SQL attempts keep their answer in Git.
     */
    private final boolean enabled;

    /**
     * Creates the switch.
     * @param isEnabled value of {@code app.sql.git-answers.enabled}
     */
    public SqlGitAnswersFeature(@Value("${app.sql.git-answers.enabled:true}") boolean isEnabled) {
        this.enabled = isEnabled;
    }

    /**
     * Tells whether the switch is on.
     * @return true when new SQL attempts may keep their answer in Git
     */
    public boolean isEnabled() {
        return enabled;
    }
}
