import { HttpResourceRef } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { elementOf, textOf } from '../../../../../../testing/dom.testing';
import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import {
  TermsAuditEntry,
  TermsAuditFilters,
  TermsAuditPage,
} from '../../data-access/admin-terms.model';
import { AdminTermsService } from '../../data-access/admin-terms.service';
import { TermsAuditComponent } from './terms-audit.component';

interface Asked {
  filters: TermsAuditFilters;
  page: number;
  size: number;
}

const ADMIN = { id: 'a1', name: 'Ada Admin', email: 'usuario49@example.com' };
const STUDENT = { id: 's1', name: 'Sol Alumna', email: 'usuario50@example.com' };

function entry(patch: Partial<TermsAuditEntry> = {}): TermsAuditEntry {
  return {
    id: 'e1',
    occurredAt: '2026-10-21T15:30:00Z',
    action: 'VERSION_SCHEDULED',
    actorType: 'ADMIN',
    actor: ADMIN,
    user: null,
    versionId: 'v-id-1',
    versionCode: 'v1.0.4',
    details: null,
    ...patch,
  };
}

function pageOf(entries: TermsAuditEntry[], total = entries.length): TermsAuditPage {
  return { content: entries, page: 0, size: 10, totalElements: total, totalPages: 1 };
}

async function create(initial: TermsAuditPage | undefined = pageOf([entry()])): Promise<{
  fixture: ComponentFixture<TermsAuditComponent>;
  asked: () => Asked | undefined;
  value: ReturnType<typeof signal<TermsAuditPage | undefined>>;
  failure: ReturnType<typeof signal<unknown>>;
  reload: ReturnType<typeof vi.fn>;
}> {
  const value = signal<TermsAuditPage | undefined>(initial);
  let query: () => Asked | undefined = () => undefined;
  const failure = signal<unknown>(undefined);
  const reload = vi.fn(() => true);
  await TestBed.configureTestingModule({
    imports: [TermsAuditComponent],
    providers: [
      provideFakeI18n(),
      provideSystemSettingsTesting(),
      {
        provide: AdminTermsService,
        useValue: {
          auditResource: (
            q: () => Asked | undefined,
          ): HttpResourceRef<TermsAuditPage | undefined> => {
            query = q;
            return {
              value: () => (q() ? value() : undefined),
              isLoading: () => false,
              error: () => failure(),
              reload,
            } as unknown as HttpResourceRef<TermsAuditPage | undefined>;
          },
        },
      },
    ],
  }).compileComponents();
  const fixture = TestBed.createComponent(TermsAuditComponent);
  fixture.detectChanges();
  return { fixture, asked: () => query(), value, failure, reload };
}

function page(fixture: ComponentFixture<TermsAuditComponent>): {
  open: { set: (open: boolean) => void };
  setAction: (value: string) => void;
  setRole: (value: string) => void;
  setText: (key: 'version' | 'user', value: string) => void;
  setDate: (key: 'from' | 'to', value: string) => void;
  clearFilters: () => void;
} {
  return fixture.componentInstance as never;
}

function open(fixture: ComponentFixture<TermsAuditComponent>): void {
  page(fixture).open.set(true);
  fixture.detectChanges();
}

describe('TermsAuditComponent', () => {
  afterEach(() => vi.useRealTimers());

  it('offers a retry when the audit cannot be loaded, and reads it again', async () => {
    const { fixture, failure, reload } = await create();
    open(fixture);

    failure.set(new Error('down'));
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.textContent).toContain('admin.legalTerms.audit.loadError');
    const retry = Array.from(root.querySelectorAll('button')).find(
      button => button.textContent?.trim() === 'common.actions.retry',
    );
    expect(retry).toBeDefined();

    retry!.click();

    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('asks for nothing while it is closed, and for the first page once opened', async () => {
    const { fixture, asked } = await create();
    expect(asked()).toBeUndefined();

    open(fixture);

    expect(asked()).toEqual({
      filters: { action: '', version: '', user: '', role: '', from: '', to: '' },
      page: 0,
      size: 20,
    });
  });

  it('shows each movement with what happened, the version, who did it and when', async () => {
    const { fixture } = await create(
      pageOf([
        entry(),
        entry({
          id: 'e2',
          action: 'ACCEPTED_EARLY',
          actorType: 'USER',
          actor: STUDENT,
          user: STUDENT,
          versionCode: 'v1.0.4',
        }),
      ]),
    );
    open(fixture);

    const rows = Array.from(elementOf(fixture).querySelectorAll('.event'));
    expect(rows).toHaveLength(2);
    expect(rows[0].textContent).toContain('admin.legalTerms.audit.actions.VERSION_SCHEDULED');
    expect(rows[0].textContent).toContain('v1.0.4');
    expect(rows[0].textContent).toContain('Ada Admin (usuario49@example.com)');
    expect(rows[0].textContent).toContain('21/10/2026');
    // A person acting on their own acceptance is named once, not "about themselves".
    expect(rows[1].textContent).toContain('Sol Alumna (usuario50@example.com)');
    expect(rows[1].textContent).not.toContain('admin.legalTerms.audit.about');
  });

  it('says it was the platform when nobody asked, and whose acceptance it concerned', async () => {
    const { fixture } = await create(
      pageOf([
        entry({
          action: 'EARLY_ACCEPTANCE_VOIDED',
          actorType: 'SYSTEM',
          actor: null,
          user: STUDENT,
        }),
      ]),
    );
    open(fixture);

    const row = elementOf(fixture).querySelector('.event');
    expect(row?.textContent).toContain('admin.legalTerms.audit.system');
    expect(row?.textContent).toContain('admin.legalTerms.audit.about');
  });

  it('names a draft as a draft, never by the start of its id', async () => {
    const { fixture } = await create(
      pageOf([
        entry({ action: 'VERSION_DRAFT_CREATED', versionCode: null, versionId: 'abcdef1234' }),
      ]),
    );
    open(fixture);

    expect(textOf(fixture)).toContain('admin.legalTerms.audit.draftOf');
    expect(textOf(fixture)).not.toContain('abcdef12');
  });

  it('never shows the start of an account id when the person has no name or email', async () => {
    const { fixture } = await create(
      pageOf([entry({ actor: { id: 'zyxwvu9876', name: null, email: null } })]),
    );
    open(fixture);

    expect(textOf(fixture)).toContain('admin.legalTerms.audit.unknownUser');
    expect(textOf(fixture)).not.toContain('zyxwvu98');
  });

  it('is read-only: a movement has nothing to edit or delete', async () => {
    const { fixture } = await create(pageOf([entry(), entry({ id: 'e2' })]));
    open(fixture);

    expect(elementOf(fixture).querySelectorAll('.event button, .event a')).toHaveLength(0);
  });

  it('filters by action at once, and goes back to the first page', async () => {
    const { fixture, asked } = await create(pageOf([entry()], 35));
    open(fixture);

    page(fixture).setAction('REJECTED');
    fixture.detectChanges();

    expect(asked()?.filters.action).toBe('REJECTED');
    expect(asked()?.page).toBe(0);
  });

  it('filters by role at once, and the clear button takes the role away too', async () => {
    const { fixture, asked } = await create(pageOf([entry()], 35));
    open(fixture);

    page(fixture).setRole('GESTOR');
    fixture.detectChanges();

    expect(asked()?.filters.role).toBe('GESTOR');
    expect(asked()?.page).toBe(0);

    page(fixture).clearFilters();
    fixture.detectChanges();

    expect(asked()?.filters.role).toBe('');
  });

  it('offers every role next to the action, with an option for all of them', async () => {
    const { fixture } = await create(pageOf([entry()]));
    open(fixture);

    const selects = Array.from(elementOf(fixture).querySelectorAll('.filters generic-select'));
    expect(selects).toHaveLength(2);
    expect(Array.from(selects[1].querySelectorAll('option')).map(option => option.value)).toEqual([
      '',
      'STUDENT',
      'PROFESSOR',
      'GESTOR',
      'ADMIN',
    ]);
  });

  it('reads the open log again on its own, and asks nothing while it is closed', async () => {
    vi.useFakeTimers();
    const { fixture, reload } = await create();

    vi.advanceTimersByTime(10_000);
    expect(reload).not.toHaveBeenCalled();

    open(fixture);
    vi.advanceTimersByTime(10_000);
    expect(reload).toHaveBeenCalledOnce();
  });

  it('leaves a later page and a filter being typed alone, so no row shifts under the reader', async () => {
    vi.useFakeTimers();
    const { fixture, reload } = await create();
    open(fixture);

    (fixture.componentInstance as unknown as { page: { set: (page: number) => void } }).page.set(1);
    vi.advanceTimersByTime(10_000);
    expect(reload).not.toHaveBeenCalled();

    // Back on the first page, a filter typed right before the next tick is still resting at it.
    (fixture.componentInstance as unknown as { page: { set: (page: number) => void } }).page.set(0);
    vi.advanceTimersByTime(9_900);
    page(fixture).setText('user', 'so');
    vi.advanceTimersByTime(200);
    expect(reload).not.toHaveBeenCalled();
  });

  it('waits for the typing to rest before filtering by version or person', async () => {
    vi.useFakeTimers();
    const { fixture, asked } = await create();
    open(fixture);

    page(fixture).setText('user', 'so');
    page(fixture).setText('user', 'sol');
    fixture.detectChanges();
    expect(asked()?.filters.user).toBe('');

    vi.advanceTimersByTime(400);
    fixture.detectChanges();
    expect(asked()?.filters.user).toBe('sol');
  });

  it('filters by dates and clears every filter from one button', async () => {
    const { fixture, asked } = await create();
    open(fixture);
    expect(elementOf(fixture).querySelector('.clear')).toBeNull();

    page(fixture).setDate('from', '2026-10-01');
    page(fixture).setDate('to', '2026-10-31');
    fixture.detectChanges();
    expect(asked()?.filters).toMatchObject({ from: '2026-10-01', to: '2026-10-31' });

    elementOf(fixture).querySelector<HTMLButtonElement>('.clear button')?.click();
    fixture.detectChanges();

    expect(asked()?.filters).toEqual({
      action: '',
      version: '',
      user: '',
      role: '',
      from: '',
      to: '',
    });
    expect(elementOf(fixture).querySelector('.clear')).toBeNull();
  });

  it('opens with "Hasta" on today, which asks for the whole log and is not a filter', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 10, 3, 10, 0));
    const { fixture, asked } = await create();
    open(fixture);
    const dates = (): HTMLInputElement[] =>
      Array.from(elementOf(fixture).querySelectorAll<HTMLInputElement>('input[type="date"]'));

    expect(dates().map(input => input.value)).toEqual(['', '2026-11-03']);
    expect(asked()?.filters.to).toBe('');
    expect(elementOf(fixture).querySelector('.clear')).toBeNull();

    page(fixture).setDate('to', '2026-11-01');
    fixture.detectChanges();
    expect(asked()?.filters.to).toBe('2026-11-01');

    page(fixture).clearFilters();
    fixture.detectChanges();
    expect(dates()[1].value).toBe('2026-11-03');
    expect(asked()?.filters.to).toBe('');
  });

  it('shows the pager only once there is more than a page', async () => {
    const { fixture, value } = await create(pageOf([entry()], 20));
    open(fixture);
    expect(elementOf(fixture).querySelector('generic-pagination')).toBeNull();

    value.set(pageOf([entry()], 21));
    fixture.detectChanges();

    expect(elementOf(fixture).querySelector('generic-pagination')).toBeTruthy();
  });

  it('says so when no movement matches', async () => {
    const { fixture } = await create(pageOf([]));
    open(fixture);

    expect(elementOf(fixture).querySelector('generic-empty-state')).toBeTruthy();
  });

  it('spells out the dates of a launch, and the way an account was created', async () => {
    const { fixture } = await create(
      pageOf([
        entry({
          details: 'effective_from=2026-10-26T00:00:00Z; enforcement_date=2026-11-02T00:00:00Z',
        }),
        entry({ id: 'e2', details: 'effective_from=2026-10-26T00:00:00Z; enforcement_date=none' }),
        entry({ id: 'e3', action: 'ACCEPTED', details: 'sign-up' }),
        entry({ id: 'e5', action: 'ACCEPTED', details: 'backfill' }),
        entry({ id: 'e4', action: 'VERSION_RETIRED', details: 'replaced by v1.0.5' }),
      ]),
    );
    open(fixture);

    const details = Array.from(elementOf(fixture).querySelectorAll('.details')).map(node =>
      node.textContent?.trim(),
    );
    expect(details).toEqual([
      'admin.legalTerms.audit.details.launch',
      'admin.legalTerms.audit.details.launchNoDeadline',
      'admin.legalTerms.audit.details.signUp',
      'admin.legalTerms.audit.details.backfill',
      'admin.legalTerms.audit.details.replaced',
    ]);
  });
});
