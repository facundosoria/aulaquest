import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericInput,
  GenericModal,
  GenericRadioGroup,
  type GenericRadioOption,
  GenericSelect,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import type { CohortGroup } from '../../../courses/data-access/cohort-groups.models';
import { CourseRoadmapsService } from '../../data-access/course-roadmaps/course-roadmaps.service';
import type { CourseRoadmap } from '../../data-access/course-roadmaps/course-roadmaps.models';
import { groupUncoveredMessage } from '../../data-access/course-roadmaps/course-roadmaps-error-message';
import { RoadmapApiError } from '../../data-access/roadmap-http/http-roadmap.adapter';

type AssignmentMode = 'share' | 'new' | 'clone';

/** Assigns a roadmap to a newly created cohort group, preserving progress and retry state. */
@Component({
  selector: 'app-group-roadmap-assignment',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericButton,
    GenericCallout,
    GenericInput,
    GenericModal,
    GenericRadioGroup,
    GenericSelect,
    GenericSkeleton,
    OverlayFocusDirective,
    TPipe,
  ],
  styleUrl: './group-roadmap-assignment.component.css',
  template: `
    <!-- ui-review: the form in this modal comes from develop; this PR only routes its close to the page (audit theme 01). Moving it to a drawer is a redesign of its own. -->
    <generic-modal
      [open]="open()"
      [dismissable]="!busy()"
      [title]="'courseRoadmaps.groupAssignment.title' | t"
      size="md"
      (openChange)="onOpenChange($event)"
    >
      @if (roadmaps.hasValue()) {
        <p>{{ 'courseRoadmaps.groupAssignment.description' | t: { group: group().name } }}</p>
        <generic-radio-group
          name="roadmapAssignment"
          [label]="'courseRoadmaps.groupAssignment.modeLabel' | t"
          [options]="modeOptions()"
          [(value)]="mode"
        />
        @if (mode() === 'share') {
          <generic-select
            [label]="'courseRoadmaps.groupAssignment.roadmap' | t"
            [options]="roadmapOptions()"
            [value]="selectedId()"
            (valueChange)="selectedId.set($event)"
          />
        } @else {
          @if (mode() === 'clone') {
            <generic-select
              [label]="'courseRoadmaps.groupAssignment.cloneSource' | t"
              [options]="roadmapOptions()"
              [value]="selectedId()"
              (valueChange)="selectedId.set($event)"
            />
          }
          <div class="name-actions">
            <generic-input
              [label]="'courseRoadmaps.groupAssignment.name' | t"
              [value]="name()"
              (valueChange)="name.set($event)"
            />
            <div class="form-actions">
              <generic-button variant="secondary" [disabled]="busy()" (click)="cancel()">
                {{ 'courseRoadmaps.cancel' | t }}
              </generic-button>
              <generic-button variant="primary" [disabled]="busy()" (click)="save()">
                {{
                  (busy()
                    ? 'courseRoadmaps.groupAssignment.saving'
                    : 'courseRoadmaps.groupAssignment.confirm'
                  ) | t
                }}
              </generic-button>
            </div>
          </div>
          <generic-callout
            tone="warning"
            [title]="'courseRoadmaps.groupAssignment.unassignedWarning' | t"
          />
        }
        @if (failure()) {
          <generic-callout tone="danger" [title]="'courseRoadmaps.groupAssignment.failure' | t">
            <p>{{ failure() }}</p>
            <ul>
              @for (step of completed(); track step) {
                <li>{{ 'courseRoadmaps.groupAssignment.steps.' + step | t }}</li>
              }
              <li>{{ 'courseRoadmaps.groupAssignment.pending' | t }}</li>
            </ul>
          </generic-callout>
        }
      } @else if (roadmaps.error()) {
        <generic-callout
          tone="danger"
          [title]="'courseRoadmaps.groupAssignment.loadError.title' | t"
        >
          <p>{{ 'courseRoadmaps.groupAssignment.loadError.body' | t }}</p>
          <generic-button action variant="ghost" size="sm" (click)="roadmaps.reload()">
            {{ 'courseRoadmaps.retry' | t }}
          </generic-button>
        </generic-callout>
      } @else {
        <generic-skeleton variant="text" [lines]="3" />
      }
      @if (mode() === 'share') {
        <ng-container footer>
          <div class="form-actions">
            <generic-button variant="secondary" [disabled]="busy()" (click)="cancel()">
              {{ 'courseRoadmaps.cancel' | t }}
            </generic-button>
            <generic-button
              variant="primary"
              [disabled]="busy() || !roadmaps.hasValue()"
              (click)="save()"
            >
              {{
                (busy()
                  ? 'courseRoadmaps.groupAssignment.saving'
                  : 'courseRoadmaps.groupAssignment.confirm'
                ) | t
              }}
            </generic-button>
          </div>
        </ng-container>
      }
    </generic-modal>
  `,
})
export class GroupRoadmapAssignmentComponent {
  private readonly service = inject(CourseRoadmapsService);
  private readonly i18n = inject(I18nPort);
  readonly courseId = input.required<string>();
  readonly group = input.required<CohortGroup>();
  readonly previousGroups = input.required<readonly CohortGroup[]>();
  readonly finished = output<boolean>();
  readonly open = signal(true);
  readonly mode = signal<AssignmentMode>('share');
  readonly selectedId = signal('');
  readonly name = signal('');
  readonly busy = signal(false);
  readonly failure = signal('');
  readonly completed = signal<string[]>([]);
  // The modal says a failed read itself, with its retry: the interceptor must not say it again.
  readonly roadmaps = this.service.listResource(() => this.courseId(), { quiet: true });
  readonly settings = this.service.settingsResource(() => this.courseId());
  private created: CourseRoadmap | null = null;
  private settingsDone = false;
  private restrictionsDone = new Set<string>();
  private roadmapUpdated = false;
  private assigned = false;
  private sharedAssigned = false;
  readonly modeOptions = computed<GenericRadioOption[]>(() => [
    { value: 'share', label: this.i18n.t('courseRoadmaps.groupAssignment.share') },
    { value: 'new', label: this.i18n.t('courseRoadmaps.groupAssignment.new') },
    { value: 'clone', label: this.i18n.t('courseRoadmaps.groupAssignment.clone') },
  ]);
  // After a failed read the resource's value() throws: only read it when there is one.
  private readonly loadedRoadmaps = computed(() =>
    this.roadmaps.hasValue() ? this.roadmaps.value() : undefined,
  );
  readonly roadmapOptions = computed(() =>
    (this.loadedRoadmaps() ?? []).map((r: CourseRoadmap) => ({
      value: r.roadmapId,
      label: r.name,
    })),
  );

  constructor() {
    effect(() => {
      const loaded = this.loadedRoadmaps();
      const first = loaded?.find(r => r.isPrimary) ?? loaded?.[0];
      if (first && !this.selectedId()) {
        this.selectedId.set(first.roadmapId);
        this.name.set(`Roadmap ${this.group().name}`);
      }
    });
  }

  cancel(): void {
    if (!this.busy()) {
      this.open.set(false);
      this.finished.emit(false);
    }
  }

  /**
   * X, Escape and the backdrop close it like «Cancelar»: the page is told, so it unmounts the modal
   * and opens it again for the next group created. While a save is in flight it cannot be closed.
   */
  onOpenChange(open: boolean): void {
    if (!open) this.cancel();
  }

  async save(): Promise<void> {
    if (this.busy()) return;
    const courseId = this.courseId();
    const groupId = this.group().id;
    const roadmaps = this.loadedRoadmaps() ?? [];
    const selected = roadmaps.find(r => r.roadmapId === this.selectedId());
    if (this.mode() === 'share' && !selected) return;
    this.busy.set(true);
    this.failure.set('');
    this.completed.set([]);
    try {
      if (this.mode() === 'share') {
        if (selected?.visibleToAll === false && !this.sharedAssigned) {
          await firstValueFrom(
            this.service.assignGroups(selected.roadmapId, false, [
              ...new Set([...(selected.groupIds ?? []), groupId]),
            ]),
          );
          this.sharedAssigned = true;
        }
        this.markCompleted('share');
      } else {
        if (!this.settingsDone && this.settings.value()?.multipleRoadmapsAllowed !== true) {
          await firstValueFrom(this.service.updateSettings(courseId, true));
          this.settingsDone = true;
          this.markCompleted('settings');
        } else this.settingsDone = true;
        if (!this.created) {
          this.created =
            this.mode() === 'new'
              ? await firstValueFrom(this.service.create(courseId, this.name().trim(), 'OWN'))
              : await firstValueFrom(
                  this.service.clone(this.selectedId(), courseId, this.name().trim(), 'OWN'),
                );
          this.markCompleted(this.mode() === 'new' ? 'create' : 'clone');
        }
        if (!this.roadmapUpdated) {
          await firstValueFrom(
            this.service.update(this.created.roadmapId, { progressScope: 'ROADMAP' }),
          );
          this.roadmapUpdated = true;
          this.markCompleted('scope');
        }
        if (!this.assigned) {
          await firstValueFrom(this.service.assignGroups(this.created.roadmapId, false, [groupId]));
          this.assigned = true;
          this.markCompleted('assignment');
        }
        for (const roadmap of roadmaps) {
          // The reloaded list of a retry may hold the new roadmap before its assignment shows.
          if (
            roadmap.roadmapId !== this.created.roadmapId &&
            roadmap.visibleToAll !== false &&
            !this.restrictionsDone.has(roadmap.roadmapId)
          ) {
            await firstValueFrom(
              this.service.assignGroups(
                roadmap.roadmapId,
                false,
                this.previousGroups().map(g => g.id),
              ),
            );
            this.restrictionsDone.add(roadmap.roadmapId);
            this.markCompleted('sharedRoadmaps');
          }
        }
      }
      this.open.set(false);
      this.finished.emit(true);
    } catch (error: unknown) {
      const groups = [...this.previousGroups(), this.group()];
      this.failure.set(
        (error instanceof RoadmapApiError
          ? groupUncoveredMessage(error.code, error.params, groups, (key, params) =>
              this.i18n.t(key, params),
            )
          : undefined) ?? this.i18n.t('courseRoadmaps.groupAssignment.partialFailure'),
      );
      this.roadmaps.reload();
      this.settings.reload();
    } finally {
      this.busy.set(false);
    }
  }

  private markCompleted(step: string): void {
    this.completed.update(steps => (steps.includes(step) ? steps : [...steps, step]));
  }
}
