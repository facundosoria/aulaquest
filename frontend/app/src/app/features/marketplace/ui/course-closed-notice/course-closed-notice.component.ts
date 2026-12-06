import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericCallout } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';

/** Who reads the notice: students buy, professors publish and edit. */
export type CourseClosedAudience = 'student' | 'professor';

/**
 * Presentational notice shown when Courses archived the course, so its market is
 * read-only (US-1037). It says it in text, never only with a color or an icon, and
 * announces itself politely to assistive technology.
 */
@Component({
  selector: 'app-course-closed-notice',
  imports: [GenericCallout, TPipe],
  template: `
    <div role="status">
      <generic-callout
        tone="warning"
        [live]="false"
        [title]="'marketplace.errors.closedNotice.title' | t"
      >
        <p>{{ message() }}</p>
      </generic-callout>
    </div>
  `,
  styleUrl: './course-closed-notice.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseClosedNoticeComponent {
  private readonly i18n = inject(I18nPort);

  readonly audience = input<CourseClosedAudience>('student');

  protected readonly message = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`marketplace.errors.closedNotice.${this.audience()}`);
  });
}
