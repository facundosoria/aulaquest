package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Time an author has to edit their own post, answer or comment after
 * publishing it. {@code 0}, the default, means no limit. Staff editing other
 * people's content is not bound by it: that path is audited instead.
 */
@Component
public class EditWindow {

    /** Length of the window in minutes; zero or less means no limit. */
    private final long minutes;

    /** Clock used to compare the deadline. */
    private final Clock clock;

    /**
     * Production constructor, on the system clock.
     *
     * @param pMinutes length of the window in minutes; zero means no limit
     */
    @Autowired
    public EditWindow(@Value("${app.edit-window-minutes:0}") final long pMinutes) {
        this(pMinutes, Clock.systemUTC());
    }

    /**
     * Constructor with an explicit clock, for tests.
     *
     * @param pMinutes length of the window in minutes; zero means no limit
     * @param pClock clock used to compare the deadline
     */
    public EditWindow(final long pMinutes, final Clock pClock) {
        this.minutes = pMinutes;
        this.clock = pClock;
    }

    /**
     * Last instant the author may edit content published at {@code createdAt}.
     *
     * @param createdAt instant the content was published
     * @return the deadline, or null when there is no limit
     */
    public Instant editableUntil(final Instant createdAt) {
        return minutes > 0 && createdAt != null ? createdAt.plus(Duration.ofMinutes(minutes)) : null;
    }

    /**
     * Rejects the edit of an author whose time is over.
     *
     * @param createdAt instant the content was published
     */
    public void requireOpen(final Instant createdAt) {
        final Instant deadline = editableUntil(createdAt);
        if (deadline != null && clock.instant().isAfter(deadline)) {
            throw CommunityException.editWindowExpired(
                    "El plazo de " + minutes + " minutos para editar ya vencio", minutes);
        }
    }
}
