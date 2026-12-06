import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { GenericPagination } from '@2026-p4-fe/ui';
import { describe, expect, it } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import { PAGE_SIZE_OPTIONS } from '../../../../../../core/pagination';
import type { FunctionHistoryRow } from '../../data-access/function-history-rows';
import { SearchableSelectComponent } from '../../../../../../shared/ui/searchable-select/searchable-select.component';
import { FunctionHistoryTableComponent } from './function-history-table.component';

const row = (index: number, overrides: Partial<FunctionHistoryRow> = {}): FunctionHistoryRow => {
  const padded = String(index).padStart(2, '0');
  return {
    id: `general:2026-11-10T10:00:00Z:CHANGED:${padded}`,
    changedAt: '2026-11-10T13:30:00Z',
    effectiveAt: null,
    change: `Change ${padded}`,
    detail: `Detail ${padded}`,
    reason: `Reason ${padded}`,
    scope: 'general',
    author: `Author ${padded}`,
    ...overrides,
  };
};

describe('FunctionHistoryTableComponent', () => {
  let fixture: ComponentFixture<FunctionHistoryTableComponent>;
  let component: FunctionHistoryTableComponent;
  let host: HTMLElement;

  const courseOptions = [
    { value: 'c1', label: 'Algebra' },
    { value: 'c2', label: 'Programming' },
  ];

  function setup(inputs: Record<string, unknown> = {}): void {
    TestBed.configureTestingModule({
      imports: [FunctionHistoryTableComponent],
      providers: [
        provideFakeI18n({
          'admin.llm.functionPage.historyTable.reason': 'Motivo: {{ reason }}',
          'admin.llm.functionPage.historyAllCourses': 'Historial de la organización',
          'admin.llm.functionPage.historyTable.titleCourse': 'Historial de {{ course }}',
          'admin.llm.functionPage.historyTable.searchPlaceholder': 'Buscar un curso…',
          'admin.llm.functionPage.historyTable.clearCourse':
            'Quitar el filtro de curso y ver el historial de la organización',
          'admin.llm.policy.history.effective': 'Effective from {{ date }}',
        }),
        provideSystemSettingsTesting(),
      ],
    });
    fixture = TestBed.createComponent(FunctionHistoryTableComponent);
    component = fixture.componentInstance;
    host = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('courseOptions', courseOptions);
    for (const [key, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(key, value);
    }
    fixture.detectChanges();
  }

  const text = (): string => (host.textContent ?? '').replace(/\s+/g, ' ').trim();

  it('renders rows with formatted date, effective date, reason, scope labels, and author', () => {
    setup({
      rows: [
        row(1, {
          scope: 'general',
          effectiveAt: '2026-11-20T15:45:00Z',
          reason: 'Schedule off',
        }),
        row(2, {
          id: 'course:2026-11-09T10:00:00Z:CHANGED:0',
          scope: 'course',
          reason: '',
        }),
      ],
    });

    expect(host.querySelector('generic-table')).not.toBeNull();
    expect(host.querySelectorAll('tbody tr').length).toBe(2);
    expect(text()).toContain('10/11/2026 10:30');
    expect(text()).toContain('Change 01');
    expect(text()).toContain('Detail 01 · Effective from 20/11/2026 12:45');
    expect(text()).toContain('Schedule off');
    expect(host.querySelector('.detail-reason')?.textContent?.trim()).toBe('Motivo: Schedule off');
    expect(text()).toContain('admin.llm.functionPage.sourceGeneral');
    expect(text()).toContain('admin.llm.functionPage.course');
    expect(text()).toContain('Author 01');
    expect(host.querySelectorAll('.detail-reason').length).toBe(1);
    expect(host.querySelectorAll('generic-pagination').length).toBe(1);
    expect(host.querySelector('app-searchable-select label')?.textContent?.trim()).toBe(
      'admin.llm.functionPage.historyCourseLabel',
    );
    expect(host.querySelector('.history-description')).toBeNull();
    expect(host.querySelector('h2.history-title')?.classList.contains('card-title')).toBe(true);
  });

  it('renders the empty state when there are no rows and neither loading nor error', () => {
    setup({ rows: [] });

    expect(host.querySelector('generic-empty-state')).not.toBeNull();
    expect(text()).toContain('admin.llm.functionPage.historyTable.emptyTitle');
    expect(text()).toContain('admin.llm.functionPage.historyTable.emptyDescription');
    expect(host.querySelector('generic-table')).toBeNull();
  });

  it('uses emptyDescription instead of the default empty description when provided', () => {
    setup({
      rows: [],
      emptyDescription: 'Este curso no tiene una excepción propia.',
    });

    expect(host.querySelector('generic-empty-state')).not.toBeNull();
    expect(text()).toContain('admin.llm.functionPage.historyTable.emptyTitle');
    expect(text()).toContain('Este curso no tiene una excepción propia.');
    expect(text()).not.toContain('admin.llm.functionPage.historyTable.emptyDescription');

    fixture.componentRef.setInput('emptyDescription', '');
    fixture.detectChanges();
    expect(text()).toContain('admin.llm.functionPage.historyTable.emptyDescription');
  });

  it('renders an info callout above the table when notice is non-empty and rows are present', () => {
    const noticeText =
      'Este curso no tiene una excepción propia: sigue la configuración de la organización.';
    setup({
      rows: [row(1)],
      notice: noticeText,
    });

    const callout = host.querySelector('generic-callout[tone="info"]');
    const table = host.querySelector('generic-table');
    expect(callout).not.toBeNull();
    expect(table).not.toBeNull();
    expect(callout?.textContent?.trim()).toContain(noticeText);
    expect(
      Boolean(callout!.compareDocumentPosition(table!) & Node.DOCUMENT_POSITION_FOLLOWING),
    ).toBe(true);

    fixture.componentRef.setInput('notice', '   ');
    fixture.detectChanges();
    expect(host.querySelector('generic-callout[tone="info"]')).toBeNull();
  });

  it('renders the info notice with an empty state, and hides it while loading or on full error', () => {
    const noticeText = 'Este curso no tiene una excepción propia.';
    setup({ rows: [], notice: noticeText });

    expect(host.querySelector('generic-callout[tone="info"]')?.textContent).toContain(noticeText);
    expect(host.querySelector('generic-empty-state')).not.toBeNull();

    fixture.componentRef.setInput('loading', true);
    fixture.detectChanges();
    expect(host.querySelector('generic-callout[tone="info"]')).toBeNull();

    fixture.componentRef.setInput('loading', false);
    fixture.componentRef.setInput('error', true);
    fixture.detectChanges();
    expect(host.querySelector('app-error-state')).not.toBeNull();
    expect(host.querySelector('generic-callout[tone="info"]')).toBeNull();
  });

  it('renders a skeleton while loading', () => {
    setup({ loading: true, rows: [row(1)] });

    expect(host.querySelector('generic-skeleton')).not.toBeNull();
    expect(host.querySelector('.history-body')?.getAttribute('aria-busy')).toBe('true');
    expect(host.querySelector('generic-table')).toBeNull();
  });

  it('renders app-error-state with retry when error is true and there are no rows', () => {
    setup({ error: true, rows: [] });
    let retried = 0;
    component.retry.subscribe(() => retried++);

    const errorState = host.querySelector('app-error-state');
    expect(errorState).not.toBeNull();
    expect(host.querySelector('generic-callout')).toBeNull();
    errorState?.querySelector<HTMLButtonElement>('button')?.click();

    expect(retried).toBe(1);
  });

  it('renders a danger callout with retry above the table when error is true and rows exist', () => {
    setup({ error: true, rows: [row(1)] });
    let retried = 0;
    component.retry.subscribe(() => retried++);

    const callout = host.querySelector('generic-callout');
    expect(callout).not.toBeNull();
    expect(host.querySelector('app-error-state')).toBeNull();
    expect(host.querySelector('generic-table')).not.toBeNull();
    callout?.querySelector<HTMLButtonElement>('button')?.click();

    expect(retried).toBe(1);
  });

  it('shows the organization title by default and the selected course title when a course is set', () => {
    setup({ rows: [row(1)] });

    const heading = (): string | undefined =>
      host.querySelector('h2.history-title')?.textContent?.trim();
    const caption = (): string | undefined =>
      host.querySelector('generic-table caption')?.textContent?.trim();

    expect(heading()).toBe('Historial de la organización');
    expect(caption()).toBe('Historial de la organización');

    fixture.componentRef.setInput('courseId', 'c1');
    fixture.detectChanges();

    expect(heading()).toBe('Historial de Algebra');
    expect(caption()).toBe('Historial de Algebra');

    fixture.componentRef.setInput('courseId', '');
    fixture.detectChanges();

    expect(heading()).toBe('Historial de la organización');
  });

  it('offers only course options with the search placeholder, and clearing emits empty string', () => {
    setup({ rows: [row(1)] });
    const emitted: string[] = [];
    component.courseIdChange.subscribe(id => emitted.push(id));

    const picker = fixture.debugElement.query(By.directive(SearchableSelectComponent));
    const instance = picker.componentInstance as SearchableSelectComponent;
    expect(instance.options().map(option => option.value)).toEqual(['c1', 'c2']);
    expect(instance.options().some(option => option.value === '')).toBe(false);

    const input = host.querySelector<HTMLInputElement>('app-searchable-select input')!;
    expect(input.placeholder).toBe('Buscar un curso…');

    picker.triggerEventHandler('valueChange', 'c1');
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.detectChanges();

    input.click();
    fixture.detectChanges();
    input.value = '';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab' }));
    fixture.detectChanges();

    expect(emitted).toEqual(['c1', '']);
  });

  it('shows a clear button only with a course selected, and it returns to the organization', () => {
    setup({ rows: [row(1)] });
    const emitted: string[] = [];
    component.courseIdChange.subscribe(id => emitted.push(id));
    const clear = (): HTMLButtonElement | null =>
      host.querySelector<HTMLButtonElement>('.history-clear-course button');

    expect(clear()).toBeNull();

    fixture.componentRef.setInput('courseId', 'c1');
    fixture.detectChanges();
    expect(clear()?.getAttribute('aria-label')).toBe(
      'Quitar el filtro de curso y ver el historial de la organización',
    );

    clear()!.click();
    expect(emitted).toEqual(['']);
  });

  it('paginates rows and resets page to 0 when courseId or rows change', () => {
    const many = Array.from({ length: 12 }, (_, idx) => row(idx + 1));
    setup({ rows: many, pageSize: 5 });

    expect(host.querySelectorAll('tbody tr').length).toBe(5);
    expect(text()).toContain('Change 01');
    expect(text()).not.toContain('Change 06');

    host
      .querySelector<HTMLButtonElement>(
        'generic-pagination button[aria-label="common.pagination.next"]',
      )
      ?.click();
    fixture.detectChanges();

    expect(component.page()).toBe(1);
    expect(text()).toContain('Change 06');
    expect(text()).not.toContain('Change 01');

    fixture.componentRef.setInput('courseId', 'c1');
    fixture.detectChanges();
    expect(component.page()).toBe(0);
    expect(text()).toContain('Change 01');

    fixture.debugElement.query(By.css('generic-pagination')).triggerEventHandler('pageChange', 2);
    fixture.detectChanges();
    expect(component.page()).toBe(2);
    expect(text()).toContain('Change 11');

    fixture.componentRef.setInput('rows', [...many]);
    fixture.detectChanges();
    expect(component.page()).toBe(2);

    fixture.componentRef.setInput(
      'rows',
      Array.from({ length: 7 }, (_, idx) => row(idx + 20)),
    );
    fixture.detectChanges();
    expect(component.page()).toBe(0);
    expect(text()).toContain('Change 20');
  });

  it('offers shared list page size options and resets the page to 0 when the size changes', () => {
    setup({ rows: Array.from({ length: 60 }, (_, idx) => row(idx + 1)) });
    const pagination = fixture.debugElement.query(By.css('generic-pagination'));
    expect((pagination.componentInstance as GenericPagination).pageSizeOptions()).toEqual(
      PAGE_SIZE_OPTIONS.list,
    );

    pagination.triggerEventHandler('pageChange', 2);
    fixture.detectChanges();
    expect(component.page()).toBe(2);

    pagination.triggerEventHandler('pageSizeChange', 20);
    fixture.detectChanges();
    expect(component.page()).toBe(0);
    expect(host.querySelectorAll('tbody tr').length).toBe(20);
  });
});
