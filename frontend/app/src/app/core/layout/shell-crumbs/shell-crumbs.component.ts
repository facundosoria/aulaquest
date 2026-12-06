import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import { GenericIcon, GenericPopover } from '@2026-p4-fe/ui';

import { courseSwitcherNames } from '../../../features/accounting/pages/accounting-page/course-switcher-names';
import {
  cohortDisplayName,
  readCohortSettings,
} from '../../../features/courses/data-access/cohort-settings.models';
import { CoursesService } from '../../../features/courses/data-access/courses.service';
import { VisionColorPipe } from '../../a11y/vision-color.pipe';
import { RegionalFormatService } from '../../format';
import { I18nPort, TPipe } from '../../i18n';
import {
  scopeOrganizationPath,
  stripOrganizationRoutePrefix,
} from '../../organization/organization-route.util';
import { BreadcrumbService } from '../breadcrumb/breadcrumb.service';
import { injectCurrentUrl } from '../navigation/navigation';

/**
 * First line under the top bar: the trail from `BreadcrumbService`, whose "Mis cursos" crumb opens
 * the person's courses when they are inside one. Nothing shows on the role's home, whose trail is
 * empty.
 * TODO(ui-kit#504): replace the trail with `GenericBreadcrumb` once its crumbs, home and menu
 * entries navigate with the router (today they reload the page or are buttons).
 */
@Component({
  selector: 'app-shell-crumbs',
  standalone: true,
  imports: [GenericIcon, GenericPopover, RouterLink, TPipe, VisionColorPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './shell-crumbs.component.html',
  styleUrl: './shell-crumbs.component.css',
})
export class ShellCrumbsComponent {
  readonly homePath = input('/dashboard');
  readonly routePrefix = input('');
  /** Off on platform: its home is Organizations, already the first crumb. */
  readonly showHome = input(true);

  private readonly breadcrumb = inject(BreadcrumbService);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly router = inject(Router);
  private readonly url = injectCurrentUrl();

  protected readonly menuOpen = signal(false);

  /** A crumb path is a full URL: `routerLink` would escape its query string if it got the text. */
  protected readonly trail = computed(() =>
    this.breadcrumb.trail().map(crumb => ({
      ...crumb,
      link: crumb.path ? this.router.parseUrl(crumb.path) : null,
    })),
  );

  /** The first segment after `/courses/`; not always a course (`/courses/surveys`). */
  private readonly routeCourseId = computed(
    () => /^\/courses\/([^/?#]+)/.exec(stripOrganizationRoutePrefix(this.url()))?.[1] ?? null,
  );
  /** Its own signal, so moving from one course to another does not ask for the list again. */
  private readonly insideCourse = computed(() => this.routeCourseId() !== null);
  private readonly cohorts = inject(CoursesService).getMyActiveCohortsResource(() =>
    this.insideCourse(),
  );

  protected readonly courses = computed(() => {
    const cohorts = this.cohorts.value()?.content ?? [];
    const names = courseSwitcherNames(
      this.i18n,
      this.regionalFormat,
      cohorts.map(cohort => ({
        courseId: cohort.id,
        courseName: cohortDisplayName(cohort),
        startDate: cohort.startDate,
        endDate: cohort.endDate,
      })),
    );
    return names.map((course, index) => ({
      ...course,
      color: readCohortSettings(cohorts[index].settings).color,
      path: this.scoped(`/courses/${course.id}`),
    }));
  });

  /** The course on screen, once the list confirms the URL segment is one of the person's courses. */
  protected readonly currentCourseId = computed(() => {
    const id = this.routeCourseId();
    return this.courses().some(course => course.id === id) ? id : null;
  });

  protected readonly allCoursesPath = computed(() => this.scoped('/courses'));

  private scoped(path: string): string {
    return scopeOrganizationPath(this.routePrefix(), path);
  }
}
