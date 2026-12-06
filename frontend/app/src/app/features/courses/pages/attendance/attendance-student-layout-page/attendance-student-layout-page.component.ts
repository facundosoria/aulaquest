import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import {
  GenericNavTabLink,
  GenericNavTabs,
  GenericTitle,
  type GenericNavTabItem,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import { COURSES_HELP_TOPICS } from '../../../help-topics';
import { CohortContextFacade } from '../../../data-access/cohort-context.facade';

interface StudentAttendanceTab {
  /** i18n key of the label. */
  label: string;
  /** Path relative to the student attendance route. */
  path: string;
}

/**
 * Shell of the attendance of a student: the title and the sections they can open, read only. It
 * does not read the settings of the cohort, which belong to the teaching staff.
 */
@Component({
  selector: 'app-attendance-student-layout-page',
  standalone: true,
  imports: [
    RouterLink,
    RouterLinkActive,
    RouterOutlet,
    GenericNavTabLink,
    GenericNavTabs,
    GenericTitle,
    HelpHintComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="attendance">
      <header class="page-header">
        <div class="title-row">
          <generic-title [level]="1">{{ 'courses.attendance.mine.title' | t }}</generic-title>
          <app-help-hint [topic]="help.attendancePercent" />
        </div>
        <generic-nav-tabs [items]="navItems()" [navLabel]="'courses.attendance.nav.aria' | t">
          <ng-template genericNavTabLink let-item>
            <a
              class="tpi-tab"
              [routerLink]="item.href"
              routerLinkActive
              #active="routerLinkActive"
              [routerLinkActiveOptions]="{ exact: item.id === '' }"
              [attr.aria-current]="active.isActive ? 'page' : null"
            >
              {{ item.label }}
            </a>
          </ng-template>
        </generic-nav-tabs>
      </header>

      <router-outlet />
    </section>
  `,
  styles: `
    :host {
      display: block;
    }

    .attendance {
      display: flex;
      flex-direction: column;
      gap: var(--page-gap);
    }

    .page-header {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 1rem;
    }

    .title-row {
      display: flex;
      flex-shrink: 0;
      align-items: center;
      gap: var(--space-1);
      min-width: 0;
    }
  `,
})
export class AttendanceStudentLayoutPageComponent {
  /** Help of the attendance percentage, the same one the teaching staff reads. */
  protected readonly help = COURSES_HELP_TOPICS;

  private readonly facade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);

  /** Cohort bound from the route; the facade covers a router that does not inherit params. */
  readonly cohortId = input<string>();

  protected readonly activeCohortId = computed(() => this.cohortId() ?? this.facade.cohort()?.id);

  protected readonly tabs: readonly StudentAttendanceTab[] = [
    { label: 'courses.attendance.studentNav.mine', path: '' },
    { label: 'courses.attendance.nav.ranking', path: 'ranking' },
  ];

  protected tabLink(tab: StudentAttendanceTab): string[] {
    const base = ['/courses', this.activeCohortId() ?? '', 'progress', 'attendance'];
    return tab.path ? [...base, tab.path] : base;
  }

  /** The tabs in the language of the interface, as the kit tab bar reads them. */
  protected readonly navItems = computed<GenericNavTabItem[]>(() => {
    this.i18n.lang();
    return this.tabs.map(tab => ({
      id: tab.path,
      label: this.i18n.t(tab.label),
      href: this.tabLink(tab).join('/'),
    }));
  });
}
