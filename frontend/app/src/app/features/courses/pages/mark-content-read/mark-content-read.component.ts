import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';

import { GenericButton, GenericStatusLabel } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { PermissionsService } from '../../../../core/services/permissions.service';

import { withSubsections } from '../../../roadmap/data-access/roadmap/roadmap.models';
import { RoadmapStore } from '../../../roadmap/data-access/roadmap/roadmap.store';

/**
 * «Marcar como leído» of the content on screen, for a student: it registers the reading of the
 * roadmap reading nodes that point at it, the same reading the 3D world's «Finalizar» registers.
 * Nothing shows for other roles or for a content no reading node points at.
 */
@Component({
  selector: 'app-mark-content-read',
  standalone: true,
  imports: [GenericButton, GenericStatusLabel, TPipe],
  template: `
    @if (nodes().length) {
      @if (pendingIds().length) {
        <generic-button variant="success" size="sm" [disabled]="isMarking()" (click)="markRead()">
          {{ 'courses.resourceList.markRead' | t }}
        </generic-button>
      } @else {
        <generic-status-label tone="success" [label]="'studentNodeStatus.read' | t" />
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MarkContentReadComponent {
  private readonly store = inject(RoadmapStore, { optional: true });
  private readonly permissions = inject(PermissionsService);

  readonly courseCohortId = input<string | undefined>();
  readonly contentId = input<string | undefined>();
  /** Address of a link or video: a reading node may point at it instead of the content id. */
  readonly externalUrl = input<string | null | undefined>(null);

  readonly markedIds = signal<ReadonlySet<string>>(new Set());
  readonly markingIds = signal<ReadonlySet<string>>(new Set());
  readonly isMarking = computed(() => this.pendingIds().some(id => this.markingIds().has(id)));

  private readonly canMarkRead = computed(() => this.permissions.can('markContentRead'));

  /** Reading nodes of the course that point at this content. */
  readonly nodes = computed(() => {
    const contentId = this.contentId();
    const url = this.externalUrl();
    if (!this.store || !this.canMarkRead() || !contentId) return [];
    return withSubsections(this.store.sections())
      .flatMap(section => section.activities)
      .filter(node => node.contentId === contentId || (!!url && node.resourceUrl === url));
  });

  readonly pendingIds = computed(() => {
    const completed = this.store?.completedNodeIds() ?? new Set<string>();
    return this.nodes()
      .map(node => node.id)
      .filter(id => !completed.has(id) && !this.markedIds().has(id));
  });

  constructor() {
    // Opened straight from a link, the roadmap of the course is not loaded yet.
    effect(() => {
      const id = this.courseCohortId();
      if (id && this.canMarkRead()) untracked(() => this.store?.ensureOpen(id));
    });
  }

  markRead(): void {
    if (!this.store) return;
    for (const id of this.pendingIds()) {
      if (this.markingIds().has(id)) continue;
      this.markingIds.update(ids => new Set(ids).add(id));
      const clear = (): void => {
        this.markingIds.update(ids => {
          const next = new Set(ids);
          next.delete(id);
          return next;
        });
      };
      this.store.markContentRead(
        id,
        () => {
          this.markedIds.update(ids => new Set(ids).add(id));
          clear();
        },
        clear,
      );
    }
  }
}
