import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';

import { GenericNavTabItem, GenericNavTabs } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';
import { injectCurrentUrl } from '../../../../core/layout/navigation/navigation';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';

/** Sections of "Mi progreso", relative to `/courses/:cohortId/progress`. */
const SECTIONS = [
  { id: 'summary', path: '', label: 'courses.nav.summary' },
  { id: 'attempts', path: 'attempts', label: 'courses.nav.myAttempts' },
  { id: 'attendance', path: 'attendance', label: 'courses.nav.attendance' },
  { id: 'wellbeing', path: 'wellbeing', label: 'courses.nav.wellbeing' },
] as const;

/**
 * "Mi progreso" of a student (NAV-14): the summary, the attempts, the attendance and the
 * wellbeing of the course, as sections of one tab instead of four tabs of the course.
 */
@Component({
  selector: 'app-student-progress-layout-page',
  imports: [GenericNavTabs, RouterOutlet],
  template: `
    <generic-nav-tabs [items]="tabs()" [navLabel]="label('courses.nav.myProgress')" />
    <router-outlet />
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: calc(var(--page-gap) / 2);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StudentProgressLayoutPageComponent {
  private readonly i18n = inject(I18nPort);
  private readonly facade = inject(CohortContextFacade);
  private readonly url = injectCurrentUrl();

  /**
   * Inside an organization (`/o/:slug`) the tabs keep its prefix: without it no tab matches the
   * current URL, so none is marked, and a click leaves the organization's routes.
   */
  protected readonly tabs = computed((): GenericNavTabItem[] => {
    const base = scopeOrganizationPath(
      organizationPathPrefix(this.url()),
      `/courses/${encodeURIComponent(this.facade.cohort()?.id ?? '')}/progress`,
    );
    return SECTIONS.map(section => {
      const route = section.path ? `${base}/${section.path}` : base;
      // `link` navigates inside the app; the kit keeps `href` as the fallback.
      return { id: section.id, label: this.label(section.label), href: route, link: route };
    });
  });

  protected label(key: string): string {
    this.i18n.lang();
    return this.i18n.t(key);
  }
}
