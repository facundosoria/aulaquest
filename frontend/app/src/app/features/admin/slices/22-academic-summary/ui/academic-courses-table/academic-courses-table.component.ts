import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericDropdown,
  GenericMenuItem,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { AcademicCourseRow } from '../../data-access/academic-summary.models';

@Component({
  selector: 'app-academic-courses-table',
  standalone: true,
  imports: [GenericTable, GenericTableCell, GenericDropdown, TPipe],
  templateUrl: './academic-courses-table.component.html',
  styleUrl: './academic-courses-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AcademicCoursesTableComponent {
  private readonly i18n = inject(I18nPort);

  readonly courses = input.required<AcademicCourseRow[]>();
  readonly sortKey = input<string>('courseName');
  readonly sortDirection = input<'asc' | 'desc'>('asc');

  readonly sortChange = output<{ key: string; direction: 'asc' | 'desc' }>();
  readonly viewDetail = output<AcademicCourseRow>();

  protected readonly menuItems = computed<GenericMenuItem[]>(() => [
    {
      id: 'detail',
      label: this.i18n.t('admin.academicSummary.table.viewDetail'),
    },
  ]);

  protected readonly columns = computed<GenericTableColumn[]>(() => [
    {
      key: 'courseName',
      header: this.i18n.t('admin.academicSummary.table.course'),
      sortable: true,
      align: 'left',
    },
    {
      key: 'activeStudents',
      header: this.i18n.t('admin.academicSummary.table.activeStudents'),
      sortable: true,
      align: 'right',
    },
    {
      key: 'approvalRate',
      header: this.i18n.t('admin.academicSummary.table.approvalRate'),
      sortable: true,
      align: 'right',
    },
    {
      key: 'failureRate',
      header: this.i18n.t('admin.academicSummary.table.failureRate'),
      sortable: true,
      align: 'right',
    },
    {
      key: 'promotionRate',
      header: this.i18n.t('admin.academicSummary.table.promotionRate'),
      sortable: true,
      align: 'right',
    },
    {
      key: 'dropoutRate',
      header: this.i18n.t('admin.academicSummary.table.dropoutRate'),
      sortable: true,
      align: 'right',
    },
    {
      key: 'lateSubmissions',
      header: this.i18n.t('admin.academicSummary.table.lateSubmissions'),
      sortable: true,
      align: 'right',
    },
    {
      key: 'actions',
      header: this.i18n.t('admin.academicSummary.table.actions'),
      sortable: false,
      align: 'right',
      width: '60px',
    },
  ]);

  protected onSort(event: { key: string; direction: 'asc' | 'desc' }): void {
    this.sortChange.emit(event);
  }

  protected onAction(course: AcademicCourseRow, actionId: string): void {
    if (actionId === 'detail') {
      this.viewDetail.emit(course);
    }
  }

  protected formatPct(value: number | string | null | undefined): string {
    return value !== null && value !== undefined ? `${value}%` : '—';
  }
}
