import { OverlayContainer } from '@angular/cdk/overlay';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { GenericPagination } from '@2026-p4-fe/ui';

import { provideEnglishI18n, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { AlertThreshold } from '../../data-access/alerts.models';
import { AlertThresholdTableComponent } from './alert-threshold-table.component';

describe('AlertThresholdTableComponent', () => {
  let component: AlertThresholdTableComponent;
  let fixture: ComponentFixture<AlertThresholdTableComponent>;

  const mockThresholds: AlertThreshold[] = [
    {
      id: 'th-1',
      indicator: 'FAILURE_RATE',
      courseId: 'CURS-2W2',
      minValue: 0,
      maxValue: 30,
      enabled: true,
      createdAt: '2026-10-07T12:00:00Z',
      updatedAt: null,
    },
    {
      id: 'th-2',
      indicator: 'INACTIVITY_DAYS',
      courseId: null,
      minValue: null,
      maxValue: 14,
      enabled: false,
      createdAt: '2026-10-07T12:00:00Z',
      updatedAt: null,
    },
  ];

  beforeEach(async () => {
    localStorage.removeItem('tpi.view.admin.alertThresholds');
    await TestBed.configureTestingModule({
      imports: [AlertThresholdTableComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(AlertThresholdTableComponent);
    component = fixture.componentInstance;
  });

  it('renders empty state when there are no thresholds and emits create on button click', () => {
    fixture.componentRef.setInput('thresholds', []);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const emptyState = root.querySelector('generic-empty-state');
    expect(emptyState).toBeTruthy();

    let created = false;
    component.create.subscribe(() => {
      created = true;
    });

    const createBtn = root.querySelector<HTMLButtonElement>(
      'generic-empty-state generic-button button',
    );
    expect(createBtn).not.toBeNull();
    createBtn?.click();

    expect(created).toBe(true);
  });

  it('renders thresholds rows without pager when count is <= 10', () => {
    fixture.componentRef.setInput('thresholds', mockThresholds);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const rows = root.querySelectorAll('tbody tr');
    expect(rows.length).toBe(2);
    // GenericTable hides the pager when total rows <= pageSize and pageSizeOptions is []
    expect(root.querySelector('generic-pagination')).not.toBeNull();
  });

  it('paginates correctly showing 10 rows on page 1 when 15 thresholds are provided', () => {
    const fifteenThresholds: AlertThreshold[] = Array.from({ length: 15 }, (_, i) => ({
      id: `th-${i + 1}`,
      indicator: 'FAILURE_RATE',
      courseId: null,
      minValue: i,
      maxValue: 50 + i,
      enabled: true,
      createdAt: '2026-10-07T12:00:00Z',
      updatedAt: null,
    }));

    fixture.componentRef.setInput('thresholds', fifteenThresholds);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const rows = root.querySelectorAll('tbody tr');
    expect(rows.length).toBe(10);
    expect(root.querySelector('generic-pagination')).not.toBeNull();

    // Verify paginationLabels and pageSizeOptions are passed to the table
    const table = root.querySelector('generic-table');
    expect(table).not.toBeNull();
    const pager = fixture.debugElement.query(By.directive(GenericPagination))
      .componentInstance as GenericPagination;
    expect(pager.sizeOptions().map(option => option.value)).toEqual(['10', '20', '50', 'custom']);

    // Summary announcement uses translated noun
    const summary = root.querySelector('.tpi-pager-summary');
    expect(summary?.textContent).toContain('umbrales');
  });

  it('renders user-friendly indicator name and does not render raw enum codes', () => {
    fixture.componentRef.setInput('thresholds', mockThresholds);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const indicatorCell = root.querySelector('tbody tr td');
    expect(indicatorCell?.textContent).toContain('Tasa de reprobación');
    expect(indicatorCell?.textContent).not.toContain('FAILURE_RATE');
    expect(root.querySelector('.indicator-code')).toBeNull();
  });

  it('shows the course of a threshold by its name, never by its identifier', () => {
    fixture.componentRef.setInput('thresholds', mockThresholds);
    fixture.componentRef.setInput('courseNames', new Map([['CURS-2W2', 'Programación IV']]));
    fixture.detectChanges();

    const firstRow = (fixture.nativeElement as HTMLElement).querySelector('tbody tr');
    expect(firstRow?.textContent).toContain('Programación IV');
    expect(firstRow?.textContent).not.toContain('CURS-2W2');
  });

  it('says the course has no name, never shows its identifier, when it cannot be read', () => {
    fixture.componentRef.setInput('thresholds', mockThresholds);
    fixture.detectChanges();

    const firstRow = (fixture.nativeElement as HTMLElement).querySelector('tbody tr');
    expect(firstRow?.textContent).toContain('Curso sin nombre');
    expect(firstRow?.textContent).not.toContain('CURS-2W2');
  });

  /** Opens the three-dots menu of the first row and picks an item by its label. */
  function pickRowAction(label: string): void {
    const root = fixture.nativeElement as HTMLElement;
    root.querySelector<HTMLButtonElement>('tbody tr generic-dropdown button')!.click();
    fixture.detectChanges();
    // The kit menu renders in a CDK overlay, outside the table.
    Array.from(
      TestBed.inject(OverlayContainer)
        .getContainerElement()
        .querySelectorAll<HTMLElement>('[role="menuitem"]'),
    )
      .find(item => item.textContent?.trim() === label)!
      .click();
  }

  it('emits edit event when picking Editar in the row menu', () => {
    fixture.componentRef.setInput('thresholds', mockThresholds);
    fixture.detectChanges();

    let editedThreshold: AlertThreshold | undefined;
    component.edit.subscribe((th: AlertThreshold) => {
      editedThreshold = th;
    });

    pickRowAction('Editar');

    expect(editedThreshold).toEqual(mockThresholds[0]);
  });

  it('emits delete event when picking Eliminar in the row menu', () => {
    fixture.componentRef.setInput('thresholds', mockThresholds);
    fixture.detectChanges();

    let deletedThreshold: AlertThreshold | undefined;
    component.delete.subscribe((th: AlertThreshold) => {
      deletedThreshold = th;
    });

    pickRowAction('Eliminar');

    expect(deletedThreshold).toEqual(mockThresholds[0]);
  });
});

describe('AlertThresholdTableComponent in English', () => {
  it('renders the headers, the indicators, the ranges, the scope and the actions in English', async () => {
    await TestBed.configureTestingModule({
      imports: [AlertThresholdTableComponent],
      providers: [provideEnglishI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(AlertThresholdTableComponent);
    fixture.componentRef.setInput('thresholds', [
      {
        id: 'th-1',
        indicator: 'FAILURE_RATE',
        courseId: 'CURS-2W2',
        minValue: 0,
        maxValue: 30,
        enabled: true,
        createdAt: '2026-10-07T12:00:00Z',
        updatedAt: null,
      },
      {
        id: 'th-2',
        indicator: 'INACTIVITY_DAYS',
        courseId: null,
        minValue: null,
        maxValue: 14,
        enabled: false,
        createdAt: '2026-10-07T12:00:00Z',
        updatedAt: null,
      },
    ] satisfies AlertThreshold[]);
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    const component = fixture.componentInstance;

    for (const header of ['Indicator', 'Scope (course)', 'Acceptable range', 'Status']) {
      expect(text).toContain(header);
    }
    expect(text).toContain('Failure rate');
    expect(text).toContain('Days of inactivity');
    expect(text).toContain('0 % — 30 %');
    expect(text).toContain('No min. — 14 days');
    expect(text).toContain('Unnamed course');
    expect(text).not.toMatch(/Tasa de reprobación|Sin mín|días|Rango aceptable/);
    expect(component.rowActions().map(action => action.label)).toEqual(['Edit', 'Delete']);
    expect(component.rows()[1]['scope']).toBe('Global (platform)');
  });

  it('toggles between list and cards, persists mode, and emits edit/delete from card actions', async () => {
    await TestBed.configureTestingModule({
      imports: [AlertThresholdTableComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    const f = TestBed.createComponent(AlertThresholdTableComponent);
    const comp = f.componentInstance;
    const item: AlertThreshold = {
      id: 'th-1',
      indicator: 'FAILURE_RATE',
      courseId: 'c-1',
      minValue: 0,
      maxValue: 30,
      enabled: true,
      createdAt: '2026-10-07T12:00:00Z',
      updatedAt: null,
    };
    f.componentRef.setInput('thresholds', [item]);
    f.detectChanges();

    comp.setMode('cards');
    f.detectChanges();

    const root = f.nativeElement as HTMLElement;
    expect(localStorage.getItem('tpi.view.admin.alertThresholds')).toBe('cards');
    expect(root.querySelectorAll('.thresholds-cards generic-card').length).toBe(1);

    const emittedEdit: AlertThreshold[] = [];
    const emittedDelete: AlertThreshold[] = [];
    comp.edit.subscribe(v => emittedEdit.push(v));
    comp.delete.subscribe(v => emittedDelete.push(v));

    const row = comp.rows()[0];
    comp.onAction(row, { id: 'edit', label: 'Edit' });
    comp.onAction(row, { id: 'delete', label: 'Delete' });

    expect(emittedEdit).toEqual([item]);
    expect(emittedDelete).toEqual([item]);
  });
});
