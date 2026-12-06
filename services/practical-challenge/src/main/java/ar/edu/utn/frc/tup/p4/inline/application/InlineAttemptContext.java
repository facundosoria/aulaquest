package ar.edu.utn.frc.tup.p4.inline.application;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;

/**
 * An inline attempt together with the grading version it is pinned to, once
 * its ownership was checked. It is what the modules that add behavior to an
 * inline type, such as SQL, need to serve a request.
 * @param attempt the attempt
 * @param version the grading version the attempt is pinned to
 * @param key the answer key of that version; it never leaves the service
 */
public record InlineAttemptContext(AttemptEntity attempt, InlineGradingVersionEntity version, AnswerKey key) {
}
