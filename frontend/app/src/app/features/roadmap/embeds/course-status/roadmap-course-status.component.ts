import { Component, computed, effect, inject, input, untracked } from '@angular/core';

import { GenericButton, GenericCallout } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';

/**
 * Opens the roadmap of a cohort for a page that edits it, once for the whole page: it points the
 * `RoadmapStore` at the cohort, brings its units in line with the Courses sections on entering
 * (HU-37, T-37.2: there is no sync button), reads the Courses materials the reading nodes can
 * link (T-04.3) and shows the sync state and the units retired in Courses (T-37.3). Every
 * `RoadmapSectionNodesComponent` of the page then works on that store.
 */
@Component({
  selector: 'app-roadmap-course-status',
  standalone: true,
  imports: [GenericButton, GenericCallout, TPipe],
  template: `
    <!-- The roadmap is read quietly: a page that does not show the failed read itself gets it here. -->
    @if (reportLoadError() && !store.roadmapId() && store.roadmapStatus() === 'error') {
      <generic-callout class="load-error" tone="danger" [title]="'courseEditor.loadErrorTitle' | t">
        <p>{{ 'courseEditor.loadErrorBody' | t }}</p>
        <generic-button action variant="ghost" size="sm" (click)="store.reload()">
          {{ 'courseEditor.retry' | t }}
        </generic-button>
      </generic-callout>
    }

    @let sync = store.sectionSync();
    <!-- The sync runs quietly in the background: only an error is shown. -->
    @if (sync.status === 'error') {
      <generic-callout class="sync-error" tone="danger" [title]="'courseEditor.syncErrorTitle' | t">
        <p>{{ sync.message }}</p>
        @if (sync.retryable) {
          <generic-button action variant="ghost" size="sm" (click)="store.syncSections()">
            {{ 'courseEditor.retry' | t }}
          </generic-button>
        }
      </generic-callout>
    }

    @let retired = store.retiredUnits();
    @if (retired.length > 0) {
      <generic-callout
        class="retired-units"
        tone="warning"
        [title]="'courseEditor.retiredTitle' | t"
      >
        <p>{{ 'courseEditor.retiredBody' | t }}</p>
        <ul class="retired-list">
          @for (unit of retired; track unit.id) {
            <li>
              {{ unit.name }} —
              {{
                unit.nodeCount === 1
                  ? ('courseEditor.nodeOne' | t)
                  : ('courseEditor.nodeMany' | t: { n: unit.nodeCount })
              }}
            </li>
          }
        </ul>
        <generic-button action variant="ghost" size="sm" (click)="store.dismissRetiredUnits()">
          {{ 'courseEditor.understood' | t }}
        </generic-button>
      </generic-callout>
    }
  `,
  styleUrl: './roadmap-course-status.component.css',
})
export class RoadmapCourseStatusComponent {
  readonly store = inject(RoadmapStore);

  /** Cohort whose roadmap the page edits. */
  readonly courseCohortId = input.required<string>();

  /**
   * Non-primary roadmap of the cohort to open instead of the primary one (T-57.3). It is not
   * synced with Courses: the sync only mirrors the sections into the primary roadmap.
   */
  readonly roadmapId = input<string | null>(null);

  /**
   * Whether this embed tells that the primary roadmap could not be read. The course editor turns it
   * off: each of its tabs that draws the roadmap shows that failure in place, with a retry.
   */
  readonly reportLoadError = input(true);

  /** Units as Courses pairs them (id and name): the materials are read again when they change. */
  private readonly unitsKey = computed(() =>
    this.store
      .sections()
      .map(section => `${section.id}:${section.name}`)
      .join('|'),
  );

  /** Cohort already synced on entering, so a later change of the roadmap does not sync again. */
  private syncedCourse: string | null = null;

  constructor() {
    effect(() => {
      const id = this.courseCohortId();
      const roadmapId = this.roadmapId();
      untracked(() => this.store.open(id, roadmapId));
    });
    // The Courses files each unit can link depend only on the units, not on their nodes:
    // editing a node does not read them again.
    effect(() => {
      if (this.unitsKey()) untracked(() => this.store.loadMaterials());
    });
    // Synced once the roadmap is read, never alongside the read: the sync compares the units it
    // answers with the ones on screen to warn about those retired in Courses (T-37.3). A course
    // without roadmap is synced too, since the sync can build it from Courses.
    effect(() => {
      const id = this.courseCohortId();
      const loaded = this.store.roadmap()?.courseCohortId === id || this.store.roadmapMissing();
      if (!loaded || this.store.courseCohortId() !== id || this.syncedCourse === id) return;
      if (this.store.roadmapId()) return;
      this.syncedCourse = id;
      untracked(() => this.store.syncSections({ quiet: true }));
    });
  }
}
