package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialPublished;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialRetired;

// Sending both as a unit lets the dispatcher skip the replacement when the
// retirement never reached the broker, instead of leaving the new version
// inactive behind the old one.
/**
 * One material transition: the version to retire and the one that replaces it.
 *
 * @param retired what llm-service must forget, or {@code null} when none
 * @param published what replaces it, or {@code null} when nothing is announced
 */
record CourseMaterialReplacement(CourseMaterialRetired retired, CourseMaterialPublished published) {
}
