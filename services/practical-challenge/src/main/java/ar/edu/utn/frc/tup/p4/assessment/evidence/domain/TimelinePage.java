package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

import java.util.List;

/**
 * A page of the timeline (CON-502).
 *
 * @param items the items of the page
 * @param nextCursor the opaque cursor of the next page, or null when there is none
 */
public record TimelinePage(List<TimelineItem> items, String nextCursor) {
}
