import { HttpResourceRef } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { elementOf, textOf } from '../../../../../../testing/dom.testing';
import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../../core/services/toast.service';
import { FillDrawerHeightDirective } from '../../../../../../core/ui/fill-drawer-height/fill-drawer-height.directive';
import {
  AdminTermsVersion,
  emptySections,
  LegalSettings,
} from '../../data-access/admin-terms.model';
import { AdminTermsService } from '../../data-access/admin-terms.service';
import { LegalTermsPageComponent } from './legal-terms-page.component';
import { disclosureStates } from '../../../../../../testing/disclosure.testing';

interface FakeResource<T> {
  value: () => T | undefined;
  set: (value: T) => void;
  /** Puts the read in error: like Angular's httpResource, `value()` throws from then on. */
  fail: (error: unknown) => void;
  hasValue: () => boolean;
  isLoading: () => boolean;
  error: () => unknown;
  reload: ReturnType<typeof vi.fn>;
}

function fakeResource<T>(initial: T | undefined): FakeResource<T> {
  const state = signal(initial);
  const error = signal<unknown>(undefined);
  return {
    value: (): T | undefined => {
      if (error()) {
        throw new Error('Resource is currently in an error state', { cause: error() });
      }
      return state();
    },
    set: (next: T) => state.set(next),
    fail: (next: unknown) => error.set(next),
    hasValue: () => !error() && state() !== undefined,
    isLoading: () => false,
    error: () => error(),
    reload: vi.fn(() => true),
  };
}

/** A `date` value (`YYYY-MM-DD`) `days` from right now, formatted like the component's own helper. */
function inputDaysFromNow(days: number): string {
  const date = new Date();
  date.setUTCDate(date.getUTCDate() + days);
  const pad = (n: number): string => String(n).padStart(2, '0');
  return `${date.getUTCFullYear()}-${pad(date.getUTCMonth() + 1)}-${pad(date.getUTCDate())}`;
}

/**
 * Same as `inputDaysFromNow`, but on the UTC calendar - how `effectiveFrom` is stored and
 * sent - rounded up a day whenever `iso` isn't already UTC midnight, mirroring the
 * production rounding for the one version whose `effectiveFrom` isn't admin-picked.
 */
function utcInputDaysAfter(iso: string, days: number): string {
  const date = new Date(iso);
  const hadTimeOfDay =
    date.getUTCHours() !== 0 ||
    date.getUTCMinutes() !== 0 ||
    date.getUTCSeconds() !== 0 ||
    date.getUTCMilliseconds() !== 0;
  date.setUTCHours(0, 0, 0, 0);
  date.setUTCDate(date.getUTCDate() + days + (hadTimeOfDay ? 1 : 0));
  return date.toISOString().slice(0, 10);
}

const DRAFT: AdminTermsVersion = {
  id: 'd1',
  versionCode: 'v1.0.5',
  status: 'DRAFT',
  sections: emptySections(),
  changeSummary: { es: 'Resumen borrador' },
  effectiveFrom: null,
  enforcementDate: null,
};

/** A draft that has no code yet: it gets one when it is scheduled. */
const CODELESS: AdminTermsVersion = { ...DRAFT, id: 'd9', versionCode: undefined };

const ACTIVE: AdminTermsVersion = {
  id: 'a1',
  versionCode: 'v1',
  status: 'ACTIVE',
  sections: {
    ...emptySections(),
    STUDENT: { es: 'Texto vigente para estudiantes' },
  },
  changeSummary: { es: 'Resumen vigente' },
  effectiveFrom: '2026-01-01T00:00:00Z',
  enforcementDate: null,
};

const SCHEDULED: AdminTermsVersion = {
  id: 's1',
  versionCode: 'v9',
  status: 'SCHEDULED',
  sections: emptySections(),
  changeSummary: { es: 'Resumen programado' },
  effectiveFrom: '2026-04-01T00:00:00Z',
  enforcementDate: null,
};

function fakeAdminTermsService(
  versions: AdminTermsVersion[],
  settings: LegalSettings = { minDaysBetweenVersions: 15, fallbackLocale: 'es' },
): {
  service: AdminTermsService;
  versionsResource: FakeResource<AdminTermsVersion[]>;
  settingsResource: FakeResource<LegalSettings>;
} {
  const versionsResource = fakeResource(versions);
  const settingsResource = fakeResource(settings);
  const service = {
    versionsResource: (): HttpResourceRef<AdminTermsVersion[] | undefined> =>
      versionsResource as unknown as HttpResourceRef<AdminTermsVersion[] | undefined>,
    settingsResource: (): HttpResourceRef<LegalSettings | undefined> =>
      settingsResource as unknown as HttpResourceRef<LegalSettings | undefined>,
    // The audit panel is closed here, so it never asks: an idle resource is all it needs.
    auditResource: (): unknown => fakeResource(undefined),
    // create/update/schedule/cancel mirror the real endpoints' actual (mostly empty) bodies
    // (201 with just { id }, and three 204/200-with-no-body replies) - saveDraft()/etc. never
    // read these values, only their next/error lifecycle, same as the real service.
    create: vi.fn(() => of({ id: 'new1' })),
    update: vi.fn(() => of(undefined)),
    schedule: vi.fn(() => of(undefined)),
    cancel: vi.fn(() => of(undefined)),
    deleteDraft: vi.fn(() => of(undefined)),
    updateSettings: vi.fn(() => of(settings)),
  } as unknown as AdminTermsService;
  return { service, versionsResource, settingsResource };
}

async function createFixture(
  versions: AdminTermsVersion[],
  settings?: LegalSettings,
): Promise<{
  fixture: ComponentFixture<LegalTermsPageComponent>;
  service: AdminTermsService;
  versionsResource: FakeResource<AdminTermsVersion[]>;
  settingsResource: FakeResource<LegalSettings>;
}> {
  const { service, versionsResource, settingsResource } = fakeAdminTermsService(versions, settings);
  await TestBed.configureTestingModule({
    imports: [LegalTermsPageComponent],
    providers: [
      provideFakeI18n(),
      provideSystemSettingsTesting(),
      { provide: AdminTermsService, useValue: service },
    ],
  }).compileComponents();
  const fixture = TestBed.createComponent(LegalTermsPageComponent);
  fixture.detectChanges();
  return { fixture, service, versionsResource, settingsResource };
}

describe('LegalTermsPageComponent load failure', () => {
  it('offers a retry when the versions cannot be loaded, and reads them again', async () => {
    const { fixture, versionsResource } = await createFixture([]);

    versionsResource.fail(new Error('down'));
    fixture.detectChanges();
    const root = elementOf(fixture);

    expect(root.textContent).toContain('admin.legalTerms.loadError');
    const retry = Array.from(root.querySelectorAll('button')).find(
      button => button.textContent?.trim() === 'common.actions.retry',
    );
    expect(retry).toBeDefined();

    retry!.click();

    expect(versionsResource.reload).toHaveBeenCalledTimes(1);
  });
});

function findButton(
  fixture: ComponentFixture<unknown>,
  text: string,
): HTMLButtonElement | undefined {
  return Array.from(elementOf(fixture).querySelectorAll('button')).find(
    button => button.textContent?.trim() === text,
  );
}

/** `count` retired versions, v1.0.<n>, plus whatever else the test adds. */
function retired(count: number): AdminTermsVersion[] {
  return Array.from({ length: count }, (_, index) => ({
    ...ACTIVE,
    id: `r${index}`,
    versionCode: `v1.0.${index}`,
    status: 'RETIRED',
  }));
}

/** The page's protected members the tests poke at. */
interface PageInstance {
  onDraftMenu: (version: AdminTermsVersion, item: { id: string; label: string }) => void;
  onVersionMenu: (version: AdminTermsVersion, item: { id: string; label: string }) => void;
  draftMenu: () => { id: string; label: string; disabled?: boolean; danger?: boolean }[];
  versionMenu: () => { id: string; label: string }[];
  setReadingRole: (role: string) => void;
  requestDelete: (version: AdminTermsVersion) => void;
  roleSegmentOptions: () => { value: string }[];
}

function pageOf(fixture: ComponentFixture<unknown>): PageInstance {
  return fixture.componentInstance as PageInstance;
}

/** Picks "Edit" from the draft's row menu, the way the menu does. */
function openEditor(fixture: ComponentFixture<unknown>, version: AdminTermsVersion = DRAFT): void {
  pageOf(fixture).onDraftMenu(version, { id: 'edit', label: '' });
  fixture.detectChanges();
}

/** The bits of the component the schedule tests below poke at. */
interface ScheduleInstance {
  startSchedule: (version?: AdminTermsVersion) => void;
  schedulingId: () => string | null;
  chooseScheduleDraft: (id: string) => void;
  scheduleCode: () => string;
  setScheduleCodeSuffix: (value: string) => void;
  setEffectiveFrom: (value: string) => void;
  setRequiresApproval: (checked: boolean) => void;
  setEnforcementDate: (value: string) => void;
  enforcementDateInput: () => string;
  requestSchedule: () => void;
  cancelScheduleConfirm: () => void;
  confirmScheduleNotify: () => void;
  scheduleConfirmPending: () => boolean;
  scheduleError: () => string | null;
  pendingSchedule: () => unknown;
}

function versionCodes(fixture: ComponentFixture<unknown>): string[] {
  return Array.from(elementOf(fixture).querySelectorAll('.versions .version-code')).map(
    node => node.textContent?.trim() ?? '',
  );
}

describe('LegalTermsPageComponent', () => {
  it('puts the schedule and creation actions in the page header, not loose above the lists', async () => {
    const { fixture } = await createFixture([ACTIVE]);
    const header = elementOf(fixture).querySelector('.page-head');
    expect(header?.querySelector('h1')).toBeTruthy();
    expect(
      Array.from(header?.querySelectorAll('button') ?? []).map(button =>
        button.textContent?.trim(),
      ),
    ).toEqual(['admin.legalTerms.schedule', 'admin.legalTerms.newDraft']);
    expect(elementOf(fixture).querySelector('.toolbar')).toBeNull();
  });

  it('leaves the header schedule button off while there is no draft to schedule', async () => {
    const { fixture } = await createFixture([ACTIVE]);
    const header = elementOf(fixture).querySelector('.page-head');
    const schedule = Array.from(header?.querySelectorAll('button') ?? []).find(
      button => button.textContent?.trim() === 'admin.legalTerms.schedule',
    );
    expect(schedule?.disabled).toBe(true);
  });

  it('opens the schedule drawer from the header, with the draft, the code and the dates', async () => {
    const { fixture } = await createFixture([CODELESS, ACTIVE]);
    const header = elementOf(fixture).querySelector('.page-head');
    Array.from(header?.querySelectorAll('button') ?? [])
      .find(button => button.textContent?.trim() === 'admin.legalTerms.schedule')
      ?.click();
    fixture.detectChanges();

    const drawer = elementOf(fixture).querySelector('generic-drawer');
    expect(drawer).toBeTruthy();
    expect(drawer?.querySelector('generic-select')).toBeTruthy();
    expect(drawer?.querySelector('.version-code-field')).toBeTruthy();
    expect(drawer?.querySelectorAll('input[type="date"]').length).toBe(2);
    expect(elementOf(fixture).querySelector('generic-modal')).toBeNull();
  });

  it('keeps drafts, published versions and the audit in three collapsibles, each with a help button', async () => {
    const { fixture } = await createFixture([DRAFT, ACTIVE]);
    const root = elementOf(fixture);
    expect(root.querySelectorAll('generic-disclosure')).toHaveLength(3);
    expect(root.querySelectorAll('.with-hint app-help-hint')).toHaveLength(3);
    expect(Array.from(root.querySelectorAll('.tpi-count')).map(n => n.textContent?.trim())).toEqual(
      ['1', '1'],
    );
  });

  const openStates = (fixture: ComponentFixture<unknown>): boolean[] =>
    disclosureStates(elementOf(fixture));

  it('opens the drafts collapsible only when there is exactly one draft, and never the others', async () => {
    const one = await createFixture([DRAFT, ACTIVE]);
    expect(openStates(one.fixture)).toEqual([true, false, false]);
    TestBed.resetTestingModule();

    const two = await createFixture([DRAFT, { ...DRAFT, id: 'd2' }, ACTIVE]);
    expect(openStates(two.fixture)).toEqual([false, false, false]);
    TestBed.resetTestingModule();

    const none = await createFixture([ACTIVE]);
    expect(openStates(none.fixture)).toEqual([false, false, false]);
  });

  it('goes back to the default when the number of drafts changes, instead of keeping an old choice', async () => {
    const other: AdminTermsVersion = { ...DRAFT, id: 'd2' };
    const { fixture, versionsResource } = await createFixture([DRAFT, other, ACTIVE]);
    const page = fixture.componentInstance as unknown as { setDraftsOpen: (open: boolean) => void };
    expect(openStates(fixture)[0]).toBe(false);

    // The admin opens it by hand with two drafts...
    page.setDraftsOpen(true);
    fixture.detectChanges();
    expect(openStates(fixture)[0]).toBe(true);

    // ...one is scheduled: a single draft is left, and the default (open) applies.
    versionsResource.set([DRAFT, ACTIVE]);
    fixture.detectChanges();
    expect(openStates(fixture)[0]).toBe(true);

    // The admin folds it, then the launch is cancelled and there are two again: back to folded.
    page.setDraftsOpen(false);
    fixture.detectChanges();
    expect(openStates(fixture)[0]).toBe(false);
    versionsResource.set([DRAFT, other, ACTIVE]);
    fixture.detectChanges();
    expect(openStates(fixture)[0]).toBe(false);

    // ...and back to one: open again, the earlier fold is forgotten.
    versionsResource.set([DRAFT, ACTIVE]);
    fixture.detectChanges();
    expect(openStates(fixture)[0]).toBe(true);
  });

  it('lists the scheduled version first, then the active one, then the retired, newest code first', async () => {
    const { fixture } = await createFixture([...retired(3), ACTIVE, SCHEDULED]);
    expect(versionCodes(fixture)).toEqual(['v9', 'v1', 'v1.0.2', 'v1.0.1', 'v1.0.0']);
  });

  it('pages the published versions at the same size as the other backoffice lists', async () => {
    const { fixture } = await createFixture([...retired(14), ACTIVE, SCHEDULED]);
    const root = elementOf(fixture);
    // 16 published: ten on the first page, the scheduled and the active ones among them.
    expect(versionCodes(fixture)).toHaveLength(10);
    expect(versionCodes(fixture).slice(0, 2)).toEqual(['v9', 'v1']);
    expect(root.querySelectorAll('generic-pagination')).toHaveLength(1);

    root.querySelector<HTMLButtonElement>('generic-pagination button[aria-label*="2"]')?.click();
    fixture.detectChanges();
    expect(versionCodes(fixture)).toHaveLength(6);
  });

  it('shows no pager while everything fits on one page', async () => {
    const { fixture } = await createFixture([...retired(4), ACTIVE]);
    expect(elementOf(fixture).querySelector('generic-pagination')).toBeNull();
  });

  it('pages the drafts too', async () => {
    const drafts = Array.from({ length: 12 }, (_, index) => ({
      ...DRAFT,
      id: `d${index}`,
      versionCode: `v3.${index}.0`,
    }));
    const { fixture } = await createFixture([...drafts, ACTIVE]);
    expect(
      Array.from(elementOf(fixture).querySelectorAll('.with-hint:first-of-type .version-row')),
    ).toHaveLength(10);
    expect(elementOf(fixture).querySelectorAll('generic-pagination')).toHaveLength(1);
  });

  it('shows an empty state when there are no drafts', async () => {
    const { fixture } = await createFixture([]);
    expect(elementOf(fixture).querySelectorAll('generic-empty-state').length).toBeGreaterThan(0);
  });

  describe('telling drafts apart', () => {
    const older: AdminTermsVersion = {
      ...DRAFT,
      id: 'old',
      createdAt: '2026-01-01T10:00:00Z',
      updatedAt: '2026-01-01T10:00:00Z',
    };
    // Created before "older", but edited after it.
    const edited: AdminTermsVersion = {
      ...DRAFT,
      id: 'edited',
      createdAt: '2025-12-01T10:00:00Z',
      updatedAt: '2026-02-03T09:30:00Z',
    };
    const rowIds = (fixture: ComponentFixture<unknown>): string[] =>
      Array.from(elementOf(fixture).querySelectorAll('.draft-list .version-row')).map(
        row => row.querySelector('.when')?.textContent?.trim() ?? '',
      );

    it('lists the draft touched last first, whether it was created or edited then', async () => {
      const { fixture } = await createFixture([ACTIVE, older, edited]);
      const instance = fixture.componentInstance as unknown as {
        drafts: () => AdminTermsVersion[];
      };

      expect(instance.drafts().map(draft => draft.id)).toEqual(['edited', 'old']);
    });

    it('says "created" for a draft never edited and "edited" for one that was', async () => {
      const { fixture } = await createFixture([ACTIVE, older, edited]);

      const [first, second] = rowIds(fixture);
      expect(first).toContain('admin.legalTerms.draftEdited');
      expect(second).toContain('admin.legalTerms.draftCreated');
    });

    it('treats a draft whose last change is the moment it was created as never edited', async () => {
      const justCreated: AdminTermsVersion = {
        ...DRAFT,
        createdAt: '2026-03-01T10:00:00.000Z',
        updatedAt: '2026-03-01T10:00:00.250Z',
      };
      const { fixture } = await createFixture([ACTIVE, justCreated]);

      expect(rowIds(fixture)[0]).toContain('admin.legalTerms.draftCreated');
    });

    it('opens the drafts and lights up the draft that was just created', async () => {
      const other: AdminTermsVersion = { ...DRAFT, id: 'other', createdAt: '2026-01-01T10:00:00Z' };
      const { fixture, versionsResource } = await createFixture([ACTIVE, DRAFT, other]);
      const instance = fixture.componentInstance as unknown as {
        startCreate: () => void;
        saveDraft: () => void;
      };
      // Two drafts: the list starts folded.
      expect(openStates(fixture)[0]).toBe(false);

      instance.startCreate();
      instance.saveDraft();
      versionsResource.set([
        ACTIVE,
        DRAFT,
        other,
        { ...CODELESS, id: 'new1', createdAt: '2026-04-01T10:00:00Z' },
      ]);
      fixture.detectChanges();

      expect(openStates(fixture)[0]).toBe(true);
      const lit = elementOf(fixture).querySelectorAll('.draft-list .version-row.highlighted');
      expect(lit).toHaveLength(1);
      expect(lit[0].getAttribute('aria-current')).toBe('true');
      // And it is the first one in the list.
      expect(elementOf(fixture).querySelector('.draft-list .version-row')).toBe(lit[0]);
    });

    it('lights up the draft that was edited, and puts it first once the edit moved it', async () => {
      const { fixture, versionsResource } = await createFixture([ACTIVE, older, edited]);
      const page = fixture.componentInstance as unknown as {
        startEdit: (version: AdminTermsVersion) => void;
        saveDraft: () => void;
      };

      page.startEdit(older);
      page.saveDraft();
      versionsResource.set([ACTIVE, { ...older, updatedAt: '2026-05-01T10:00:00Z' }, edited]);
      fixture.detectChanges();

      const rows = Array.from(elementOf(fixture).querySelectorAll('.draft-list .version-row'));
      expect(rows[0].classList.contains('highlighted')).toBe(true);
      expect(rows[1].classList.contains('highlighted')).toBe(false);
      expect(rows[0].querySelector('.when')?.textContent).toContain('admin.legalTerms.draftEdited');
    });

    it('lights up the draft that was saved with no changes, without moving it', async () => {
      const { fixture } = await createFixture([ACTIVE, older, edited]);
      const page = fixture.componentInstance as unknown as {
        startEdit: (version: AdminTermsVersion) => void;
        saveDraft: () => void;
      };

      page.startEdit(older);
      page.saveDraft();
      fixture.detectChanges();

      const rows = Array.from(elementOf(fixture).querySelectorAll('.draft-list .version-row'));
      // Nothing changed on the server, so the order is the same; the saved one is still lit.
      expect(rows[1].classList.contains('highlighted')).toBe(true);
    });

    it('moves the light to the draft the admin opens next, and keeps it there if they leave without saving', async () => {
      const { fixture } = await createFixture([ACTIVE, older, edited]);
      const page = fixture.componentInstance as unknown as {
        startEdit: (version: AdminTermsVersion) => void;
        saveDraft: () => void;
        cancelEdit: () => void;
      };
      page.startEdit(older);
      page.saveDraft();
      fixture.detectChanges();
      expect(elementOf(fixture).querySelectorAll('.version-row.highlighted')).toHaveLength(1);

      page.startEdit(edited);
      page.cancelEdit();
      fixture.detectChanges();

      const lit = elementOf(fixture).querySelectorAll('.version-row.highlighted');
      expect(lit).toHaveLength(1);
      // The one lit is the one just left: the edited draft, not the one saved before.
      expect(lit[0].querySelector('.when')?.textContent).toContain('admin.legalTerms.draftEdited');
    });

    it('puts "Guardar y programar" in the stronger button and "Guardar borrador" in the other', async () => {
      const { fixture } = await createFixture([ACTIVE]);
      (fixture.componentInstance as unknown as { startCreate: () => void }).startCreate();
      fixture.detectChanges();

      const variant = (text: string): string | null | undefined =>
        findButton(fixture, text)?.closest('generic-button')?.getAttribute('variant');
      expect(variant('admin.legalTerms.saveAndSchedule')).toBe('secondary');
      expect(variant('admin.legalTerms.save')).toBe('primary');
    });
  });

  it('shows no version for a draft in the list, only its summary', async () => {
    const withCode = await createFixture([DRAFT]);
    const row = elementOf(withCode.fixture).querySelector('.version-row');
    expect(row?.querySelector('.version-code')).toBeNull();
    expect(row?.querySelector('.summary')?.textContent?.trim()).toBe('Resumen borrador');
    expect(row?.textContent).not.toContain('v1.0.5');
    TestBed.resetTestingModule();

    const codeless = await createFixture([CODELESS]);
    const codelessRow = elementOf(codeless.fixture).querySelector('.version-row');
    expect(codelessRow?.querySelector('.version-code')).toBeNull();
  });

  it('names a draft in the schedule picker by the start of its summary, never by a version', async () => {
    const long: AdminTermsVersion = {
      ...CODELESS,
      changeSummary: {
        es: 'Se actualizan las condiciones de uso de la plataforma y se agrega una sección nueva sobre datos personales',
      },
    };
    const { fixture } = await createFixture([long, { ...DRAFT, changeSummary: {} }]);
    const options = (
      fixture.componentInstance as unknown as {
        scheduleDraftOptions: () => { value: string; label: string }[];
      }
    ).scheduleDraftOptions();

    expect(options[0].label.length).toBeLessThanOrEqual(41);
    expect(options[0].label.endsWith('…')).toBe(true);
    expect(options[1].label).toBe('admin.legalTerms.draftUntitled');
  });

  it('keeps the explanations of the schedule drawer inside info buttons, not under the fields', async () => {
    const { fixture } = await createFixture([CODELESS, ACTIVE]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;
    instance.startSchedule(CODELESS);
    fixture.detectChanges();

    const drawer = elementOf(fixture).querySelector('generic-drawer');
    // Code, start date, approval and deadline each have theirs.
    expect(drawer?.querySelectorAll('app-help-hint.hint')).toHaveLength(4);
    expect(drawer?.querySelector('.tpi-hint')).toBeNull();
  });

  it('opens the reading on every role together, not on the students only', async () => {
    const { fixture } = await createFixture([ACTIVE]);
    findButton(fixture, 'admin.legalTerms.view')?.click();
    fixture.detectChanges();

    const reading = fixture.componentInstance as unknown as { readingRole: () => string };
    expect(reading.readingRole()).toBe('ALL');
    expect(elementOf(fixture).querySelectorAll('.reading-role')).toHaveLength(4);
  });

  it('reads from the first line again when the role changes, but keeps the place when the language does', async () => {
    const { fixture } = await createFixture([ACTIVE]);
    findButton(fixture, 'admin.legalTerms.view')?.click();
    fixture.detectChanges();
    const box = elementOf(fixture).querySelector<HTMLElement>('.reading-page')!;
    // jsdom has no scrolling: a plain property stands in for the box's scroll position.
    let top = 400;
    Object.defineProperty(box, 'scrollTop', {
      configurable: true,
      get: () => top,
      set: (value: number) => (top = value),
    });
    const reading = fixture.componentInstance as unknown as {
      setReadingRole: (role: string) => void;
      setReadingLocale: (lang: string) => void;
    };

    reading.setReadingRole('PROFESSOR');
    expect(top).toBe(0);

    // Same text in another language: the reader stays where they were.
    top = 250;
    reading.setReadingLocale('en');
    expect(top).toBe(250);
  });

  it('keeps the filters above and the close button below fixed, with only the text in between scrolling', async () => {
    const { fixture } = await createFixture([ACTIVE]);
    findButton(fixture, 'admin.legalTerms.view')?.click();
    fixture.detectChanges();

    const drawer = elementOf(fixture).querySelector('generic-drawer');
    const content = drawer?.querySelector('.drawer-content');
    // Header and text are siblings: the box of the text is the one that scrolls, not the drawer.
    expect(content?.children[0].classList.contains('drawer-head')).toBe(true);
    expect(content?.children[1].classList.contains('reading-page')).toBe(true);
    expect(drawer?.querySelector('[footer].actions')).toBeTruthy();
  });

  it('carries its own cross in each drawer header, so it scrolls away with the content', async () => {
    const { fixture } = await createFixture([ACTIVE]);
    findButton(fixture, 'admin.legalTerms.view')?.click();
    fixture.detectChanges();

    const drawer = elementOf(fixture).querySelector('generic-drawer');
    expect(drawer?.querySelectorAll('.drawer-content > .drawer-head')).toHaveLength(1);
    const cross = drawer?.querySelector<HTMLButtonElement>('.drawer-head generic-button button');
    expect(cross).toBeTruthy();
    cross?.click();
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('generic-drawer')).toBeNull();
  });

  it('fits the text box of a section to the drawer, and shows no version under its title', async () => {
    const { fixture } = await createFixture([DRAFT]);
    openEditor(fixture);
    elementOf(fixture)
      .querySelectorAll<HTMLElement>('.sections generic-list-item')[1]
      .querySelector<HTMLButtonElement>('button')
      ?.click();
    fixture.detectChanges();

    const drawer = elementOf(fixture).querySelector('generic-drawer');
    expect(fixture.debugElement.query(By.directive(FillDrawerHeightDirective))).toBeTruthy();
    expect(drawer?.querySelector('.drawer-subtitle')).toBeNull();
    expect(drawer?.textContent).not.toContain('v1.0.5');
  });

  it("keeps a draft's actions in a row menu, with delete as the destructive one", async () => {
    const { fixture } = await createFixture([DRAFT]);
    const row = elementOf(fixture).querySelector('.version-row');
    expect(row?.querySelector('generic-dropdown')).toBeTruthy();
    expect(row?.querySelector('.row-actions generic-button')).toBeNull();

    const items = pageOf(fixture).draftMenu();
    expect(items.map(item => item.id)).toEqual(['edit', 'schedule', 'delete']);
    expect(items.find(item => item.id === 'delete')?.danger).toBe(true);
    expect(items.find(item => item.id === 'schedule')?.disabled).toBe(false);
  });

  it('shows the load error when the versions read fails, instead of throwing above it', async () => {
    const { fixture, versionsResource } = await createFixture([ACTIVE, SCHEDULED]);
    expect(elementOf(fixture).textContent).toContain('admin.legalTerms.scheduledTitle');

    versionsResource.fail(new Error('boom'));
    fixture.detectChanges();

    const text = elementOf(fixture).textContent ?? '';
    expect(text).toContain('admin.legalTerms.loadError');
    expect(text).not.toContain('admin.legalTerms.scheduledTitle');
    expect(elementOf(fixture).querySelector('.versions')).toBeNull();
  });

  it('keeps working on the default cooldown when the legal settings cannot be read', async () => {
    const { fixture, settingsResource } = await createFixture([ACTIVE]);

    settingsResource.fail(new Error('boom'));
    fixture.detectChanges();

    expect(
      (fixture.componentInstance as unknown as { cooldownDays: () => number }).cooldownDays(),
    ).toBe(0);
  });

  it('disables scheduling in the draft menu while another version is scheduled', async () => {
    const { fixture } = await createFixture([DRAFT, SCHEDULED]);
    expect(
      pageOf(fixture)
        .draftMenu()
        .find(item => item.id === 'schedule')?.disabled,
    ).toBe(true);
  });

  it('gives a published version a single plain button and the scheduled one a menu', async () => {
    const { fixture } = await createFixture([ACTIVE, SCHEDULED]);
    const rows = Array.from(elementOf(fixture).querySelectorAll('.versions .version-row'));
    const scheduledRow = rows.find(row => row.textContent?.includes('v9'));
    const activeRow = rows.find(row => row.textContent?.includes('v1'));

    expect(scheduledRow?.querySelector('generic-dropdown')).toBeTruthy();
    expect(activeRow?.querySelector('generic-dropdown')).toBeNull();
    expect(activeRow?.querySelector('button')?.textContent?.trim()).toBe('admin.legalTerms.view');
    expect(
      pageOf(fixture)
        .versionMenu()
        .map(item => item.id),
    ).toEqual(['view', 'cancel']);
  });

  it('reads a scheduled version from its row menu', async () => {
    const { fixture } = await createFixture([SCHEDULED]);
    pageOf(fixture).onVersionMenu(SCHEDULED, { id: 'view', label: '' });
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('.reading-page')).toBeTruthy();
  });

  it('shows the scheduled version and blocks scheduling another draft (scenario 7c)', async () => {
    const { fixture } = await createFixture([DRAFT, SCHEDULED]);
    expect(textOf(fixture)).toContain('Resumen programado');

    const scheduleButton = findButton(fixture, 'admin.legalTerms.schedule');
    expect(scheduleButton?.disabled).toBe(true);
  });

  describe('the banner of the scheduled version', () => {
    const info = (fixture: ComponentFixture<unknown>): string =>
      elementOf(fixture).querySelector('.scheduled-info')?.textContent ?? '';

    it('says it needs no explicit acceptance when the version never blocks', async () => {
      const { fixture } = await createFixture([ACTIVE, SCHEDULED]);

      expect(info(fixture)).toContain('admin.legalTerms.scheduledNoApproval');
      expect(info(fixture)).not.toContain('admin.legalTerms.scheduledRequiresApproval');
      expect(info(fixture)).not.toContain('admin.legalTerms.scheduledGrace');
    });

    it('says it needs explicit acceptance when it has a deadline, and nothing about grace if there is none', async () => {
      const blocking = { ...SCHEDULED, enforcementDate: SCHEDULED.effectiveFrom };
      const { fixture } = await createFixture([ACTIVE, blocking]);

      expect(info(fixture)).toContain('admin.legalTerms.scheduledRequiresApproval');
      expect(info(fixture)).not.toContain('admin.legalTerms.scheduledNoApproval');
      expect(info(fixture)).not.toContain('admin.legalTerms.scheduledGrace');
    });

    it('also says there is a grace period when the deadline comes after the start', async () => {
      const withGrace = { ...SCHEDULED, enforcementDate: '2026-04-20T00:00:00Z' };
      const { fixture } = await createFixture([ACTIVE, withGrace]);

      expect(info(fixture)).toContain('admin.legalTerms.scheduledRequiresApproval');
      expect(info(fixture)).toContain('admin.legalTerms.scheduledGrace');
    });
  });

  it('writes the date of the scheduled version as dd/MM/yyyy, not as a raw timestamp', async () => {
    const { fixture } = await createFixture([ACTIVE, SCHEDULED]);
    const callout = elementOf(fixture).querySelector('generic-callout')?.textContent ?? '';

    // The fake i18n shows the key, so the date is checked where it is built.
    expect(callout).not.toContain('2026-04-01T00:00:00Z');
    expect(
      (
        fixture.componentInstance as unknown as { scheduledVersion: () => AdminTermsVersion | null }
      ).scheduledVersion()?.effectiveFrom,
    ).toBe('2026-04-01T00:00:00Z');
  });

  it('opens the editor and warns about locales missing content', async () => {
    const { fixture } = await createFixture([DRAFT]);
    openEditor(fixture);

    // Five rows (the summary and the four roles), each opening its own drawer: no text box until then.
    expect(elementOf(fixture).querySelectorAll('.sections generic-list-item')).toHaveLength(5);
    expect(elementOf(fixture).querySelector('generic-textarea')).toBeNull();
    expect(textOf(fixture)).toContain('admin.legalTerms.missingLocales');
    // The version code is not asked for here: it is decided when the draft is scheduled.
    expect(elementOf(fixture).querySelector('.version-code-field')).toBeNull();
  });

  it('edits a section in a big drawer with the language picker on top and Accept at the bottom', async () => {
    const { fixture } = await createFixture([DRAFT]);
    openEditor(fixture);
    const rows = elementOf(fixture).querySelectorAll<HTMLElement>('.sections generic-list-item');

    rows[1].querySelector<HTMLButtonElement>('button')?.click();
    fixture.detectChanges();

    const drawer = elementOf(fixture).querySelector('generic-drawer');
    expect(drawer).toBeTruthy();
    expect(drawer?.querySelector('app-locale-picker')).toBeTruthy();
    expect(drawer?.querySelector('generic-textarea')).toBeTruthy();
    const accept = Array.from(drawer?.querySelectorAll<HTMLButtonElement>('.actions button') ?? []);
    expect(accept.map(button => button.textContent?.trim())).toEqual([
      'admin.legalTerms.acceptSection',
    ]);

    accept[0].click();
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('generic-drawer')).toBeNull();
  });

  it('keeps what was typed in a section drawer in the draft that gets saved', async () => {
    const { fixture, service } = await createFixture([DRAFT]);
    openEditor(fixture);
    elementOf(fixture)
      .querySelectorAll<HTMLElement>('.sections generic-list-item')[1]
      .querySelector<HTMLButtonElement>('button')
      ?.click();
    fixture.detectChanges();

    const textarea =
      elementOf(fixture).querySelector<HTMLTextAreaElement>('generic-drawer textarea')!;
    textarea.value = 'Texto nuevo para estudiantes';
    textarea.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
    findButton(fixture, 'admin.legalTerms.acceptSection')?.click();
    fixture.detectChanges();
    findButton(fixture, 'admin.legalTerms.save')?.click();
    fixture.detectChanges();

    const body = (service.update as ReturnType<typeof vi.fn>).mock.calls[0][1] as {
      sections: { STUDENT: Record<string, string> };
    };
    expect(Object.values(body.sections.STUDENT)).toContain('Texto nuevo para estudiantes');
  });

  it('saves an existing draft through update()', async () => {
    const { fixture, service } = await createFixture([DRAFT]);
    openEditor(fixture);
    (
      fixture.componentInstance as unknown as { setSummaryValue: (v: string) => void }
    ).setSummaryValue('Otro resumen');
    fixture.detectChanges();

    findButton(fixture, 'admin.legalTerms.save')?.click();
    fixture.detectChanges();

    expect(service.update).toHaveBeenCalledWith('d1', expect.any(Object));
  });

  describe('the save button of the editor', () => {
    const page = (
      fixture: ComponentFixture<unknown>,
    ): {
      setSummaryValue: (value: string) => void;
      cancelEdit: () => void;
      startCreate: () => void;
    } => fixture.componentInstance as never;
    const save = (fixture: ComponentFixture<unknown>): HTMLButtonElement | undefined =>
      findButton(fixture, 'admin.legalTerms.save');

    it('is off until something is changed', async () => {
      const { fixture } = await createFixture([DRAFT]);
      openEditor(fixture);

      expect(save(fixture)?.disabled).toBe(true);
    });

    it('turns on with an edit, and off again when the edit is undone', async () => {
      const { fixture } = await createFixture([DRAFT]);
      openEditor(fixture);

      page(fixture).setSummaryValue('Otro resumen');
      fixture.detectChanges();
      expect(save(fixture)?.disabled).toBe(false);

      page(fixture).setSummaryValue('Resumen borrador');
      fixture.detectChanges();
      expect(save(fixture)?.disabled).toBe(true);
    });

    it('does not count typing only blanks in another language as a change', async () => {
      const { fixture } = await createFixture([DRAFT]);
      openEditor(fixture);
      const editor = fixture.componentInstance as unknown as {
        setEditingLocale: (lang: string) => void;
        setSummaryValue: (value: string) => void;
      };

      editor.setEditingLocale('en');
      editor.setSummaryValue('   ');
      fixture.detectChanges();

      // The backend stores no blank text, so nothing would be saved.
      expect(save(fixture)?.disabled).toBe(true);
    });

    it('stays off for a new draft that is still the copy it started as', async () => {
      const { fixture } = await createFixture([ACTIVE]);
      page(fixture).startCreate();
      fixture.detectChanges();

      expect(save(fixture)?.disabled).toBe(true);
    });
  });

  describe('leaving the editor without saving', () => {
    const older: AdminTermsVersion = { ...DRAFT, id: 'old', createdAt: '2026-01-01T10:00:00Z' };
    const other: AdminTermsVersion = { ...DRAFT, id: 'other', createdAt: '2026-02-01T10:00:00Z' };

    it('lights up the draft that was being edited and keeps the list open', async () => {
      const { fixture } = await createFixture([ACTIVE, older, other]);
      openEditor(fixture, older);

      (fixture.componentInstance as unknown as { cancelEdit: () => void }).cancelEdit();
      fixture.detectChanges();

      const lit = elementOf(fixture).querySelectorAll('.draft-list .version-row.highlighted');
      expect(lit).toHaveLength(1);
      expect(disclosureStates(elementOf(fixture))[0]).toBe(true);
    });

    it('lights nothing up when what was left was a new draft', async () => {
      const { fixture } = await createFixture([ACTIVE, older, other]);
      (fixture.componentInstance as unknown as { startCreate: () => void }).startCreate();

      (fixture.componentInstance as unknown as { cancelEdit: () => void }).cancelEdit();
      fixture.detectChanges();

      expect(elementOf(fixture).querySelector('.version-row.highlighted')).toBeNull();
    });
  });

  it('shows a save error without closing the editor when saving fails', async () => {
    const { fixture, service } = await createFixture([DRAFT]);
    (service.update as ReturnType<typeof vi.fn>).mockReturnValue(
      throwError(() => new Error('down')),
    );
    openEditor(fixture);
    (
      fixture.componentInstance as unknown as { setSummaryValue: (v: string) => void }
    ).setSummaryValue('Otro resumen');
    fixture.detectChanges();
    findButton(fixture, 'admin.legalTerms.save')?.click();
    fixture.detectChanges();

    expect(elementOf(fixture).querySelector('.sections')).toBeTruthy();
    expect(textOf(fixture)).toContain('admin.legalTerms.errors.saveFailed');
  });

  describe('when the body exceeds the size limit', () => {
    const tooLarge = (params: Record<string, unknown>): ApiError =>
      new ApiError(
        {
          type: 'https://tpi.utn.frc/errors/validation',
          title: 'T',
          status: 413,
          detail: 'raw backend detail',
          code: 'PAYLOAD_TOO_LARGE',
          params,
        } as never,
        'validation',
        'central text',
      );

    async function failSaving(error: ApiError): Promise<ComponentFixture<LegalTermsPageComponent>> {
      const { fixture, service } = await createFixture([DRAFT]);
      (service.update as ReturnType<typeof vi.fn>).mockReturnValue(throwError(() => error));
      openEditor(fixture);
      (
        fixture.componentInstance as unknown as { setSummaryValue: (v: string) => void }
      ).setSummaryValue('Otro resumen');
      fixture.detectChanges();
      findButton(fixture, 'admin.legalTerms.save')?.click();
      fixture.detectChanges();
      return fixture;
    }

    it('says the content is too long, not that the fallback language is incomplete', async () => {
      const fixture = await failSaving(tooLarge({ max: 1_048_576 }));

      expect(textOf(fixture)).toContain('admin.legalTerms.errors.tooLarge');
      expect(textOf(fixture)).not.toContain('admin.legalTerms.errors.validation');
    });

    it('falls back to the central text when the response does not say the limit', async () => {
      const fixture = await failSaving(tooLarge({}));

      expect(textOf(fixture)).toContain('central text');
      expect(textOf(fixture)).not.toContain('raw backend detail');
    });
  });

  it('keeps the fallback-language hint for any other validation error', async () => {
    const { fixture, service } = await createFixture([DRAFT]);
    (service.update as ReturnType<typeof vi.fn>).mockReturnValue(
      throwError(
        () =>
          new ApiError(
            { type: 'urn:x', title: 'T', status: 400, detail: 'raw backend detail' } as never,
            'validation',
          ),
      ),
    );
    openEditor(fixture);
    (
      fixture.componentInstance as unknown as { setSummaryValue: (v: string) => void }
    ).setSummaryValue('Otro resumen');
    fixture.detectChanges();
    findButton(fixture, 'admin.legalTerms.save')?.click();
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('admin.legalTerms.errors.validation');
  });

  it('pre-fills "new version" with the ACTIVE version text instead of starting blank', async () => {
    const { fixture } = await createFixture([ACTIVE]);
    findButton(fixture, 'admin.legalTerms.newDraft')?.click();
    fixture.detectChanges();

    interface EditingDraft {
      id: string | null;
      changeSummary: Record<string, string>;
      sections: Record<string, Record<string, string>>;
    }
    const draft = (
      fixture.componentInstance as unknown as { editing: () => EditingDraft | null }
    ).editing();
    expect(draft?.id).toBeNull();
    expect(draft?.changeSummary['es']).toBe('Resumen vigente');
    expect(draft?.sections['STUDENT']['es']).toBe('Texto vigente para estudiantes');
  });

  it('saves a new draft and goes straight on to schedule it, with that draft picked', async () => {
    const { fixture, service, versionsResource } = await createFixture([ACTIVE]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance & {
      startCreate: () => void;
      saveDraft: (thenSchedule?: boolean) => void;
    };
    instance.startCreate();
    fixture.detectChanges();
    expect(findButton(fixture, 'admin.legalTerms.saveAndSchedule')).toBeTruthy();

    instance.saveDraft(true);
    expect(service.create).toHaveBeenCalledTimes(1);
    // Nothing yet: the drawer waits for the saved draft to show up in the list.
    expect(instance.schedulingId()).toBeNull();

    versionsResource.set([ACTIVE, { ...CODELESS, id: 'new1' }]);
    fixture.detectChanges();

    expect(instance.schedulingId()).toBe('new1');
    expect(elementOf(fixture).querySelector('generic-drawer')).toBeTruthy();
  });

  it('only saves, without opening the schedule drawer, from the plain save button', async () => {
    const { fixture, versionsResource } = await createFixture([ACTIVE]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance & {
      startCreate: () => void;
      saveDraft: (thenSchedule?: boolean) => void;
    };
    instance.startCreate();
    instance.saveDraft();
    versionsResource.set([ACTIVE, { ...CODELESS, id: 'new1' }]);
    fixture.detectChanges();

    expect(instance.schedulingId()).toBeNull();
  });

  it('cannot save and schedule while another version is already scheduled', async () => {
    const { fixture } = await createFixture([ACTIVE, SCHEDULED]);
    (fixture.componentInstance as unknown as { startCreate: () => void }).startCreate();
    fixture.detectChanges();

    expect(findButton(fixture, 'admin.legalTerms.saveAndSchedule')?.disabled).toBe(true);
  });

  it('has no redundant locale picker on the list screen (the navbar already has one)', async () => {
    const { fixture } = await createFixture([ACTIVE]);
    expect(elementOf(fixture).querySelector('app-locale-picker')).toBeNull();
  });

  it('opens a "read full text" modal for a published version, with role and locale controls', async () => {
    const { fixture } = await createFixture([ACTIVE]);
    findButton(fixture, 'admin.legalTerms.view')?.click();
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('Texto vigente para estudiantes');
    expect(elementOf(fixture).querySelector('generic-segmented')).toBeTruthy();
    expect(elementOf(fixture).querySelector('generic-select')).toBeTruthy();
  });

  it('offers an "all" option that reads every role in order, after the change summary', async () => {
    const { fixture } = await createFixture([
      {
        ...ACTIVE,
        sections: {
          STUDENT: { es: 'Texto alumnos' },
          PROFESSOR: { es: 'Texto docentes' },
          GESTOR: { es: 'Texto gestores' },
          ADMIN: { es: 'Texto admins' },
        },
      },
    ]);
    findButton(fixture, 'admin.legalTerms.view')?.click();
    fixture.detectChanges();
    pageOf(fixture).setReadingRole('ALL');
    fixture.detectChanges();

    const page = elementOf(fixture).querySelector('.reading-page');
    expect(
      pageOf(fixture)
        .roleSegmentOptions()
        .map(option => option.value),
    ).toEqual(['ALL', 'STUDENT', 'PROFESSOR', 'GESTOR', 'ADMIN']);
    expect(page?.firstElementChild?.classList.contains('reading-summary-block')).toBe(true);
    expect(
      Array.from(page?.querySelectorAll('.reading-role .reading-text') ?? []).map(node =>
        node.textContent?.trim(),
      ),
    ).toEqual(['Texto alumnos', 'Texto docentes', 'Texto gestores', 'Texto admins']);
  });

  it("names the locales like the platform's language switcher, not by their codes", async () => {
    const { fixture } = await createFixture([ACTIVE]);
    const instance = fixture.componentInstance as unknown as {
      localeSelectOptions: () => { value: string; label: string }[];
    };

    expect(instance.localeSelectOptions().map(option => option.label)).toEqual([
      'navbar.languages.es',
      'navbar.languages.en',
      'navbar.languages.pt',
    ]);
  });

  it('names the scrolling reading page after the version and the role being read', async () => {
    const { fixture } = await createFixture([ACTIVE]);
    findButton(fixture, 'admin.legalTerms.view')?.click();
    fixture.detectChanges();

    const label = elementOf(fixture).querySelector('.reading-page')?.getAttribute('aria-label');
    expect(label).toContain('admin.legalTerms.readingRegion');
  });

  it('uses the same language picker in the reading dialog and in the editor', async () => {
    const { fixture } = await createFixture([ACTIVE]);
    findButton(fixture, 'admin.legalTerms.view')?.click();
    fixture.detectChanges();

    expect(elementOf(fixture).querySelectorAll('app-locale-picker').length).toBe(1);
  });

  it('reads the change summary and the role text as one scrolling page, not two sections', async () => {
    const { fixture } = await createFixture([ACTIVE]);
    findButton(fixture, 'admin.legalTerms.view')?.click();
    fixture.detectChanges();

    const page = elementOf(fixture).querySelector('.reading-page');
    expect(page).toBeTruthy();
    expect(page?.querySelector('.reading-summary')).toBeTruthy();
    expect(page?.querySelector('.reading-text')?.textContent).toContain(
      'Texto vigente para estudiantes',
    );
    // The text no longer scrolls on its own inside the page.
    // The page, and one block per role: reading opens on everyone's text.
    expect(elementOf(fixture).querySelectorAll('.reading-text, .reading-page').length).toBe(5);
  });

  it('creates a draft without asking for a version code', async () => {
    const { fixture, service } = await createFixture([ACTIVE]);
    const instance = fixture.componentInstance as unknown as {
      startCreate: () => void;
      saveDraft: () => void;
    };
    instance.startCreate();
    instance.saveDraft();

    const body = (service.create as ReturnType<typeof vi.fn>).mock.calls[0][0] as object;
    expect(body).not.toHaveProperty('versionCode');
  });

  it('suggests a patch-bumped code when scheduling a draft that has none, editable by hand', async () => {
    const { fixture, service } = await createFixture([ACTIVE, CODELESS]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;
    instance.startSchedule(CODELESS);

    // ACTIVE is "v1" (legacy format, read as 1.0.0): the suggestion bumps its patch.
    expect(instance.scheduleCode()).toBe('v1.0.1');

    instance.setScheduleCodeSuffix('2.0.0');
    expect(instance.scheduleCode()).toBe('v2.0.0');

    instance.setEffectiveFrom(inputDaysFromNow(5));
    instance.requestSchedule();
    instance.confirmScheduleNotify();
    expect(service.schedule).toHaveBeenCalledWith(
      'd9',
      expect.objectContaining({ versionCode: 'v2.0.0' }),
    );
  });

  it('suggests a code that no other draft holds, such as the one a cancelled launch kept', async () => {
    // v1.0.4 stayed with a draft whose launch was cancelled; the newest published one is v1.0.3.
    const published: AdminTermsVersion = { ...ACTIVE, id: 'a3', versionCode: 'v1.0.3' };
    const cancelled: AdminTermsVersion = { ...DRAFT, id: 'dOld', versionCode: 'v1.0.4' };
    const recent: AdminTermsVersion = { ...CODELESS, id: 'dNew' };
    const { fixture } = await createFixture([published, cancelled, recent]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;

    instance.startSchedule(recent);

    expect(instance.scheduleCode()).toBe('v1.0.5');
    instance.requestSchedule();
    expect(instance.scheduleError()).toBeNull();
  });

  it('starts from a fresh suggestion when the code a draft kept is no longer good to go out under', async () => {
    // The cancelled draft kept v1.0.4, but a later launch went past it (v1.0.5 is active).
    const active: AdminTermsVersion = { ...ACTIVE, id: 'a5', versionCode: 'v1.0.5' };
    const cancelled: AdminTermsVersion = { ...DRAFT, id: 'dOld', versionCode: 'v1.0.4' };
    const { fixture } = await createFixture([active, cancelled]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;

    instance.startSchedule(cancelled);

    expect(instance.scheduleCode()).toBe('v1.0.6');
  });

  it('keeps the code a draft already has when it is scheduled', async () => {
    const { fixture } = await createFixture([ACTIVE, DRAFT]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;
    instance.startSchedule(DRAFT);

    expect(instance.scheduleCode()).toBe('v1.0.5');
  });

  it('switches to another draft from the schedule drawer, taking its code', async () => {
    const other: AdminTermsVersion = { ...DRAFT, id: 'd2', versionCode: 'v1.2.0' };
    const { fixture } = await createFixture([ACTIVE, DRAFT, other]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;
    instance.startSchedule(DRAFT);
    instance.chooseScheduleDraft('d2');

    expect(instance.schedulingId()).toBe('d2');
    expect(instance.scheduleCode()).toBe('v1.2.0');
  });

  it('validates the typed code: format, in use, strictly-greater, and no skipping a major number', async () => {
    const taken: AdminTermsVersion = { ...DRAFT, id: 'd2', versionCode: 'v1.2.0' };
    const { fixture, service } = await createFixture([ACTIVE, CODELESS, taken]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;
    instance.startSchedule(CODELESS);
    const attempt = (suffix: string): void => {
      instance.setScheduleCodeSuffix(suffix);
      instance.requestSchedule();
    };

    attempt('not-a-version');
    expect(instance.scheduleError()).toBe('admin.legalTerms.errors.versionCodeInvalidFormat');

    // Another draft already holds it.
    attempt('1.2.0');
    expect(instance.scheduleError()).toBe('admin.legalTerms.errors.versionCodeInUse');

    // ACTIVE is "1.0.0": equal or lower is regressive.
    attempt('1.0.0');
    expect(instance.scheduleError()).toBe('admin.legalTerms.errors.versionCodeRegressive');

    // Jumping from major 1 straight to major 3 skips major 2.
    attempt('3.0.0');
    expect(instance.scheduleError()).toBe('admin.legalTerms.errors.versionCodeMajorSkip');
    expect(instance.scheduleConfirmPending()).toBe(false);
    expect(service.schedule).not.toHaveBeenCalled();

    // A same-major minor/patch bump never counts as a skip.
    attempt('1.1.1');
    expect(instance.scheduleError()).toBeNull();
    expect(instance.scheduleConfirmPending()).toBe(true);
  });

  it('brings the deadline along when approval is ticked again after the start date moved', async () => {
    const { fixture } = await createFixture([ACTIVE, DRAFT]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;
    instance.startSchedule(DRAFT);
    const first = instance.enforcementDateInput();

    instance.setRequiresApproval(false);
    const later = inputDaysFromNow(10);
    instance.setEffectiveFrom(later);
    instance.setRequiresApproval(true);

    expect(first).not.toBe(later);
    expect(instance.enforcementDateInput()).toBe(later);
  });

  it('keeps a deadline picked by hand through unticking and ticking, while it still fits', async () => {
    const { fixture } = await createFixture([ACTIVE, DRAFT]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;
    instance.startSchedule(DRAFT);
    instance.setEffectiveFrom(inputDaysFromNow(5));
    const picked = inputDaysFromNow(20);
    instance.setEnforcementDate(picked);

    instance.setRequiresApproval(false);
    instance.setRequiresApproval(true);

    expect(instance.enforcementDateInput()).toBe(picked);
  });

  it('opens the schedule drawer on the very draft whose menu was used', async () => {
    const first: AdminTermsVersion = { ...DRAFT, id: 'd1', createdAt: '2026-01-01T10:00:00Z' };
    const second: AdminTermsVersion = { ...DRAFT, id: 'd2', createdAt: '2026-02-02T15:30:00Z' };
    const { fixture } = await createFixture([ACTIVE, first, second]);

    pageOf(fixture).onDraftMenu(second, { id: 'schedule', label: '' });
    fixture.detectChanges();

    const instance = fixture.componentInstance as unknown as ScheduleInstance & {
      scheduleDraftOptions: () => { value: string; label: string }[];
    };
    const options = instance.scheduleDraftOptions();
    expect(instance.schedulingId()).toBe('d2');
    // The picker names drafts by when they were created (the fake i18n shows only the key).
    expect(options[1].label).toBe('admin.legalTerms.draftCreated');
    expect(
      elementOf(fixture).querySelector('generic-drawer generic-select')?.textContent,
    ).toContain(options[1].label);
  });

  describe('the changes of the draft being scheduled', () => {
    const open = async (): Promise<ComponentFixture<LegalTermsPageComponent>> => {
      const dated = {
        ...DRAFT,
        createdAt: '2026-01-01T10:00:00Z',
        updatedAt: '2026-01-01T10:00:00Z',
      };
      const { fixture } = await createFixture([ACTIVE, dated]);
      (fixture.componentInstance as unknown as ScheduleInstance).startSchedule(dated);
      fixture.detectChanges();
      return fixture;
    };
    const readButton = (fixture: ComponentFixture<unknown>): HTMLButtonElement | undefined =>
      findButton(fixture, 'admin.legalTerms.readDraftChanges');

    it('come folded: a button, and no summary text in the drawer', async () => {
      const fixture = await open();

      expect(readButton(fixture)).toBeTruthy();
      expect(elementOf(fixture).querySelector('generic-modal')).toBeNull();
      expect(elementOf(fixture).querySelector('generic-drawer')?.textContent).not.toContain(
        'Resumen borrador',
      );
    });

    it('open in a modal over the drawer, not in a second drawer', async () => {
      const fixture = await open();

      readButton(fixture)?.click();
      fixture.detectChanges();

      expect(elementOf(fixture).querySelectorAll('generic-drawer')).toHaveLength(1);
      expect(elementOf(fixture).querySelector('generic-modal')?.textContent).toContain(
        'Resumen borrador',
      );
    });

    it('close from the modal without leaving the schedule drawer', async () => {
      const fixture = await open();
      readButton(fixture)?.click();
      fixture.detectChanges();

      findButton(fixture, 'admin.legalTerms.close')?.click();
      fixture.detectChanges();

      expect(elementOf(fixture).querySelector('generic-modal')).toBeNull();
      expect(elementOf(fixture).querySelector('generic-drawer')).toBeTruthy();
    });

    it('do not stay open behind the drawer once it is closed', async () => {
      const fixture = await open();
      readButton(fixture)?.click();
      const page = fixture.componentInstance as unknown as {
        cancelScheduleForm: () => void;
        draftSummaryOpen: () => boolean;
      };

      page.cancelScheduleForm();

      expect(page.draftSummaryOpen()).toBe(false);
    });
  });

  it('limits the code to one digit for X and Y and two for Z', async () => {
    const { fixture } = await createFixture([ACTIVE, CODELESS]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;
    instance.startSchedule(CODELESS);
    const attempt = (suffix: string): void => {
      instance.setScheduleCodeSuffix(suffix);
      instance.requestSchedule();
    };

    for (const tooWide of ['1.10.0', '10.0.0', '1.0.100', '1.1.5555555']) {
      attempt(tooWide);
      expect(instance.scheduleError()).toBe('admin.legalTerms.errors.versionCodeInvalidFormat');
    }

    attempt('1.1.42');
    expect(instance.scheduleError()).toBeNull();
    expect(instance.scheduleConfirmPending()).toBe(true);
  });

  it('asks for the confirmation in a modal over the drawer, like cancelling does', async () => {
    const { fixture } = await createFixture([ACTIVE, DRAFT]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;
    instance.startSchedule(DRAFT);
    fixture.detectChanges();
    expect(elementOf(fixture).querySelectorAll('generic-drawer')).toHaveLength(1);

    instance.requestSchedule();
    fixture.detectChanges();

    expect(elementOf(fixture).querySelectorAll('generic-drawer')).toHaveLength(1);
    // The question is not part of the form: it is its own modal, and the form stays as it was.
    const modal = elementOf(fixture).querySelector('generic-confirm-modal');
    expect(modal?.textContent).toContain('admin.legalTerms.scheduleConfirmText');
    expect(elementOf(fixture).querySelector('generic-drawer generic-confirm-modal')).toBeNull();
    expect(elementOf(fixture).querySelector('generic-drawer generic-select')).toBeTruthy();
  });

  it('schedules with enforcementDate = effectiveFrom when approval is required', async () => {
    const { fixture, service } = await createFixture([DRAFT]);
    const instance = fixture.componentInstance as unknown as {
      startSchedule: (version: AdminTermsVersion) => void;
      setEffectiveFrom: (value: string) => void;
      setRequiresApproval: (checked: boolean) => void;
      requestSchedule: () => void;
      confirmScheduleNotify: () => void;
    };
    instance.startSchedule(DRAFT);
    const input = inputDaysFromNow(5);
    instance.setEffectiveFrom(input);
    instance.setRequiresApproval(true);
    // Validating opens the mass-notification confirmation; the POST only fires once
    // that's accepted too (DEC-T22: scheduling now notifies every active user).
    instance.requestSchedule();
    instance.confirmScheduleNotify();

    const effectiveFrom = new Date(input).toISOString();
    expect(service.schedule).toHaveBeenCalledWith('d1', {
      versionCode: 'v1.0.5',
      effectiveFrom,
      enforcementDate: effectiveFrom,
    });
  });

  it('schedules with no enforcement date (it never blocks) when approval is not required', async () => {
    const { fixture, service } = await createFixture([DRAFT]);
    const instance = fixture.componentInstance as unknown as {
      startSchedule: (version: AdminTermsVersion) => void;
      setEffectiveFrom: (value: string) => void;
      setRequiresApproval: (checked: boolean) => void;
      requestSchedule: () => void;
      confirmScheduleNotify: () => void;
    };
    instance.startSchedule(DRAFT);
    // It opens ticked; the admin unticks it to launch a version that never blocks.
    instance.setRequiresApproval(false);
    const input = inputDaysFromNow(5);
    instance.setEffectiveFrom(input);
    instance.requestSchedule();
    instance.confirmScheduleNotify();

    expect(service.schedule).toHaveBeenCalledWith('d1', {
      versionCode: 'v1.0.5',
      effectiveFrom: new Date(input).toISOString(),
      enforcementDate: null,
    });
  });

  it('requires a separate confirmation before actually scheduling (mass notification warning)', async () => {
    const { fixture, service } = await createFixture([DRAFT]);
    const instance = fixture.componentInstance as unknown as {
      startSchedule: (version: AdminTermsVersion) => void;
      setEffectiveFrom: (value: string) => void;
      requestSchedule: () => void;
      scheduleConfirmPending: () => boolean;
    };
    instance.startSchedule(DRAFT);
    instance.setEffectiveFrom(inputDaysFromNow(5));
    instance.requestSchedule();
    fixture.detectChanges();

    // Validated, but not yet submitted: the warning is up, nothing hit the service.
    expect(instance.scheduleConfirmPending()).toBe(true);
    expect(service.schedule).not.toHaveBeenCalled();
    expect(textOf(fixture)).toContain('admin.legalTerms.scheduleConfirmText');
  });

  it('makes an untouched deadline follow effectiveFrom edits made after ticking "requires approval"', async () => {
    const { fixture, service } = await createFixture([DRAFT]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;
    instance.startSchedule(DRAFT);
    instance.setEffectiveFrom(inputDaysFromNow(5));
    instance.setRequiresApproval(true);
    const later = inputDaysFromNow(10);
    instance.setEffectiveFrom(later);

    expect(instance.enforcementDateInput()).toBe(later);
    instance.requestSchedule();
    expect(instance.scheduleError()).toBeNull();
    instance.confirmScheduleNotify();
    expect(service.schedule).toHaveBeenCalledWith('d1', {
      versionCode: 'v1.0.5',
      effectiveFrom: new Date(later).toISOString(),
      enforcementDate: new Date(later).toISOString(),
    });
  });

  it('opens with "requires approval" ticked and both dates on the closest day allowed', async () => {
    const { fixture } = await createFixture([ACTIVE]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance & {
      requiresApproval: () => boolean;
      effectiveFromInput: () => string;
      effectiveFromMinInput: () => string;
    };
    instance.startSchedule(DRAFT);

    expect(instance.requiresApproval()).toBe(true);
    expect(instance.effectiveFromInput()).toBe(instance.effectiveFromMinInput());
    expect(instance.enforcementDateInput()).toBe(instance.effectiveFromMinInput());
    // Tomorrow, with no cooldown in the way.
    expect(instance.effectiveFromInput()).toBe(inputDaysFromNow(1));
  });

  it('opens on the end of the cooldown when it pushes the closest day past tomorrow', async () => {
    const recentlyActivated: AdminTermsVersion = {
      ...ACTIVE,
      effectiveFrom: new Date().toISOString(),
    };
    const { fixture } = await createFixture([recentlyActivated], {
      minDaysBetweenVersions: 15,
      fallbackLocale: 'es',
    });
    const instance = fixture.componentInstance as unknown as ScheduleInstance & {
      effectiveFromInput: () => string;
    };
    instance.startSchedule(DRAFT);

    const endOfCooldown = utcInputDaysAfter(recentlyActivated.effectiveFrom ?? '', 15);
    expect(instance.effectiveFromInput()).toBe(endOfCooldown);
    expect(instance.enforcementDateInput()).toBe(endOfCooldown);
  });

  it('keeps a deadline the admin picked by hand when effectiveFrom moves within its range', async () => {
    const { fixture } = await createFixture([DRAFT]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;
    instance.startSchedule(DRAFT);
    instance.setEffectiveFrom(inputDaysFromNow(5));
    instance.setRequiresApproval(true);
    const picked = inputDaysFromNow(20);
    instance.setEnforcementDate(picked);
    instance.setEffectiveFrom(inputDaysFromNow(10));

    expect(instance.enforcementDateInput()).toBe(picked);
  });

  it('pulls a hand-picked deadline along when effectiveFrom moves past it', async () => {
    const { fixture } = await createFixture([DRAFT]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;
    instance.startSchedule(DRAFT);
    instance.setEffectiveFrom(inputDaysFromNow(5));
    instance.setRequiresApproval(true);
    instance.setEnforcementDate(inputDaysFromNow(7));
    const later = inputDaysFromNow(12);
    instance.setEffectiveFrom(later);

    expect(instance.enforcementDateInput()).toBe(later);
  });

  it('asks for the deadline instead of silently using effectiveFrom when the field is cleared', async () => {
    const { fixture, service } = await createFixture([DRAFT]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;
    instance.startSchedule(DRAFT);
    instance.setEffectiveFrom(inputDaysFromNow(5));
    instance.setRequiresApproval(true);
    instance.setEnforcementDate('');
    instance.requestSchedule();

    expect(instance.scheduleError()).toBe('admin.legalTerms.errors.enforcementDateRequired');
    expect(instance.scheduleConfirmPending()).toBe(false);
    expect(service.schedule).not.toHaveBeenCalled();
  });

  it('rejects a deadline beyond the 90-day grace window', async () => {
    const { fixture } = await createFixture([DRAFT]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;
    instance.startSchedule(DRAFT);
    instance.setEffectiveFrom(inputDaysFromNow(5));
    instance.setRequiresApproval(true);
    instance.setEnforcementDate(inputDaysFromNow(5 + 91));
    instance.requestSchedule();

    expect(instance.scheduleError()).toBe('admin.legalTerms.errors.enforcementDateOutOfRange');
    expect(instance.scheduleConfirmPending()).toBe(false);
  });

  it('drops the pending request when the confirmation is cancelled or the POST fails', async () => {
    const { fixture, service } = await createFixture([DRAFT]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;
    instance.startSchedule(DRAFT);
    instance.setEffectiveFrom(inputDaysFromNow(5));

    instance.requestSchedule();
    expect(instance.scheduleConfirmPending()).toBe(true);
    instance.cancelScheduleConfirm();
    expect(instance.scheduleConfirmPending()).toBe(false);
    expect(instance.pendingSchedule()).toBeNull();

    (service.schedule as ReturnType<typeof vi.fn>).mockReturnValue(
      throwError(() => new Error('down')),
    );
    instance.requestSchedule();
    instance.confirmScheduleNotify();
    expect(instance.scheduleConfirmPending()).toBe(false);
    expect(instance.pendingSchedule()).toBeNull();
    expect(instance.scheduleError()).toBe('admin.legalTerms.errors.scheduleFailed');

    // A stray second confirm can't resubmit the stale dates.
    instance.confirmScheduleNotify();
    expect(service.schedule).toHaveBeenCalledTimes(1);
  });

  it('never shows the backend wording when the failure carries no contract code', async () => {
    const { fixture, service } = await createFixture([DRAFT]);
    const instance = fixture.componentInstance as unknown as ScheduleInstance;
    instance.startSchedule(DRAFT);
    instance.setEffectiveFrom(inputDaysFromNow(5));
    const problem = (code?: string): ProblemDetails =>
      ({ type: 'urn:x', title: 'T', status: 409, detail: 'raw backend detail', code }) as never;

    (service.schedule as ReturnType<typeof vi.fn>).mockReturnValue(
      throwError(() => new ApiError(problem(), null)),
    );
    instance.requestSchedule();
    instance.confirmScheduleNotify();
    expect(instance.scheduleError()).toBe('admin.legalTerms.errors.scheduleFailed');

    (service.schedule as ReturnType<typeof vi.fn>).mockReturnValue(
      throwError(() => new ApiError(problem('USERS_TERMS_VERSION_NOT_DRAFT'), null, 'resolved')),
    );
    instance.requestSchedule();
    instance.confirmScheduleNotify();
    expect(instance.scheduleError()).toBe('resolved');
  });

  it('names a version without a code by its draft label, never by its id', async () => {
    const { fixture } = await createFixture([CODELESS, ACTIVE]);
    const instance = fixture.componentInstance as unknown as {
      openReading: (version: AdminTermsVersion) => void;
      rowMenuLabel: (version: AdminTermsVersion) => string;
    };
    instance.openReading(CODELESS);
    fixture.detectChanges();
    await fixture.whenStable();

    const root = elementOf(fixture);
    const everything = [
      root.textContent ?? '',
      ...Array.from(root.querySelectorAll('*')).flatMap(node =>
        Array.from(node.attributes).map(attribute => attribute.value),
      ),
      instance.rowMenuLabel(CODELESS),
    ].join('\n');
    expect(everything).not.toContain('d9');
  });

  it('bounds effectiveFrom to tomorrow-30 days when there is no ACTIVE version yet', async () => {
    const { fixture } = await createFixture([DRAFT]);
    const instance = fixture.componentInstance as unknown as {
      startSchedule: (version: AdminTermsVersion) => void;
      effectiveFromMinInput: () => string;
      effectiveFromMaxInput: () => string;
    };
    instance.startSchedule(DRAFT);

    expect(instance.effectiveFromMinInput()).toBe(inputDaysFromNow(1));
    expect(instance.effectiveFromMaxInput()).toBe(inputDaysFromNow(30));
  });

  it('pushes the effectiveFrom minimum past tomorrow when the cooldown has not elapsed', async () => {
    const recentlyActivated: AdminTermsVersion = {
      ...ACTIVE,
      effectiveFrom: new Date().toISOString(),
    };
    const { fixture } = await createFixture([recentlyActivated], {
      minDaysBetweenVersions: 15,
      fallbackLocale: 'es',
    });
    const instance = fixture.componentInstance as unknown as {
      startSchedule: (version: AdminTermsVersion) => void;
      effectiveFromMinInput: () => string;
    };
    instance.startSchedule(DRAFT);

    // 15-day cooldown from today beats the "tomorrow" floor.
    expect(instance.effectiveFromMinInput()).toBe(
      utcInputDaysAfter(recentlyActivated.effectiveFrom ?? '', 15),
    );
  });

  it('computes the cooldown floor on the UTC calendar, matching the UTC midnight it sends', async () => {
    // Only Date is faked: "now" is a day after the active version, so the cooldown wins.
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-10-02T12:00:00Z'));
    try {
      const { fixture } = await createFixture(
        [{ ...ACTIVE, effectiveFrom: '2026-10-01T00:00:00Z' }],
        { minDaysBetweenVersions: 30, fallbackLocale: 'es' },
      );
      const instance = fixture.componentInstance as unknown as {
        effectiveFromMinInput: () => string;
      };

      // The backend's cooldown ends 2026-10-31T00:00Z. Local calendar arithmetic in UTC-3
      // read the active date as Sep 30 and offered 2026-10-30, which then failed with a 409.
      expect(instance.effectiveFromMinInput()).toBe('2026-10-31');
    } finally {
      vi.useRealTimers();
    }
  });

  it('rounds the cooldown floor up a day when the active version is not UTC midnight (DEC-T08 seed)', async () => {
    // The seed migration stamps effectiveFrom with the exact migration instant, not
    // midnight - unlike every admin-scheduled version, which is always UTC midnight.
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-10-18T10:00:00Z'));
    try {
      const { fixture } = await createFixture(
        [{ ...ACTIVE, effectiveFrom: '2026-10-18T03:45:17.912Z' }],
        { minDaysBetweenVersions: 7, fallbackLocale: 'es' },
      );
      const instance = fixture.componentInstance as unknown as {
        effectiveFromMinInput: () => string;
      };

      // Naive calendar-day arithmetic would offer 2026-10-25, whose UTC midnight the
      // backend's instant-based cooldown (2026-10-25T03:45:17.912Z) still rejects.
      expect(instance.effectiveFromMinInput()).toBe('2026-10-26');
    } finally {
      vi.useRealTimers();
    }
  });

  it('rejects an effectiveFrom outside the allowed window (e.g. today)', async () => {
    const { fixture, service } = await createFixture([DRAFT]);
    const instance = fixture.componentInstance as unknown as {
      startSchedule: (version: AdminTermsVersion) => void;
      effectiveFromInput: { set: (value: string) => void };
      requestSchedule: () => void;
    };
    instance.startSchedule(DRAFT);
    instance.effectiveFromInput.set(inputDaysFromNow(0)); // today: before the tomorrow floor
    instance.requestSchedule();
    fixture.detectChanges();

    expect(service.schedule).not.toHaveBeenCalled();
    expect(textOf(fixture)).toContain('admin.legalTerms.errors.effectiveFromOutOfRange');
  });

  it('has no "minimum days between publications" settings UI on the page', async () => {
    const { fixture } = await createFixture([]);
    expect(textOf(fixture)).not.toContain('admin.legalTerms.minDaysBetweenVersions');
  });

  it('deletes a draft after confirming', async () => {
    const { fixture, service } = await createFixture([DRAFT]);
    pageOf(fixture).onDraftMenu(DRAFT, { id: 'delete', label: '' });
    fixture.detectChanges();

    const modal = elementOf(fixture).querySelector('generic-confirm-modal');
    const confirmButton = Array.from(modal?.querySelectorAll('button') ?? []).find(
      button => button.textContent?.trim() === 'admin.legalTerms.delete',
    );
    const success = vi.spyOn(TestBed.inject(ToastService), 'success');
    confirmButton?.click();
    fixture.detectChanges();

    expect(service.deleteDraft).toHaveBeenCalledWith('d1');
    expect(success).toHaveBeenCalledWith('admin.legalTerms.toasts.draftDeleted');
  });

  it('cancels a scheduled version after confirming', async () => {
    const { fixture, service } = await createFixture([SCHEDULED]);
    findButton(fixture, 'admin.legalTerms.cancelSchedule')?.click();
    fixture.detectChanges();

    const modal = elementOf(fixture).querySelector('generic-confirm-modal');
    const confirmButton = Array.from(modal?.querySelectorAll('button') ?? []).find(
      button => button.textContent?.trim() === 'admin.legalTerms.cancelSchedule',
    );
    const success = vi.spyOn(TestBed.inject(ToastService), 'success');
    confirmButton?.click();
    fixture.detectChanges();

    expect(service.cancel).toHaveBeenCalledWith('s1');
    expect(success).toHaveBeenCalledWith('admin.legalTerms.toasts.scheduleCancelled');
  });

  it('closes the delete and cancel-schedule confirmations when the modal is dismissed', async () => {
    const { fixture, service } = await createFixture([DRAFT, SCHEDULED]);

    pageOf(fixture).requestDelete(DRAFT);
    fixture.detectChanges();
    fixture.debugElement.query(By.css('generic-confirm-modal')).triggerEventHandler('cancelled');
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('generic-confirm-modal')).toBeNull();

    findButton(fixture, 'admin.legalTerms.cancelSchedule')?.click();
    fixture.detectChanges();
    fixture.debugElement.query(By.css('generic-confirm-modal')).triggerEventHandler('cancelled');
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('generic-confirm-modal')).toBeNull();

    expect(service.deleteDraft).not.toHaveBeenCalled();
    expect(service.cancel).not.toHaveBeenCalled();
  });
});
