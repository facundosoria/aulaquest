/**
 * Zone in which the platform cuts its days and its ISO weeks: the one Roadmap uses as
 * `StudentZone.ID`, so an instant falls on the same day for the student, for the report that
 * counts it and for whoever reads the weekly XP.
 *
 * It is deliberately not the zone of the browser: a student who travels, or a professor reading
 * from another country, still sees the days of the course.
 */
export const PLATFORM_TIME_ZONE = 'America/Argentina/Buenos_Aires';
