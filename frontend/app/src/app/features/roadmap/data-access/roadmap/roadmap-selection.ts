import { Injectable, signal } from '@angular/core';

/** Roadmap the teacher map works on, other than the course's primary one. */
export interface SelectedRoadmap {
  readonly courseCohortId: string;
  readonly roadmapId: string;
}

/**
 * Roadmap of a course picked for the teacher map (T-57.3, `?roadmap=<id>`), so a non-primary
 * roadmap can be read and edited. The data port only receives the course id, and the HTTP adapter
 * re-reads the whole roadmap inside several mutations (order, biome, siblings): without this, every
 * read would go to `GET /courses/{id}`, which is always the primary roadmap.
 *
 * `RoadmapStore.open()` overwrites it every time, so leaving the map or switching course never keeps
 * a stale roadmap. Route-scoped on purpose (never `providedIn: 'root'`): it lives next to the store
 * and the adapter that share it.
 */
@Injectable()
export class RoadmapSelection {
  private readonly _selected = signal<SelectedRoadmap | null>(null);

  /** Picked roadmap, or `null` for the primary roadmap of the open course. */
  readonly selected = this._selected.asReadonly();

  /** Points the course at one of its roadmaps; `null` goes back to the primary one. */
  select(courseCohortId: string, roadmapId: string | null): void {
    this._selected.set(roadmapId ? { courseCohortId, roadmapId } : null);
  }

  /** Picked roadmap of this course, or `null` when the call targets the primary one. */
  roadmapIdFor(courseCohortId: string): string | null {
    const selected = this._selected();
    return selected?.courseCohortId === courseCohortId ? selected.roadmapId : null;
  }
}
