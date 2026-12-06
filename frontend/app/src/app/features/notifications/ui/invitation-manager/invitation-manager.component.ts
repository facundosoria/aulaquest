import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  linkedSignal,
  signal,
} from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericEmptyState,
  GenericIconButton,
  GenericSkeleton,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { valueOr } from '../../../../core/http';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { CoursesService } from '../../../courses/data-access/courses.service';
import {
  type ManagedCourse,
  managedCourseName,
} from '../../data-access/models/external-invitations.model';
import { ExternalInvitationsService } from '../../data-access/services/external-invitations.service';
import { ExternalGroupsPanelComponent } from '../external-groups-panel/external-groups-panel.component';

/**
 * Invitation manager of a professor: the courses they teach, and for the one picked, the
 * Telegram group and Discord server configuration. Saving a new invite link makes the backend
 * notify the students of that course; each group reaches them as its own invitation.
 */
@Component({
  selector: 'app-invitation-manager',
  imports: [
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericEmptyState,
    GenericIconButton,
    GenericSkeleton,
    GenericTooltip,
    ExternalGroupsPanelComponent,
    TPipe,
  ],
  template: `
    <div class="manager-help">
      <generic-tooltip [text]="'notifications.invitations.manager.lead' | t">
        <button
          genericIconButton
          type="button"
          class="help-mark"
          [attr.aria-label]="'notifications.invitations.manager.lead' | t"
        >
          ?
        </button>
      </generic-tooltip>
    </div>

    @if (courses.isLoading() && rows().length === 0) {
      <div class="manager-loading" aria-busy="true">
        <generic-skeleton variant="card" [lines]="2" />
        <generic-skeleton variant="card" [lines]="2" />
      </div>
    } @else if (courses.error() && rows().length === 0) {
      <generic-callout tone="danger" [title]="'notifications.invitations.manager.loadError' | t">
        <generic-button action variant="ghost" size="sm" type="button" (click)="courses.reload()">
          {{ 'common.actions.retry' | t }}
        </generic-button>
      </generic-callout>
    } @else if (rows().length === 0) {
      <generic-empty-state
        [title]="'notifications.invitations.manager.empty.title' | t"
        [description]="'notifications.invitations.manager.empty.description' | t"
      />
    } @else {
      <div class="manager">
        <nav
          class="manager-courses"
          [attr.aria-label]="'notifications.invitations.manager.coursesLabel' | t"
        >
          <ul class="course-list">
            @for (course of rows(); track course.course_id) {
              <li>
                <button
                  genericButton
                  variant="quiet"
                  type="button"
                  class="course"
                  [class.course-selected]="course.course_id === selectedId()"
                  [attr.aria-current]="course.course_id === selectedId() ? 'true' : null"
                  (click)="select(course.course_id)"
                >
                  <span class="course-name">{{ name(course) }}</span>
                  <span class="course-badges">
                    @if (course.groups.status === 'CLOSED') {
                      <generic-badge tone="neutral" size="sm">
                        {{ 'notifications.invitations.manager.paused' | t }}
                      </generic-badge>
                    } @else {
                      <generic-badge
                        [tone]="course.groups.telegram_join_url ? 'success' : 'neutral'"
                        size="sm"
                      >
                        {{ 'notifications.channels.telegramShort' | t }}
                      </generic-badge>
                      <generic-badge
                        [tone]="course.groups.discord_join_url ? 'success' : 'neutral'"
                        size="sm"
                      >
                        {{ 'notifications.channels.discordShort' | t }}
                      </generic-badge>
                    }
                  </span>
                </button>
              </li>
            }
          </ul>
        </nav>

        <div class="manager-panel">
          @if (selected(); as course) {
            <app-external-groups-panel
              [courseId]="course.course_id"
              [courseName]="name(course)"
              [canConfigure]="true"
              (refreshed)="refresh()"
            />
          }
        </div>
      </div>
    }
  `,
  styles: `
    :host {
      display: grid;
      gap: var(--space-4);
    }

    .manager-help {
      display: flex;
      justify-content: flex-end;
    }

    .help-mark {
      display: inline-grid;
      place-items: center;
      width: 1.25rem;
      height: 1.25rem;
      padding: 0;
      border: 1px solid var(--tpi-border);
      border-radius: 50%;
      background: transparent;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-micro);
      font-weight: 700;
      line-height: 1;
      cursor: pointer;
    }

    .manager-loading {
      display: grid;
      gap: var(--space-3);
    }

    .manager {
      display: grid;
      grid-template-columns: minmax(14rem, 18rem) minmax(0, 1fr);
      align-items: start;
      gap: var(--space-5);
    }

    .course-list {
      display: grid;
      gap: var(--space-2);
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .course {
      display: grid;
      justify-content: stretch;
      justify-items: start;
      gap: var(--space-2);
      width: 100%;
      height: auto;
      padding: var(--space-3);
      border: 1px solid var(--border-subtle);
      border-radius: var(--radius-control);
      background: var(--bg-surface);
      text-align: left;
      white-space: normal;
    }

    .course-selected {
      border-color: var(--tpi-primary);
      background: color-mix(in srgb, var(--tpi-primary) 8%, var(--bg-surface));
    }

    .course-name {
      font-weight: 700;
      overflow-wrap: anywhere;
    }

    .course-badges {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-1);
    }

    .manager-panel {
      display: grid;
      gap: var(--space-3);
      min-width: 0;
      justify-items: start;
    }

    .manager-panel app-external-groups-panel {
      justify-self: stretch;
    }

    @media (width <= 48rem) {
      .manager {
        grid-template-columns: minmax(0, 1fr);
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class InvitationManagerComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly i18n = inject(I18nPort);
  private readonly invitations = inject(ExternalInvitationsService);
  private readonly cohortPage = inject(CoursesService).getMyCohortsResource(
    () => 'ALL',
    () => 0,
    () => 100,
  );

  readonly courses = this.invitations.managedCourses(signal(true));
  protected readonly rows = computed<readonly ManagedCourse[]>(
    () => valueOr(this.courses, undefined) ?? [],
  );

  /** Course being configured; the first one until the professor picks another. */
  readonly selectedId = linkedSignal<readonly ManagedCourse[], string | null>({
    source: this.rows,
    computation: (rows, previous) => {
      const paramCourseId =
        this.route.snapshot.queryParamMap.get('course_id') ??
        this.route.snapshot.queryParamMap.get('courseId');
      if (paramCourseId && rows.some(row => row.course_id === paramCourseId)) {
        return paramCourseId;
      }
      const kept = previous?.value;
      return kept && rows.some(row => row.course_id === kept) ? kept : (rows[0]?.course_id ?? null);
    },
  });

  protected readonly selected = computed(
    () => this.rows().find(row => row.course_id === this.selectedId()) ?? null,
  );

  /** Names of the cohorts this account teaches, keyed by cohort id and course id. */
  private readonly taughtNames = computed(() => {
    const names = new Map<string, string>();
    if (!this.cohortPage.hasValue()) return names;
    for (const item of this.cohortPage.value()?.content ?? []) {
      const label = item.courseBaseName?.trim();
      if (!label) continue;
      names.set(item.id, label);
      const baseId = (item as { courseBaseId?: string }).courseBaseId?.trim();
      if (baseId) names.set(baseId, label);
    }
    return names;
  });

  select(courseId: string): void {
    this.selectedId.set(courseId);
  }

  /** Reads the course list again, so the badges follow what was just saved. */
  refresh(): void {
    this.courses.reload();
  }

  protected name(course: ManagedCourse): string {
    return (
      managedCourseName(course) ??
      this.taughtNames().get(course.course_id) ??
      this.i18n.t('notifications.invitations.unnamedCourse')
    );
  }
}
