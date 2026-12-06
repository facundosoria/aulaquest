/** The fields of a telemetry event the timeline reads. */
export interface TimelineEvent {
  readonly seq: number;
  readonly type: string;
  /** ISO-8601 time the browser recorded the event. */
  readonly clientTs: string;
}

/** One line of the timeline: one event, or a run of the same event type collapsed into one line. */
export interface TimelineRow<E extends TimelineEvent> {
  /** The events of the line, in time order (one unless the line is a collapsed run). */
  readonly events: readonly E[];
  readonly first: E;
  readonly last: E;
  readonly count: number;
}

/** The event type that repeats in bursts (focus back and forth) and is collapsed into one line. */
export const COLLAPSIBLE_EVENT_TYPE = 'WINDOW_FOCUS';

/**
 * The events in the order they happened: by `clientTs`, with `seq` breaking ties. The `seq` is the
 * order the server received them, and a resent batch can break it, so the time is what the
 * timeline shows. Events whose time does not parse go after the rest, in their own block, by `seq`:
 * mixing both criteria in one comparator would not be transitive.
 * @param events the events of the attempt, in any order
 * @returns a new array in time order; the input is not changed
 */
export function orderTimeline<E extends TimelineEvent>(events: readonly E[]): E[] {
  const dated: { event: E; time: number }[] = [];
  const undated: E[] = [];
  for (const event of events) {
    const time = Date.parse(event.clientTs);
    if (Number.isFinite(time)) dated.push({ event, time });
    else undated.push(event);
  }
  dated.sort((a, b) => a.time - b.time || a.event.seq - b.event.seq);
  undated.sort((a, b) => a.seq - b.seq);
  return [...dated.map(entry => entry.event), ...undated];
}

/**
 * Collapses each run of consecutive {@link COLLAPSIBLE_EVENT_TYPE} events into one row, so a burst
 * of hundreds of focus changes reads as one line with its count. Every event stays in its row
 * (`events`), so nothing is dropped from the evidence.
 * @param ordered the events already in time order (see {@link orderTimeline})
 * @returns one row per line of the timeline
 */
export function collapseTimeline<E extends TimelineEvent>(ordered: readonly E[]): TimelineRow<E>[] {
  const rows: { events: E[]; first: E; last: E; count: number }[] = [];
  for (const event of ordered) {
    const open = rows[rows.length - 1];
    if (event.type === COLLAPSIBLE_EVENT_TYPE && open?.first.type === COLLAPSIBLE_EVENT_TYPE) {
      open.events.push(event);
      open.last = event;
      open.count = open.events.length;
    } else {
      rows.push({ events: [event], first: event, last: event, count: 1 });
    }
  }
  return rows;
}
