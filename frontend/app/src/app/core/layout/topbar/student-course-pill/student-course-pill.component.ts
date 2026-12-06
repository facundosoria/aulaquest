import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  signal,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router } from '@angular/router';
import { filter, map } from 'rxjs';

import { GenericButtonStyle, GenericCoursePill } from '@2026-p4-fe/ui';
import type { GenericCoursePillLabels } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../format';
import { I18nPort, TPipe } from '../../../i18n';
import { CompactPillCoinsDirective } from '../../compact-pill-coins.directive';
import { AccountingService } from '../../../../features/accounting/data-access/accounting.service';
import { CourseAccountingService } from '../../../../features/accounting/data-access/course-accounting.service';
import { courseSwitcherNames } from '../../../../features/accounting/pages/accounting-page/course-switcher-names';
import {
  lastAccessedCourseId,
  recordCourseAccess,
} from '../../../../features/courses/data-access/course-access.util';
import { StudentProgressService } from '../../../../features/dashboard/data-access/student-progress.service';
import { coursePlaceOf } from './student-course-place';

/**
 * The course the student is looking at in the store and the backpack, drawn as the kit's course
 * pill (level, course, lives and coins) in the topbar. Its menu lists the student's courses and
 * switches the screen to the picked one, keeping the section (a market tab, or the wallet or
 * backpack view).
 *
 * The topbar draws it only on those screens, so the requests below start when the student gets
 * there, not with the shell.
 */
@Component({
  selector: 'app-student-course-pill',
  imports: [CompactPillCoinsDirective, GenericButtonStyle, GenericCoursePill, TPipe],
  templateUrl: './student-course-pill.component.html',
  styleUrl: './student-course-pill.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '(document:click)': 'onDocumentClick($event)',
    '(document:keydown.escape)': 'close(true)',
  },
})
export class StudentCoursePillComponent {
  private readonly router = inject(Router);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly format = inject(RegionalFormatService);
  private readonly courseAccounting = inject(CourseAccountingService);
  private readonly balances = inject(AccountingService).userAccounting;
  protected readonly i18n = inject(I18nPort);

  protected readonly open = signal(false);

  private readonly place = toSignal(
    this.router.events.pipe(
      filter((event): event is NavigationEnd => event instanceof NavigationEnd),
      map(event => coursePlaceOf(event.urlAfterRedirects)),
    ),
    { initialValue: coursePlaceOf(this.router.url) },
  );

  /** Courses of the student, named as the old picker named them (dates for homonyms). */
  protected readonly courses = computed(() => {
    this.i18n.lang();
    return courseSwitcherNames(this.i18n, this.format, this.courseAccounting.courses());
  });

  /**
   * The course in view: the one in the path or in `?course=`; without one (Billetera opened from
   * the menu, before the page settles on its course) the one opened last, then the first.
   */
  protected readonly current = computed(() => {
    const courses = this.courses();
    const asked = this.place()?.courseId ?? lastAccessedCourseId();
    return courses.find(course => course.id === asked) ?? courses[0];
  });

  /** Level comes from Roadmap; coins and lives from the balances the store keeps fresh. */
  private readonly levelResource = inject(StudentProgressService).ownLevelResource(
    () => this.current()?.id,
  );
  // ponytail: 1 while Roadmap has not answered, as the economy page does (`level ?? 1`).
  protected readonly level = computed(() =>
    this.levelResource.hasValue() ? (this.levelResource.value()?.level ?? 1) : 1,
  );
  private readonly balance = computed(() => {
    const id = this.current()?.id;
    return this.balances.hasValue()
      ? this.balances.value().courses.find(course => course.courseId === id)
      : undefined;
  });
  protected readonly lives = computed(() => this.balance()?.lives ?? null);
  protected readonly coins = computed(() => this.balance()?.coins ?? null);

  protected readonly labels = computed((): Partial<GenericCoursePillLabels> => {
    this.i18n.lang();
    return {
      level: this.i18n.t('courseSwitcher.pill.level'),
      lives: count => this.i18n.t('courseSwitcher.pill.lives', { count }),
      coins: count => this.i18n.t('courseSwitcher.pill.coins', { count }),
      switchCourse: this.i18n.t('courseSwitcher.pill.switchCourse'),
    };
  });

  protected toggle(): void {
    this.open.update(open => !open);
  }

  /** Closes the menu; with `restoreFocus`, focus goes back to the pill. */
  protected close(restoreFocus = false): void {
    if (!this.open()) return;
    this.open.set(false);
    if (restoreFocus) this.host.nativeElement.querySelector('button')?.focus();
  }

  protected onDocumentClick(event: Event): void {
    if (!this.host.nativeElement.contains(event.target as Node)) this.close();
  }

  protected pick(courseId: string): void {
    this.close(true);
    const place = this.place();
    if (!place || courseId === this.current()?.id) return;
    // The picked course is the one opened last: Billetera, Tienda and the rest open it next time.
    recordCourseAccess(courseId);
    if (place.kind === 'market') {
      void this.router.navigate([
        '/courses',
        courseId,
        'market',
        ...(place.section ? [place.section] : []),
      ]);
      return;
    }
    void this.router.navigate([], {
      // Another course is no longer the one of the challenge the student came from.
      queryParams: { course: courseId, returnTo: null, row: null },
      queryParamsHandling: 'merge',
    });
  }
}
