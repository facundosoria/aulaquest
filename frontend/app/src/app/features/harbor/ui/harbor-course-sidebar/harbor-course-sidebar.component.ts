import { ChangeDetectionStrategy, Component, input, output, signal } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericEmptyState,
  GenericSpinner,
  GenericText,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { StudentCourse } from '../../../courses/data-access/student-courses.models';
import { HarborCourseCardComponent } from '../harbor-course-card/harbor-course-card.component';

/** Right dock of the harbor: presentational student enrolled courses cards with gamification HUD. */
@Component({
  selector: 'app-harbor-course-sidebar',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericEmptyState,
    GenericSpinner,
    GenericText,
    GenericTitle,
    HarborCourseCardComponent,
    TPipe,
  ],
  template: `
    <aside
      class="harbor-sidebar"
      [class.is-hidden]="editorHidden()"
      [class.is-mobile-collapsed]="!mobileExpanded()"
      role="region"
      [attr.aria-label]="'courses.harbor.sidebar.aria' | t"
      [attr.aria-hidden]="editorHidden()"
      [attr.inert]="editorHidden() ? '' : null"
    >
      <header class="sidebar-head">
        <button
          genericButton
          variant="quiet"
          type="button"
          class="sidebar-mobile-handle"
          (click)="toggleMobileDrawer()"
          [attr.aria-expanded]="mobileExpanded()"
          [attr.aria-label]="
            (mobileExpanded()
              ? 'courses.harbor.sidebar.collapseDrawer'
              : 'courses.harbor.sidebar.expandDrawer'
            ) | t
          "
        >
          <span class="sidebar-handle-bar" aria-hidden="true"></span>
        </button>
        <div class="sidebar-toprow">
          <div class="sidebar-badges">
            <generic-badge tone="gold" size="sm">
              {{ 'courses.harbor.sidebar.badge' | t }}
            </generic-badge>
            <generic-badge tone="neutral" size="sm">
              @if (courses().length === 1) {
                {{ 'courses.harbor.sidebar.coursesCountOne' | t }}
              } @else {
                {{ 'courses.harbor.sidebar.coursesCount' | t: { count: courses().length } }}
              }
            </generic-badge>
          </div>
          <button
            genericButton
            variant="quiet"
            type="button"
            class="sidebar-mobile-toggle"
            (click)="toggleMobileDrawer()"
            [attr.aria-expanded]="mobileExpanded()"
            [attr.aria-label]="
              (mobileExpanded()
                ? 'courses.harbor.sidebar.collapseDrawer'
                : 'courses.harbor.sidebar.expandDrawer'
              ) | t
            "
          >
            <span
              class="sidebar-toggle-chevron"
              [class.is-open]="mobileExpanded()"
              aria-hidden="true"
            >
              ▲
            </span>
          </button>
        </div>
        <div class="sidebar-titles">
          <generic-title [level]="2">{{ 'courses.harbor.sidebar.title' | t }}</generic-title>
          <generic-text [muted]="true">
            {{ 'courses.harbor.sidebar.subtitle' | t }}
          </generic-text>
        </div>
      </header>

      <div class="sidebar-body">
        @if (isLoading()) {
          <div class="sidebar-state">
            <generic-spinner [label]="'courses.harbor.sidebar.loading' | t" />
          </div>
        } @else if (hasError()) {
          <div class="sidebar-state">
            <generic-callout tone="danger" [title]="'courses.harbor.sidebar.loadErrorTitle' | t">
              <p>{{ 'courses.harbor.sidebar.loadErrorBody' | t }}</p>
              <generic-button action variant="ghost" size="sm" (click)="retryRequested.emit()">
                {{ 'courses.harbor.sidebar.retry' | t }}
              </generic-button>
            </generic-callout>
          </div>
        } @else if (courses().length === 0) {
          <div class="sidebar-state">
            <generic-empty-state
              [title]="'courses.harbor.sidebar.emptyTitle' | t"
              [description]="'courses.harbor.sidebar.emptyDescription' | t"
            />
          </div>
        } @else {
          <ul class="course-list">
            @for (course of courses(); track course.id) {
              <li>
                <app-harbor-course-card [course]="course" (opened)="courseOpened.emit($event)" />
              </li>
            }
          </ul>
        }
      </div>

      <footer class="sidebar-foot">
        <generic-text [muted]="true">{{ 'courses.harbor.sidebar.footer' | t }}</generic-text>
      </footer>
    </aside>
  `,
  styles: `
    :host {
      /* ui-kit#11 / ui-review: responsive bottom-drawer elevation shadow for mobile docked harbor sidebar */
      --harbor-drawer-shadow: 0 -4px 20px rgb(0 0 0 / 25%);
    }
    .harbor-sidebar {
      display: flex;
      flex-direction: column;
      height: 100%;
      background: var(--tpi-surface);
      border-left: var(--border-width) solid var(--tpi-border);
      transition: transform 0.3s ease-out;
      overflow-x: hidden;
    }
    .harbor-sidebar.is-hidden {
      transform: translateX(100%);
      pointer-events: none;
    }
    .sidebar-head {
      display: grid;
      gap: 0.5rem;
      padding: 1.25rem;
      border-bottom: var(--border-width) solid var(--tpi-border);
    }
    .sidebar-toprow {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 0.5rem;
    }
    .sidebar-badges {
      display: flex;
      align-items: center;
      justify-content: space-between;
      width: 100%;
      gap: 0.5rem;
    }
    .sidebar-mobile-handle,
    .sidebar-mobile-toggle {
      display: none;
    }
    .sidebar-body {
      flex: 1;
      overflow-y: auto;
      overflow-x: hidden;
      padding: 1.25rem;
    }
    .sidebar-state {
      display: grid;
      place-items: center;
      padding: 2rem 0;
    }
    .sidebar-state p {
      margin: 0;
    }
    .course-list {
      display: flex;
      flex-direction: column;
      gap: 0.85rem;
      margin: 0;
      padding: 0;
      list-style: none;
      min-width: 0;
    }
    .course-list > li {
      min-width: 0;
    }
    .sidebar-foot {
      padding: 1rem;
      border-top: var(--border-width) solid var(--tpi-border);
      text-align: center;
    }
    .harbor-sidebar :focus-visible {
      outline: 2px solid var(--tpi-primary);
      outline-offset: 2px;
    }
    @media (max-width: 639px) {
      .harbor-sidebar {
        border-left: none;
        border-top: var(--border-width) solid var(--tpi-border);
        border-radius: var(--tpi-radius-lg) var(--tpi-radius-lg) 0 0;
        box-shadow: var(--harbor-drawer-shadow, var(--tpi-shadow-modal));
        max-height: 70dvh;
        transition:
          max-height 0.25s ease-out,
          transform 0.3s ease-out;
      }
      .harbor-sidebar.is-hidden {
        transform: translateY(100%);
      }
      .harbor-sidebar.is-mobile-collapsed {
        max-height: 74px;
        overflow: hidden;
      }
      .harbor-sidebar.is-mobile-collapsed .sidebar-body,
      .harbor-sidebar.is-mobile-collapsed .sidebar-foot {
        display: none;
      }
      .harbor-sidebar.is-mobile-collapsed .sidebar-titles generic-text {
        display: none;
      }
      .sidebar-head {
        padding: 0.5rem 1rem 0.75rem;
        gap: 0.35rem;
      }
      .sidebar-mobile-handle {
        display: flex;
        justify-content: center;
        align-items: center;
        width: 100%;
        padding: 0.25rem 0 0.5rem;
        background: transparent;
        border: none;
        cursor: pointer;
      }
      .sidebar-mobile-handle:focus-visible {
        outline: 2px solid var(--tpi-primary);
        outline-offset: 2px;
        border-radius: var(--radius-control);
      }
      .sidebar-handle-bar {
        display: block;
        width: 36px;
        height: 4px;
        border-radius: 9999px;
        background: var(--tpi-border);
      }
      .sidebar-badges {
        width: auto;
      }
      .sidebar-mobile-toggle {
        display: inline-flex;
        align-items: center;
        justify-content: center;
        width: 1.75rem;
        height: 1.75rem;
        padding: 0;
        border: none;
        background: transparent;
        color: var(--tpi-text-secondary);
        cursor: pointer;
        border-radius: var(--radius-control);
      }
      .sidebar-mobile-toggle:focus-visible {
        outline: 2px solid var(--tpi-primary);
        outline-offset: 2px;
      }
      .sidebar-toggle-chevron {
        font-size: var(--fs-micro);
        transition: transform 0.2s ease;
        display: inline-block;
      }
      .sidebar-toggle-chevron.is-open {
        transform: rotate(180deg);
      }
      .sidebar-titles generic-title {
        font-size: var(--fs-body);
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HarborCourseSidebarComponent {
  /** Student enrolled courses to render in the right dock. */
  readonly courses = input<StudentCourse[]>([]);

  /** True while cohorts are loading. */
  readonly isLoading = input(false);

  /** True when loading cohorts failed. */
  readonly hasError = input(false);

  /** True while the avatar editor owns the dock: the panel slides away. */
  readonly editorHidden = input(false);

  /** Emits the cohort id when the user clicks to enter a course. */
  readonly courseOpened = output<string>();

  /** Emits the cohort id when the user clicks to open a course chat. */
  readonly chatOpened = output<string>();

  /** Emits when the user requests to retry loading courses. */
  readonly retryRequested = output<void>();

  /** Mobile bottom-drawer expanded state. Collapsed by default on mobile screens. */
  readonly mobileExpanded = signal(false);

  /** Toggles the mobile bottom-drawer collapsed/expanded state. */
  toggleMobileDrawer(): void {
    this.mobileExpanded.update(expanded => !expanded);
  }
}
