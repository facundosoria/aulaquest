import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericCard, GenericDropdown, GenericMenuItem } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { AcademicCourseRow } from '../../data-access/academic-summary.models';

@Component({
  selector: 'app-academic-course-card',
  standalone: true,
  imports: [GenericCard, GenericDropdown, TPipe],
  templateUrl: './academic-course-card.component.html',
  styleUrl: './academic-course-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AcademicCourseCardComponent {
  private readonly i18n = inject(I18nPort);

  readonly course = input.required<AcademicCourseRow>();
  readonly viewDetail = output<AcademicCourseRow>();

  protected readonly menuItems = computed<GenericMenuItem[]>(() => [
    {
      id: 'detail',
      label: this.i18n.t('admin.academicSummary.table.viewDetail'),
    },
  ]);

  protected onAction(actionId: string): void {
    if (actionId === 'detail') {
      this.viewDetail.emit(this.course());
    }
  }

  protected formatPct(value: number | null): string {
    return value !== null ? `${value}%` : '—';
  }
}
