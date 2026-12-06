import { ChangeDetectionStrategy, Component, inject, input, output } from '@angular/core';

import { GenericContentCard } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';
import { VisionColorPipe } from '../../../../core/a11y/vision-color.pipe';
import { courseTermLabel } from '../../../courses/data-access/course-term';
import { StudentCourse } from '../../../courses/data-access/student-courses.models';

/**
 * One enrolled course of the harbor dock, drawn like the cards of My courses. The card opens the
 * course roadmap; a modified click keeps the browser default (new tab) on the same address.
 */
@Component({
  selector: 'app-harbor-course-card',
  standalone: true,
  imports: [GenericContentCard, VisionColorPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-content-card
      [headingLevel]="3"
      [title]="course().name"
      [subtitle]="period()"
      [color]="(course().color | visionColor) ?? 'var(--tpi-primary)'"
      cover
      [href]="'/roadmap/play/' + course().id + '?from=harbor'"
      (opened)="open($event)"
    />
  `,
  styles: `
    :host {
      display: block;
    }
  `,
})
export class HarborCourseCardComponent {
  private readonly i18n = inject(I18nPort);

  /** Enrolled course to render. */
  readonly course = input.required<StudentCourse>();

  /** Emits the course id when the user enters its roadmap. */
  readonly opened = output<string>();

  protected period(): string {
    return courseTermLabel(this.course().startDate, this.course().endDate, this.i18n);
  }

  protected open(event: MouseEvent): void {
    if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) {
      return;
    }
    event.preventDefault();
    this.opened.emit(this.course().id);
  }
}
