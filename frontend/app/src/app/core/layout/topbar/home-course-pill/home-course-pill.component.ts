import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  signal,
} from '@angular/core';

import { GenericButtonStyle, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../i18n';
import { ALL_COURSES, HomeCourseFilterService } from '../../home-course-filter.service';

/**
 * Course filter of the professor home in the topbar: drawn like the kit's course pill with no level,
 * lives or coins, at the width of its menu of «Todos los cursos» plus the professor's courses.
 * ponytail: local copy because generic-course-pill cannot fill a width with the chevron at the
 * edge; switch to the kit pill if it gains that option.
 */
@Component({
  selector: 'app-home-course-pill',
  imports: [GenericButtonStyle, GenericIcon, TPipe],
  templateUrl: './home-course-pill.component.html',
  // Same menu as the student's pill, with a fixed-width menu.
  styleUrls: [
    '../student-course-pill/student-course-pill.component.css',
    './home-course-pill.component.css',
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '(document:click)': 'onDocumentClick($event)',
    '(document:keydown.escape)': 'close(true)',
  },
})
export class HomeCoursePillComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  protected readonly filter = inject(HomeCourseFilterService);

  protected readonly open = signal(false);
  protected readonly currentId = computed(() => this.filter.selected() ?? ALL_COURSES);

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

  protected pick(id: string): void {
    this.close(true);
    this.filter.pick(id);
  }
}
