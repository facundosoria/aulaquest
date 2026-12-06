import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { NEVER } from 'rxjs';
import { vi } from 'vitest';

import { RegionalFormatService } from '../../../../../core/format';
import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';
import { MiniProfileService } from '../../../../../core/services/mini-profile.service';
import { ToastService } from '../../../../../core/services/toast.service';
import {
  CohortModeratorsStore,
  type ModeratorFieldErrors,
  type ModeratorRow,
} from '../../../data-access/cohort-moderators.store';
import type { CohortMe, CohortPermissions } from '../../../data-access/community.models';
import { CommunityStore } from '../../../data-access/community.store';
import { ModeratorAssignDrawerComponent } from '../../../ui/moderator-assign-drawer/moderator-assign-drawer.component';
import { ModeratorRevokeConfirmComponent } from '../../../ui/moderator-revoke-confirm/moderator-revoke-confirm.component';
import { ModeratorsHistoryTableComponent } from '../../../ui/moderators-history-table/moderators-history-table.component';
import { ModeratorsPanelComponent } from './moderators-panel.component';

const me = (canAssignModerators = true): CohortMe => ({
  userId: 'u-1',
  cohortId: 'cohort-1',
  cohortRole: 'PROFESSOR',
  isCohortModerator: false,
  isReadOnly: false,
  permissions: { canAssignModerators } as CohortPermissions,
});

const ROW = { id: 'm-1', studentUserId: 's-1', studentName: 'Ana Perez' } as ModeratorRow;

describe('ModeratorsPanelComponent', () => {
  let fixture: ComponentFixture<ModeratorsPanelComponent>;
  let host: HTMLElement;
  let communityStore: CommunityStore;
  let canAssign: ReturnType<typeof signal<boolean>>;
  let loading: ReturnType<typeof signal<boolean>>;
  let loadError: ReturnType<typeof signal<string | null>>;
  let fieldErrors: ReturnType<typeof signal<ModeratorFieldErrors>>;
  let actionError: ReturnType<typeof signal<string | null>>;
  let studentsError: ReturnType<typeof signal<string | null>>;
  let store: {
    canAssign: typeof canAssign;
    loading: typeof loading;
    saving: ReturnType<typeof signal<boolean>>;
    loadError: typeof loadError;
    rows: ReturnType<typeof signal<readonly ModeratorRow[]>>;
    studentOptions: ReturnType<typeof signal<{ value: string; label: string }[]>>;
    fieldErrors: typeof fieldErrors;
    actionError: typeof actionError;
    studentsError: typeof studentsError;
    load: ReturnType<typeof vi.fn>;
    searchStudents: ReturnType<typeof vi.fn>;
    assign: ReturnType<typeof vi.fn>;
    revoke: ReturnType<typeof vi.fn>;
    clearFieldErrors: ReturnType<typeof vi.fn>;
    total: ReturnType<typeof signal<number>>;
    page: ReturnType<typeof signal<number>>;
    pageSize: ReturnType<typeof signal<number>>;
    search: ReturnType<typeof signal<string>>;
    status: ReturnType<typeof signal<string | null>>;
    activeStudentIds: ReturnType<typeof signal<ReadonlySet<string>>>;
    setSearch: ReturnType<typeof vi.fn>;
    setStatus: ReturnType<typeof vi.fn>;
    setSort: ReturnType<typeof vi.fn>;
    selectPage: ReturnType<typeof vi.fn>;
    setPageSize: ReturnType<typeof vi.fn>;
  };
  let toast: { success: ReturnType<typeof vi.fn>; dismiss: ReturnType<typeof vi.fn> };

  beforeEach(async () => {
    canAssign = signal(true);
    loading = signal(false);
    loadError = signal<string | null>(null);
    fieldErrors = signal<ModeratorFieldErrors>({});
    actionError = signal<string | null>(null);
    studentsError = signal<string | null>(null);
    store = {
      canAssign,
      loading,
      saving: signal(false),
      loadError,
      rows: signal<readonly ModeratorRow[]>([]),
      studentOptions: signal([{ value: 's-1', label: 'Ana Perez' }]),
      fieldErrors,
      actionError,
      studentsError,
      load: vi.fn(),
      searchStudents: vi.fn(),
      assign: vi.fn(() => Promise.resolve(true)),
      revoke: vi.fn(() => Promise.resolve(true)),
      clearFieldErrors: vi.fn(),
      total: signal(0),
      page: signal(0),
      pageSize: signal(10),
      search: signal(''),
      status: signal<string | null>(null),
      activeStudentIds: signal<ReadonlySet<string>>(new Set()),
      setSearch: vi.fn(),
      setStatus: vi.fn(),
      setSort: vi.fn(),
      selectPage: vi.fn(),
      setPageSize: vi.fn(),
    };
    let toastCount = 0;
    toast = { success: vi.fn(() => `toast-${++toastCount}`), dismiss: vi.fn() };

    TestBed.configureTestingModule({
      imports: [ModeratorsPanelComponent],
      providers: [
        provideFakeI18n({
          'core.helpHint.trigger': 'Ayuda: {{ topic }}',
          'community.help.moderators.title': 'Moderadores',
        }),
        provideRouter([]),
        { provide: ToastService, useValue: toast },
        { provide: MiniProfileService, useValue: { get: (): typeof NEVER => NEVER } },
        { provide: RegionalFormatService, useValue: { dateTime: (v: string): string => v } },
      ],
    });
    TestBed.overrideComponent(ModeratorsPanelComponent, {
      set: { providers: [{ provide: CohortModeratorsStore, useValue: store }] },
    });
    await TestBed.compileComponents();

    communityStore = TestBed.inject(CommunityStore);
    communityStore.setCohortId('cohort-1');
    communityStore.setMe(me());
    communityStore.setLoading(false);

    fixture = TestBed.createComponent(ModeratorsPanelComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  function render(): void {
    fixture.detectChanges();
  }

  function drawer(): ModeratorAssignDrawerComponent {
    return fixture.debugElement.query(By.directive(ModeratorAssignDrawerComponent))
      .componentInstance as ModeratorAssignDrawerComponent;
  }

  function confirm(): ModeratorRevokeConfirmComponent {
    return fixture.debugElement.query(By.directive(ModeratorRevokeConfirmComponent))
      .componentInstance as ModeratorRevokeConfirmComponent;
  }

  function table(): ModeratorsHistoryTableComponent {
    return fixture.debugElement.query(By.directive(ModeratorsHistoryTableComponent))
      .componentInstance as ModeratorsHistoryTableComponent;
  }

  function assignButton(): HTMLButtonElement {
    const button = host.querySelector<HTMLButtonElement>('button[genericButton][data-assign]');
    if (!button) throw new Error('Assign button not rendered');
    return button;
  }

  it('explains moderators from a help button beside the intro of the tab', () => {
    render();

    const trigger = host.querySelector<HTMLButtonElement>(
      'app-community-moderation-intro app-help-hint button[aria-haspopup]',
    );
    expect(trigger?.getAttribute('aria-label')).toBe('Ayuda: Moderadores');
  });

  it('has no heading of its own: the tab of the moderation screen names it', () => {
    render();

    expect(host.querySelector('generic-title')).toBeNull();
    expect(host.querySelectorAll('[role="heading"][aria-level="1"]').length).toBe(0);
  });

  it('never touches the endpoints nor offers to assign without the permission', () => {
    canAssign.set(false);
    communityStore.setMe(me(false));
    render();

    expect(host.querySelector('button[genericButton][data-assign]')).toBeNull();
    expect(store.load).not.toHaveBeenCalled();
  });

  it('loads once on init with the permission and offers to assign', () => {
    render();

    expect(store.load).toHaveBeenCalledTimes(1);
    expect(host.querySelector('app-community-moderation-intro')?.textContent).toContain(
      'community.moderators.page.subtitle',
    );
    expect(assignButton().textContent).toContain('community.moderators.page.assignButton');
  });

  it('marks the content busy while the store loads', () => {
    loading.set(true);
    render();

    expect(host.querySelector('.moderators-content')?.getAttribute('aria-busy')).toBe('true');
    expect(table().loading()).toBe(true);
  });

  it('keeps the same table node while the store refreshes after the first load', () => {
    store.rows.set([ROW]);
    render();
    const before = host.querySelector('table');
    expect(before).not.toBeNull();

    loading.set(true);
    render();

    expect(host.querySelector('table')).toBe(before);
    expect(host.querySelector('generic-skeleton')).toBeNull();
  });

  it('shows the load error with this screen copy, a retry, and no empty table', () => {
    loadError.set('community.errors.load.server');
    render();

    const callout = host.querySelector('generic-callout[tone="danger"]')?.textContent ?? '';
    expect(callout).toContain('community.moderators.page.loadError.description');
    expect(callout).not.toContain('community.errors.load.server');
    expect(host.querySelector('app-community-moderators-history-table')).toBeNull();
    expect(host.querySelector('generic-empty-state')).toBeNull();
    host.querySelector<HTMLButtonElement>('generic-callout button')?.click();
    expect(store.load).toHaveBeenCalledTimes(2);
  });

  it('lets the table revoke only when the caller can assign', () => {
    render();
    expect(table().canManage()).toBe(true);
  });

  describe('assign', () => {
    it('opens the drawer from the trigger', () => {
      render();
      expect(drawer().open()).toBe(false);

      assignButton().click();
      fixture.detectChanges();

      expect(drawer().open()).toBe(true);
    });

    it('passes the student options and the server errors down', () => {
      fieldErrors.set({ student: 'community.errors.field.student' });
      actionError.set('community.errors.assign.server');
      render();

      expect(drawer().studentOptions()).toEqual([{ value: 's-1', label: 'Ana Perez' }]);
      expect(drawer().serverErrors()).toEqual({ student: 'community.errors.field.student' });
      expect(drawer().actionError()).toBe('community.errors.assign.server');
    });

    it('shows a failed student search in the drawer when there is no other error', () => {
      studentsError.set('community.errors.load.unavailable');
      render();

      expect(drawer().actionError()).toBe('community.errors.load.unavailable');
    });

    it('keeps the action error over the student search error', () => {
      actionError.set('community.errors.assign.server');
      studentsError.set('community.errors.load.unavailable');
      render();

      expect(drawer().actionError()).toBe('community.errors.assign.server');
    });

    it('forwards what the drawer searches to the store', () => {
      render();

      drawer().studentSearch.emit('ana');

      expect(store.searchStudents).toHaveBeenCalledWith('ana');
    });

    it('closes the drawer and toasts when the assignment succeeds', async () => {
      render();
      assignButton().click();
      fixture.detectChanges();

      drawer().submitted.emit({ studentUserId: 's-1' });
      await fixture.whenStable();
      fixture.detectChanges();

      expect(store.assign).toHaveBeenCalledWith({ studentUserId: 's-1' });
      expect(drawer().open()).toBe(false);
      expect(toast.success).toHaveBeenCalledWith('community.moderators.page.toast.assigned');
    });

    it('keeps the drawer open and silent when the assignment fails', async () => {
      store.assign.mockResolvedValue(false);
      render();
      assignButton().click();
      fixture.detectChanges();

      drawer().submitted.emit({ studentUserId: 's-1' });
      await fixture.whenStable();
      fixture.detectChanges();

      expect(drawer().open()).toBe(true);
      expect(toast.success).not.toHaveBeenCalled();
    });

    it('drops the server errors when the user edits', () => {
      render();
      drawer().edited.emit();
      expect(store.clearFieldErrors).toHaveBeenCalled();
    });
  });

  describe('filters', () => {
    function statusSelect(): HTMLSelectElement {
      return host.querySelector<HTMLSelectElement>('generic-select.moderators-status select')!;
    }

    it('offers the search field first and the status select after it, like the other tabs', () => {
      render();

      const bar = host.querySelector('app-community-moderation-filters .filters');
      expect(bar?.firstElementChild?.tagName).toBe('GENERIC-SEARCH-FIELD');
      expect([...statusSelect().options].map(option => option.value)).toEqual([
        '',
        'ACTIVE',
        'REVOKED',
        'EXPIRED',
      ]);
    });

    it('asks the backend for the status picked in the select, and for every one when cleared', () => {
      render();

      statusSelect().value = 'REVOKED';
      statusSelect().dispatchEvent(new Event('change'));
      statusSelect().value = '';
      statusSelect().dispatchEvent(new Event('change'));

      expect(store.setStatus.mock.calls).toEqual([['REVOKED'], [null]]);
    });

    it('asks the backend for the sorted column and for the page picked in the pager', () => {
      store.rows.set([{ ...ROW, status: 'active' }]);
      store.total.set(23);
      render();

      table().sortChange.emit({ key: 'student', direction: 'asc' });
      table().pageChange.emit(2);

      expect(store.setSort).toHaveBeenCalledWith('STUDENT', 'ASC');
      expect(store.selectPage).toHaveBeenCalledWith(2);
      expect(table().total()).toBe(23);
    });

    it('asks the backend for the page size picked in the pager', () => {
      store.rows.set([{ ...ROW, status: 'active' }]);
      store.total.set(23);
      render();

      table().pageSizeChange.emit(20);

      expect(store.setPageSize).toHaveBeenCalledWith(20);
    });

    it('passes the active students of the whole cohort to the table', () => {
      store.rows.set([{ ...ROW, status: 'revoked' }]);
      store.activeStudentIds.set(new Set(['s-1']));
      render();

      expect([...(table().activeStudentIds() ?? [])]).toEqual(['s-1']);
    });

    it('shows an empty state that clears the filters when nothing matches them', () => {
      store.status.set('EXPIRED');
      render();

      expect(host.querySelector('app-community-moderators-history-table')).toBeNull();
      host.querySelector<HTMLButtonElement>('generic-empty-state button')?.click();

      expect(store.setStatus).toHaveBeenCalledWith(null);
    });
  });

  describe('reassign', () => {
    it('opens the drawer with the student and the reason of the past assignment', () => {
      render();
      table().reassignRequested.emit({
        ...ROW,
        status: 'revoked',
        reason: 'Moderador del parcial',
      });
      fixture.detectChanges();

      expect(drawer().open()).toBe(true);
      expect(drawer().prefill()).toEqual({
        student: { value: 's-1', label: 'Ana Perez' },
        reason: 'Moderador del parcial',
      });
    });

    it('opens a new assignment without the data of the last reassignment', () => {
      render();
      table().reassignRequested.emit({ ...ROW, status: 'revoked' });
      fixture.detectChanges();
      drawer().open.set(false);
      fixture.detectChanges();

      assignButton().click();
      fixture.detectChanges();

      expect(drawer().open()).toBe(true);
      expect(drawer().prefill()).toBeNull();
    });
  });

  describe('revoke', () => {
    function request(): void {
      table().revokeRequested.emit(ROW);
      fixture.detectChanges();
    }

    it('opens the confirmation for the chosen student', () => {
      render();
      expect(confirm().open()).toBe(false);

      request();

      expect(confirm().open()).toBe(true);
      expect(confirm().studentName()).toBe('Ana Perez');
    });

    it('revokes with the reason and closes with a toast on success', async () => {
      render();
      request();

      confirm().confirmed.emit('left the course');
      await fixture.whenStable();
      fixture.detectChanges();

      expect(store.revoke).toHaveBeenCalledWith('s-1', 'left the course');
      expect(confirm().open()).toBe(false);
      expect(toast.success).toHaveBeenCalledWith('community.moderators.page.toast.revoked');
    });

    it('returns the focus to the assign trigger after a successful revoke', async () => {
      render();
      request();
      (document.activeElement as HTMLElement | null)?.blur();

      confirm().confirmed.emit('left the course');
      await fixture.whenStable();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(document.activeElement).toBe(assignButton());
    });

    it('leaves the dialog open and silent when the revocation fails', async () => {
      store.revoke.mockResolvedValue(false);
      render();
      request();

      confirm().confirmed.emit('left the course');
      await fixture.whenStable();
      fixture.detectChanges();

      expect(confirm().open()).toBe(true);
      expect(toast.success).not.toHaveBeenCalled();
    });

    it('forgets the target when cancelled', () => {
      render();
      request();

      confirm().cancelled.emit();
      fixture.detectChanges();

      expect(confirm().studentName()).toBeNull();
    });

    it('drops the server errors when the user edits', () => {
      render();
      confirm().edited.emit();
      expect(store.clearFieldErrors).toHaveBeenCalled();
    });
  });

  it('dismisses the toasts it opened when the tab is left', async () => {
    render();
    assignButton().click();
    fixture.detectChanges();
    drawer().submitted.emit({ studentUserId: 's-1' });
    await fixture.whenStable();
    table().revokeRequested.emit(ROW);
    fixture.detectChanges();
    confirm().confirmed.emit('why');
    await fixture.whenStable();

    fixture.destroy();

    expect(toast.dismiss).toHaveBeenCalledWith('toast-1');
    expect(toast.dismiss).toHaveBeenCalledWith('toast-2');
  });
});
