package ar.edu.utn.frc.tup.p4.entities;

/**
 * What a link or an external video content keeps besides its title.
 *
 * @param kind LINK, VIDEO_EXTERNAL or GITHUB_REPO
 * @param url already validated external URL
 */
public record ExternalLink(CourseContentType kind, String url) {
}
