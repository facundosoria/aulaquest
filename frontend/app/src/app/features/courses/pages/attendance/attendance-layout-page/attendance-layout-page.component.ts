import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';
import { ActivatedRoute, RouterLink, RouterOutlet } from '@angular/router';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericIcon,
  GenericNavTabLink,
  type GenericNavTabItem,
  GenericNavTabs,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { PageComponent } from '../../../../../core/layout/page/page.component';
import { ErrorStateComponent } from '../../../../../core/ui/error-state/error-state.component';
import { CourseTabHeaderComponent } from '../../../../../shared/ui/course-tab-header/course-tab-header.component';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import { AttendanceSettingsStore } from '../../../data-access/attendance/attendance-settings.store';
import { CohortContextFacade } from '../../../data-access/cohort-context.facade';
import { COURSES_HELP_TOPICS } from '../../../help-topics';
import { AttendanceTodayCardComponent } from '../attendance-today-card/attendance-today-card.component';

interface AttendanceTab {
  /** i18n key of the label. */
  label: string;
  /** Path relative to the attendance route. */
  path: string;
}

/**
 * What the module is showing: its views (history, ranking) under today's class, its settings, or a
 * class being taken, which gets the whole width with only the way back above it.
 */
export type AttendanceLayoutMode = 'browse' | 'settings' | 'class';

/** Mode of the screen the attendance route shows, from the path of its child route. */
export function attendanceLayoutMode(childPath: string | undefined): AttendanceLayoutMode {
  if (childPath === 'settings') return 'settings';
  if (childPath === 'manual' || childPath === 'qr/:classId' || childPath === 'exit/:classId') {
    return 'class';
  }
  return 'browse';
}

/**
 * Shell of the attendance module: title, today's class, the views and the settings every screen
 * shares.
 * Mounted under the cohort layout, which already checked the user teaches in the cohort.
 */
@Component({
  selector: 'app-attendance-layout-page',
  standalone: true,
  imports: [
    RouterLink,
    RouterOutlet,
    AttendanceTodayCardComponent,
    PageComponent,
    CourseTabHeaderComponent,
    ErrorStateComponent,
    GenericButtonStyle,
    GenericCallout,
    GenericIcon,
    GenericNavTabLink,
    GenericNavTabs,
    GenericSkeleton,
    HelpHintComponent,
    TPipe,
  ],
  providers: [AttendanceSettingsStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="attendance">
      @if (mode() === 'browse') {
        <!-- Taking attendance lives in the card of today's class; settings is a place of its own,
             reached from the header. -->
        <app-course-tab-header
          [heading]="'courses.attendance.title' | t"
          [description]="'courses.attendance.description' | t"
        >
          <app-help-hint titleExtra [topic]="help.attendancePercent" />
          <a actions genericButton variant="secondary" size="sm" [routerLink]="link('settings')">
            <generic-icon name="sliders" aria-hidden="true" />
            {{ 'courses.attendance.nav.settings' | t }}
          </a>
        </app-course-tab-header>
      } @else {
        <!-- Inside a class or the settings the way out is the back link of the page; leaving an
             open class still asks first (route guard of the class pages). A class names itself, so
             its section title is only for screen readers. -->
        <app-page
          [titleLevel]="2"
          [title]="
            (mode() === 'settings'
              ? 'courses.attendance.settingsTitle'
              : 'courses.attendance.title'
            ) | t
          "
          [subtitle]="
            mode() === 'settings' ? ('courses.attendance.settingsDescription' | t) : undefined
          "
          [titleHidden]="mode() === 'class'"
          [backLink]="link('history')"
          [backLabel]="'courses.attendance.title' | t"
        />
      }

      @if (!canWrite()) {
        <generic-callout tone="info" [title]="'courses.attendance.readOnly.title' | t">
          <p>
            {{
              (isArchived()
                ? 'courses.attendance.readOnly.archived'
                : 'courses.attendance.readOnly.role'
              ) | t
            }}
          </p>
        </generic-callout>
      }

      @let loadingSettings = store.isLoading() && !store.settings();
      <p class="tpi-sr-only" role="status">
        {{ loadingSettings ? ('courses.attendance.loading' | t) : '' }}
      </p>
      @if (store.isLoading() && !store.settings()) {
        <div class="loading">
          <generic-skeleton variant="card" aria-hidden="true" />
        </div>
      } @else if (store.hasError()) {
        <app-error-state
          [title]="'courses.attendance.loadError.title' | t"
          [description]="'courses.attendance.loadError.body' | t"
          [retryLabel]="'common.actions.retry' | t"
          (retry)="store.reload()"
        />
      } @else {
        @if (mode() === 'browse') {
          <app-attendance-today-card [cohortId]="activeCohortId()" />
          <generic-nav-tabs
            [items]="navItems()"
            [activeId]="activeView()"
            [navLabel]="'courses.attendance.nav.aria' | t"
          >
            <!-- The current view comes from the activated route: an organization prefix (/o/:slug)
                 keeps the link's own active check from matching. -->
            <ng-template genericNavTabLink let-item let-active="active">
              <a
                class="tpi-tab"
                [routerLink]="link(item.id)"
                [attr.aria-current]="active ? 'page' : null"
              >
                {{ item.label }}
              </a>
            </ng-template>
          </generic-nav-tabs>
        }
        <!-- One outlet for every mode: only the header around it changes, so a page is never
             created twice when the mode changes. -->
        <router-outlet (activate)="onActivate()" />
      }
    </section>
  `,
  styles: `
    .loading {
      display: grid;
    }

    :host {
      display: block;
    }

    .attendance {
      display: flex;
      flex-direction: column;
      gap: var(--page-gap);
    }
  `,
})
export class AttendanceLayoutPageComponent {
  protected readonly store = inject(AttendanceSettingsStore);
  private readonly facade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);

  /** Cohort bound from the route; the facade covers a router that does not inherit params. */
  readonly cohortId = input<string>();

  protected readonly canWrite = this.facade.canWriteAttendance;
  protected readonly isArchived = this.facade.isArchived;
  /** Help of the attendance percentage, beside the title every attendance tab shares. */
  protected readonly help = COURSES_HELP_TOPICS;

  protected readonly activeCohortId = computed(() => this.cohortId() ?? this.facade.cohort()?.id);

  private readonly route = inject(ActivatedRoute);
  /** Path of the child route on screen, read when the outlet activates it, never after. */
  private readonly childPath = signal(this.currentChildPath());
  protected readonly mode = computed(() => attendanceLayoutMode(this.childPath()));
  /** View under today's class that is open; the history is the default one. */
  protected readonly activeView = computed(() =>
    this.childPath() === 'ranking' ? 'ranking' : 'history',
  );

  /** Views of the module, shown as tabs under today's class. */
  protected readonly tabs: readonly AttendanceTab[] = [
    { label: 'courses.attendance.nav.history', path: 'history' },
    { label: 'courses.attendance.nav.ranking', path: 'ranking' },
  ];

  protected readonly navItems = computed<GenericNavTabItem[]>(() => {
    this.i18n.lang();
    return this.tabs.map(tab => ({
      id: tab.path,
      label: this.i18n.t(tab.label),
      href: this.link(tab.path).join('/'),
    }));
  });

  /** The outlet just created a page: the header around it follows in the same render. */
  protected onActivate(): void {
    this.childPath.set(this.currentChildPath());
  }

  private currentChildPath(): string | undefined {
    return this.route.firstChild?.routeConfig?.path;
  }

  protected link(path: string): string[] {
    return ['/courses', this.activeCohortId() ?? '', 'attendance', path];
  }

  constructor() {
    effect(() => this.store.cohortId.set(this.activeCohortId()));
  }
}
