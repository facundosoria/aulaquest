import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { NEVER, of, type Observable } from 'rxjs';
import { GenericPagination } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { RegionalFormatService } from '../../../../core/format';
import { PAGE_SIZE } from '../../../../core/pagination';
import { MiniProfileService } from '../../../../core/services/mini-profile.service';
import type { ModeratorRow } from '../../data-access/cohort-moderators.store';
import { ModeratorsHistoryTableComponent } from './moderators-history-table.component';

const UUID = '0b6f5c2e-7d1a-4c3b-9e8f-1a2b3c4d5e6f';

function row(overrides: Partial<ModeratorRow> = {}): ModeratorRow {
  return {
    id: 'm-1',
    studentUserId: 's-1',
    assignedByUserId: 't-1',
    assignedAt: '2026-10-01T10:00:00Z',
    expiresAt: null,
    revokedAt: null,
    revokedByUserId: null,
    reason: 'Helpful',
    revocationReason: null,
    active: true,
    studentName: 'Ana Perez',
    status: 'active',
    ...overrides,
  };
}

describe('ModeratorsHistoryTableComponent', () => {
  let fixture: ComponentFixture<ModeratorsHistoryTableComponent>;
  let host: HTMLElement;
  let requested: ModeratorRow[];
  let reassigned: ModeratorRow[];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ModeratorsHistoryTableComponent],
      providers: [
        provideFakeI18n({ 'community.moderators.table.actionsFor': 'Actions for {{ name }}' }),
        {
          provide: MiniProfileService,
          useValue: {
            get: (id: string): Observable<unknown> =>
              id === 't-1'
                ? of({ id, firstNames: 'Laura', lastNames: 'Gomez' })
                : id === 't-2'
                  ? of({ id, firstNames: 'Mario', lastNames: 'Diaz' })
                  : NEVER,
          },
        },
        {
          provide: RegionalFormatService,
          useValue: { dateTime: (v: string): string => `dt:${v}` },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ModeratorsHistoryTableComponent);
    host = fixture.nativeElement as HTMLElement;
    requested = [];
    reassigned = [];
    fixture.componentInstance.revokeRequested.subscribe((r: ModeratorRow) => requested.push(r));
    fixture.componentInstance.reassignRequested.subscribe((r: ModeratorRow) => reassigned.push(r));
  });

  function render(rows: ModeratorRow[], canManage = true, loading = false): void {
    fixture.componentRef.setInput('rows', rows);
    fixture.componentRef.setInput('canManage', canManage);
    fixture.componentRef.setInput('loading', loading);
    fixture.detectChanges();
  }

  const text = (): string => host.textContent ?? '';
  const trigger = (): HTMLButtonElement | null =>
    host.querySelector<HTMLButtonElement>('generic-dropdown button');

  it('renders a labelled table with a header per column', () => {
    render([row()]);

    expect(host.querySelector('table')).not.toBeNull();
    for (const key of ['student', 'assignedBy', 'assignedAt', 'expiresAt', 'status', 'reason']) {
      expect(text()).toContain(`community.moderators.table.${key}`);
    }
  });

  it('shows a translated fallback instead of the raw id when the student name is unknown', () => {
    render([row({ studentName: null, studentUserId: UUID })]);

    expect(text()).toContain('community.moderators.table.unknownStudent');
    expect(text()).not.toContain(UUID);
  });

  it('shows the no-expiry text and the formatted date', () => {
    render([row()]);
    expect(text()).toContain('community.moderators.table.noExpiry');
    expect(text()).toContain('dt:2026-10-01T10:00:00Z');
  });

  it('shows each status as visible text', () => {
    render([
      row({ id: 'a', status: 'active' }),
      row({ id: 'b', status: 'revoked', active: false }),
      row({ id: 'c', status: 'expired', active: false }),
    ]);

    expect(text()).toContain('community.moderators.status.active');
    expect(text()).toContain('community.moderators.status.revoked');
    expect(text()).toContain('community.moderators.status.expired');
  });

  it('shows the revocation reason and when it was revoked', () => {
    render([
      row({
        status: 'revoked',
        active: false,
        revocationReason: 'Misconduct',
        revokedAt: '2026-10-05T10:00:00Z',
        revokedByUserId: 't-2',
      }),
    ]);

    expect(text()).toContain('Misconduct');
    expect(text()).toContain('community.moderators.table.revokedByLabel');
    expect(text()).toContain('dt:2026-10-05T10:00:00Z');
  });

  it('resolves the teacher names for assigned by and revoked by', () => {
    render([
      row({
        status: 'revoked',
        active: false,
        revokedAt: '2026-10-05T10:00:00Z',
        revokedByUserId: 't-2',
      }),
    ]);

    expect(text()).toContain('Laura Gomez');
    expect(text()).toContain('Mario Diaz');
  });

  it('names who assigned and who revoked with the names the backend sends', () => {
    render([
      row({
        assignedByUserId: 't-9',
        assignedByName: 'Prof. Rodriguez',
        status: 'revoked',
        active: false,
        revokedAt: '2026-10-05T10:00:00Z',
        revokedByUserId: 't-8',
        revokedByName: 'Gestor UTN',
      }),
    ]);

    expect(text()).toContain('Prof. Rodriguez');
    expect(text()).toContain('Gestor UTN');
  });

  /** Opens the ⋮ of the only row with actions and picks the option with that label key. */
  function pick(key: string): void {
    trigger()!.click();
    fixture.detectChanges();
    Array.from(document.querySelectorAll<HTMLElement>('[role="menuitem"]'))
      .find(el => el.textContent?.includes(key))!
      .click();
  }

  it('offers reassign on a revoked or expired row and emits the row', () => {
    const revoked = row({ id: 'b', status: 'revoked', active: false });
    render([revoked]);

    pick('community.moderators.table.reassign');

    expect(reassigned).toEqual([revoked]);
    expect(requested).toEqual([]);

    render([row({ id: 'c', status: 'expired', active: false })]);
    expect(host.querySelectorAll('generic-dropdown').length).toBe(1);
  });

  it('does not offer reassign while the same student has an active assignment', () => {
    render([row({ id: 'a' }), row({ id: 'b', status: 'revoked', active: false })]);

    expect(host.querySelectorAll('generic-dropdown').length).toBe(1);
    trigger()!.click();
    fixture.detectChanges();
    const labels = Array.from(document.querySelectorAll('[role="menuitem"]')).map(el =>
      el.textContent?.trim(),
    );
    expect(labels).toEqual(['community.moderators.table.revoke']);
  });

  it('offers revoke only on active rows and emits the row', () => {
    const active = row({ id: 'a' });
    render([active, row({ id: 'b', studentUserId: 's-2', status: 'revoked', active: false })]);

    expect(host.querySelectorAll('generic-dropdown').length).toBe(2);
    expect(trigger()?.getAttribute('aria-label')).toContain('Ana Perez');

    trigger()!.click();
    fixture.detectChanges();
    const option = Array.from(document.querySelectorAll<HTMLElement>('[role="menuitem"]')).find(
      el => el.textContent?.includes('community.moderators.table.revoke'),
    )!;
    option.click();

    expect(requested).toEqual([active]);
  });

  it('hides the actions when the user cannot revoke', () => {
    render([row()], false);

    expect(host.querySelector('generic-dropdown')).toBeNull();
  });

  it('names the columns in the order the three tabs share: date and person first', () => {
    render([row()]);

    const headers = Array.from(host.querySelectorAll('table.tpi-data thead th')).map(th =>
      th.textContent?.trim(),
    );
    expect(headers.slice(0, 3)).toEqual([
      'community.moderators.table.assignedAt',
      'community.moderators.table.student',
      'community.moderators.table.assignedBy',
    ]);
  });

  it('passes the sorted column on to the host, which asks the backend for it', () => {
    const sorts: unknown[] = [];
    fixture.componentInstance.sortChange.subscribe(sort => sorts.push(sort));
    render([row()]);

    const header = Array.from(host.querySelectorAll<HTMLElement>('table.tpi-data thead th')).find(
      th => th.textContent?.includes('community.moderators.table.student'),
    );
    header?.querySelector<HTMLButtonElement>('button')?.click();

    expect(sorts).toEqual([{ key: 'student', direction: 'asc' }]);
  });

  it('keeps the pager under the table even when every row fits on one page', () => {
    fixture.componentRef.setInput('total', 1);
    render([row()]);

    expect(host.querySelector('generic-pagination')).not.toBeNull();
  });

  it('counts every page in the pager and passes the picked page on', () => {
    const pages: number[] = [];
    fixture.componentInstance.pageChange.subscribe(page => pages.push(page));
    fixture.componentRef.setInput('total', 23);
    render([row()]);

    expect(host.querySelector('generic-pagination')?.textContent).toContain('23');
    host.querySelector<HTMLButtonElement>('generic-pagination button[aria-label*="2"]')?.click();
    expect(pages).toEqual([1]);
  });

  function sizeTrigger(): HTMLElement {
    const trigger = host.querySelector<HTMLElement>(
      'generic-pagination.pagination .tpi-pager-size .tpi-select-trigger',
    );
    if (!trigger) throw new Error('Page size select not rendered');
    return trigger;
  }

  function sizeOptions(): HTMLElement[] {
    return [...host.querySelectorAll<HTMLElement>('generic-pagination.pagination [role="option"]')];
  }

  it('offers the dense page sizes and passes the picked one on', () => {
    const sizes: number[] = [];
    fixture.componentInstance.pageSizeChange.subscribe(size => sizes.push(size));
    fixture.componentRef.setInput('total', 23);
    render([row()]);
    const pager = fixture.debugElement.query(By.directive(GenericPagination))
      .componentInstance as GenericPagination;

    expect(pager.pageSizeOptions()).toEqual([20, 50]);
    expect(sizeTrigger().getAttribute('aria-label')).toContain('common.pagination.pageSize');
    expect(sizeTrigger().textContent).toContain('20');

    sizeTrigger().click();
    fixture.detectChanges();
    const options = sizeOptions();
    expect(options.slice(0, 2).map(option => option.textContent?.trim())).toEqual(['20', '50']);
    expect(options.length).toBe(3);

    options[1].click();
    fixture.detectChanges();

    expect(sizes).toEqual([50]);
  });

  it('shows a busy skeleton while loading and no table', () => {
    render([], true, true);

    expect(host.querySelector('[aria-busy="true"]')).not.toBeNull();
    expect(host.querySelector('generic-skeleton')).not.toBeNull();
    expect(host.querySelector('table')).toBeNull();
  });

  it('keeps the rows on screen while refreshing instead of swapping in the skeleton', () => {
    render([row()], true, true);

    expect(host.querySelector('table')).not.toBeNull();
    expect(host.querySelector('generic-skeleton')).toBeNull();
  });

  it('returns undefined for a table row that is not on the page', () => {
    render([row()]);
    const component = fixture.componentInstance as unknown as {
      itemOf(r: { id: string }): ModeratorRow | undefined;
    };

    expect(component.itemOf({ id: 'missing' })).toBeUndefined();
    expect(component.itemOf({ id: 'm-1' })?.studentName).toBe('Ana Perez');
  });

  it('shows the empty state when there is no history', () => {
    render([]);

    expect(host.querySelector('generic-empty-state')).not.toBeNull();
    expect(text()).toContain('community.moderators.table.emptyTitle');
  });

  it('paginates 20 rows per page', () => {
    render(
      Array.from({ length: PAGE_SIZE.dense + 2 }, (_, i) =>
        row({ id: `m-${i}`, studentName: `S${i}` }),
      ),
    );

    expect(host.querySelectorAll('tbody tr').length).toBe(PAGE_SIZE.dense);
    expect(host.querySelector('generic-pagination')).not.toBeNull();
  });
});
