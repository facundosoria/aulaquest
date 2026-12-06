import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpResourceRef } from '@angular/common/http';
import { describe, expect, it, vi } from 'vitest';

import { elementOf, textOf } from '../../../../testing/dom.testing';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import {
  TermsHistoryPageResponse,
  TermsOfServiceDocument,
  TermsVersionHistoryEntry,
} from '../../../../core/models/auth.model';
import { TermsService } from '../../data-access/terms.service';
import { TermsHistoryComponent } from './terms-history.component';

type HistoryPage = TermsHistoryPageResponse;

interface FakeResource<T> {
  value: () => T | undefined;
  isLoading: () => boolean;
  error: () => unknown;
  hasValue: () => boolean;
  reload: () => boolean;
}

/**
 * Like Angular's `httpResource`, `value()` throws while `error()` is set, so a read before the
 * error branch fails the spec. The current terms never fail here: the service hands those out
 * through a view that does not throw.
 */
function fakeResource<T>(state: {
  value?: T;
  isLoading?: boolean;
  error?: unknown;
}): FakeResource<T> {
  return {
    value: (): T | undefined => {
      if (state.error)
        throw new Error('Resource is currently in an error state', { cause: state.error });
      return state.value;
    },
    isLoading: () => state.isLoading ?? false,
    error: () => state.error,
    hasValue: () => !state.error && state.value !== undefined,
    reload: vi.fn(() => true),
  };
}

function historyPage(entries: TermsVersionHistoryEntry[]): HistoryPage {
  return { content: entries, page: 0, size: 10, totalElements: entries.length, totalPages: 1 };
}

const ENTRY: TermsVersionHistoryEntry = {
  versionCode: 'v1',
  status: 'RETIRED',
  effectiveFrom: '2025-01-01T00:00:00Z',
  retiredAt: '2026-01-01T00:00:00Z',
  changeSummary: 'Primera version, ahora retirada.',
};

const FULL_DOC: TermsOfServiceDocument = {
  versionCode: 'v1',
  effectiveFrom: '2025-01-01T00:00:00Z',
  enforcementDate: null,
  changeSummary: ENTRY.changeSummary,
  sections: {
    STUDENT: 'Texto completo retirado para estudiantes.',
    PROFESSOR: 'Texto completo retirado para profesores.',
    GESTOR: 'Texto completo retirado para gestores.',
    ADMIN: 'Texto completo retirado para administradores.',
  },
  upcoming: null,
};

const CURRENT_DOC: TermsOfServiceDocument = {
  versionCode: 'v2',
  effectiveFrom: '2026-02-01T00:00:00Z',
  enforcementDate: null,
  changeSummary: 'Resumen de la vigente.',
  sections: {
    STUDENT: 'Texto vigente para estudiantes.',
    PROFESSOR: 'Texto vigente para profesores.',
    GESTOR: 'Texto vigente para gestores.',
    ADMIN: 'Texto vigente para administradores.',
  },
  upcoming: null,
};

interface Resources {
  history: FakeResource<HistoryPage>;
  version?: FakeResource<TermsOfServiceDocument>;
  current?: FakeResource<TermsOfServiceDocument>;
}

async function createFixture(
  resources: Resources,
): Promise<ComponentFixture<TermsHistoryComponent>> {
  const asDoc = (
    resource: FakeResource<TermsOfServiceDocument> | undefined,
  ): HttpResourceRef<TermsOfServiceDocument | undefined> =>
    (resource ?? fakeResource<TermsOfServiceDocument>({})) as unknown as HttpResourceRef<
      TermsOfServiceDocument | undefined
    >;
  await TestBed.configureTestingModule({
    imports: [TermsHistoryComponent],
    providers: [
      provideFakeI18n(),
      {
        provide: TermsService,
        useValue: {
          historyResource: (): HttpResourceRef<HistoryPage | undefined> =>
            resources.history as unknown as HttpResourceRef<HistoryPage | undefined>,
          versionResource: (): HttpResourceRef<TermsOfServiceDocument | undefined> =>
            asDoc(resources.version),
          currentTermsResource: (): HttpResourceRef<TermsOfServiceDocument | undefined> =>
            asDoc(resources.current),
        },
      },
    ],
  }).compileComponents();
  const fixture = TestBed.createComponent(TermsHistoryComponent);
  fixture.componentRef.setInput('role', 'STUDENT');
  return fixture;
}

function rows(fixture: ComponentFixture<TermsHistoryComponent>): HTMLElement[] {
  return Array.from(elementOf(fixture).querySelectorAll<HTMLElement>('.version-link'));
}

function clickRow(fixture: ComponentFixture<TermsHistoryComponent>, index: number): void {
  rows(fixture)[index].click();
  fixture.detectChanges();
}

describe('TermsHistoryComponent', () => {
  it('shows an empty state when there is no version at all', async () => {
    const fixture = await createFixture({ history: fakeResource({ value: historyPage([]) }) });
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('termsHistory.empty');
  });

  it('lists the current version first and then each retired one, by title only', async () => {
    const fixture = await createFixture({
      history: fakeResource({ value: historyPage([ENTRY]) }),
      current: fakeResource({ value: CURRENT_DOC }),
    });
    fixture.detectChanges();

    const titles = rows(fixture).map(row => row.textContent);
    expect(titles).toHaveLength(2);
    expect(titles[0]).toContain('termsHistory.currentEntryTitle');
    expect(titles[1]).toContain('termsHistory.entryTitle');
    expect(textOf(fixture)).not.toContain('Primera version, ahora retirada.');
    expect(textOf(fixture)).not.toContain('Resumen de la vigente.');
  });

  it('shows no pager when everything fits on a page', async () => {
    const fixture = await createFixture({
      history: fakeResource({ value: historyPage([ENTRY, { ...ENTRY, versionCode: 'v0' }]) }),
      current: fakeResource({ value: CURRENT_DOC }),
    });
    fixture.detectChanges();
    const root = elementOf(fixture);
    expect(rows(fixture)).toHaveLength(3);
    expect(root.querySelector('generic-pagination')).toBeNull();
  });

  it('lists the current version once even when the history also returns it', async () => {
    const fixture = await createFixture({
      history: fakeResource({
        value: historyPage([
          { ...ENTRY, versionCode: 'v2', status: 'ACTIVE', retiredAt: null },
          ENTRY,
        ]),
      }),
      current: fakeResource({ value: CURRENT_DOC }),
    });
    fixture.detectChanges();

    const titles = rows(fixture).map(row => row.textContent);
    expect(titles).toHaveLength(2);
    expect(titles[0]).toContain('termsHistory.currentEntryTitle');
  });

  it('keeps the layout and the pager while another page loads, without its old rows', async () => {
    const state = signal<{ value?: HistoryPage; isLoading?: boolean }>({
      value: { ...historyPage([ENTRY]), totalElements: 50, totalPages: 5 },
    });
    const live: FakeResource<HistoryPage> = {
      value: () => state().value,
      isLoading: () => state().isLoading ?? false,
      error: () => undefined,
      hasValue: () => state().value !== undefined,
      reload: vi.fn(() => true),
    };
    const fixture = await createFixture({ history: live });
    fixture.detectChanges();
    expect(rows(fixture)).toHaveLength(1);

    // Like httpResource when its request changes: loading, with no value until the page arrives.
    state.set({ isLoading: true });
    fixture.detectChanges();

    const root = elementOf(fixture);
    expect(root.querySelector('.srow.stacked')).not.toBeNull();
    expect(root.querySelector('generic-pagination')).not.toBeNull();
    // The rows of the page being left are not offered while the next one loads.
    expect(rows(fixture)).toHaveLength(0);
  });

  it('puts the title on top and the versions under it when there are versions', async () => {
    const fixture = await createFixture({
      history: fakeResource({ value: historyPage([ENTRY]) }),
      current: fakeResource({ value: CURRENT_DOC }),
    });
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('.srow.stacked .version-list')).not.toBeNull();
  });

  it('keeps the plain row, without stacking, when there is nothing to list', async () => {
    const fixture = await createFixture({ history: fakeResource({ value: historyPage([]) }) });
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('.srow.stacked')).toBeNull();
  });

  it('lists just the current version when there is nothing retired', async () => {
    const fixture = await createFixture({
      history: fakeResource({ value: historyPage([]) }),
      current: fakeResource({ value: CURRENT_DOC }),
    });
    fixture.detectChanges();
    expect(rows(fixture)).toHaveLength(1);
  });

  it('pages the retired versions only when they do not fit on one page', async () => {
    const many = { ...historyPage([ENTRY]), totalElements: 25, totalPages: 3 };
    const fixture = await createFixture({
      history: fakeResource({ value: many }),
      current: fakeResource({ value: CURRENT_DOC }),
    });
    fixture.detectChanges();
    const root = elementOf(fixture);
    expect(root.querySelector('generic-pagination')).toBeTruthy();
  });

  it('shows its error instead of freezing when the retired versions cannot be read', async () => {
    const history = fakeResource<HistoryPage>({ error: new Error('history unavailable') });
    const fixture = await createFixture({
      history,
      current: fakeResource({ value: CURRENT_DOC }),
    });
    fixture.detectChanges();

    const root = elementOf(fixture);
    const callout = root.querySelector('generic-callout[tone="danger"]');
    expect(callout?.textContent).toContain('termsHistory.loadError');
    callout?.querySelector<HTMLButtonElement>('button')?.click();
    expect(history.reload).toHaveBeenCalledOnce();
    expect(rows(fixture)).toHaveLength(1);
    clickRow(fixture, 0);
    expect(root.querySelector('generic-drawer')?.textContent).toContain(
      'Texto vigente para estudiantes.',
    );
  });

  it('opens the current version even when the one it replaced cannot be read', async () => {
    const fixture = await createFixture({
      history: fakeResource({ value: historyPage([ENTRY]) }),
      current: fakeResource({ value: CURRENT_DOC }),
      version: fakeResource<TermsOfServiceDocument>({ error: new Error('version unavailable') }),
    });
    fixture.detectChanges();

    clickRow(fixture, 0);
    expect(elementOf(fixture).querySelector('generic-drawer')?.textContent).toContain(
      'Texto vigente para estudiantes.',
    );
  });

  it('explains the section in the help button instead of under the title', async () => {
    const fixture = await createFixture({ history: fakeResource({ value: historyPage([ENTRY]) }) });
    fixture.detectChanges();
    const root = elementOf(fixture);
    expect(root.querySelector('app-help-hint')).toBeTruthy();
  });

  it('opens a drawer with the full text of the role section when a retired row is clicked', async () => {
    const fixture = await createFixture({
      history: fakeResource({ value: historyPage([ENTRY]) }),
      version: fakeResource({ value: FULL_DOC }),
    });
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('generic-drawer')).toBeNull();

    clickRow(fixture, 0);

    const drawer = elementOf(fixture).querySelector('generic-drawer');
    expect(drawer?.textContent).toContain('Texto completo retirado para estudiantes.');
    expect(drawer?.textContent).not.toContain('Texto completo retirado para profesores.');
    expect(drawer?.textContent).toContain(ENTRY.changeSummary);
  });

  it('offers reading a retired version again when its text cannot be read', async () => {
    const version = fakeResource<TermsOfServiceDocument>({ error: new Error('unavailable') });
    const fixture = await createFixture({
      history: fakeResource({ value: historyPage([ENTRY]) }),
      version,
    });
    fixture.detectChanges();

    clickRow(fixture, 0);

    const drawer = elementOf(fixture).querySelector('generic-drawer');
    const callout = drawer?.querySelector('generic-callout[tone="danger"]');
    expect(callout?.textContent).toContain('termsHistory.loadError');
    callout?.querySelector<HTMLButtonElement>('button')?.click();
    expect(version.reload).toHaveBeenCalledOnce();
  });

  it('opens the current version in a drawer with the text of the role', async () => {
    const fixture = await createFixture({
      history: fakeResource({ value: historyPage([ENTRY]) }),
      current: fakeResource({ value: CURRENT_DOC }),
    });
    fixture.detectChanges();

    clickRow(fixture, 0);

    const drawer = elementOf(fixture).querySelector('generic-drawer');
    expect(drawer?.textContent).toContain('Texto vigente para estudiantes.');
    expect(drawer?.textContent).toContain('Resumen de la vigente.');
  });

  it('offers withdrawing the acceptance only inside the current version drawer, and only when revocable', async () => {
    const fixture = await createFixture({
      history: fakeResource({ value: historyPage([ENTRY]) }),
      current: fakeResource({ value: CURRENT_DOC }),
      version: fakeResource({ value: FULL_DOC }),
    });
    fixture.detectChanges();
    const revokeButton = (): HTMLElement | null =>
      elementOf(fixture).querySelector('generic-drawer .revoke');

    clickRow(fixture, 0);
    expect(revokeButton()).toBeNull();

    fixture.componentRef.setInput('revocable', true);
    fixture.detectChanges();
    expect(revokeButton()).toBeTruthy();
  });

  it('never offers withdrawing from a retired version', async () => {
    const fixture = await createFixture({
      history: fakeResource({ value: historyPage([ENTRY]) }),
      current: fakeResource({ value: CURRENT_DOC }),
      version: fakeResource({ value: FULL_DOC }),
    });
    fixture.componentRef.setInput('revocable', true);
    fixture.detectChanges();

    clickRow(fixture, 1);

    expect(elementOf(fixture).querySelector('generic-drawer')).toBeTruthy();
    expect(elementOf(fixture).querySelector('generic-drawer .revoke')).toBeNull();
  });

  it('closes the drawer and then asks to withdraw', async () => {
    const fixture = await createFixture({
      history: fakeResource({ value: historyPage([]) }),
      current: fakeResource({ value: CURRENT_DOC }),
    });
    fixture.componentRef.setInput('revocable', true);
    fixture.detectChanges();
    let requests = 0;
    fixture.componentInstance.revokeRequested.subscribe(() => requests++);

    clickRow(fixture, 0);
    elementOf(fixture).querySelector<HTMLButtonElement>('generic-drawer .revoke button')?.click();
    fixture.detectChanges();

    expect(requests).toBe(1);
    expect(elementOf(fixture).querySelector('generic-drawer')).toBeNull();
  });

  it('offers accepting the current version only when acceptable', async () => {
    const fixture = await createFixture({
      history: fakeResource({ value: historyPage([ENTRY]) }),
      current: fakeResource({ value: CURRENT_DOC }),
      version: fakeResource({ value: FULL_DOC }),
    });
    fixture.detectChanges();
    const accept = (): HTMLElement | null =>
      elementOf(fixture).querySelector('generic-drawer .accept');

    clickRow(fixture, 0);
    expect(accept()).toBeNull();

    fixture.componentRef.setInput('acceptable', true);
    fixture.detectChanges();
    expect(accept()).toBeTruthy();
  });

  it('never offers accepting a retired version', async () => {
    const fixture = await createFixture({
      history: fakeResource({ value: historyPage([ENTRY]) }),
      current: fakeResource({ value: CURRENT_DOC }),
      version: fakeResource({ value: FULL_DOC }),
    });
    fixture.componentRef.setInput('acceptable', true);
    fixture.detectChanges();

    clickRow(fixture, 1);

    expect(elementOf(fixture).querySelector('generic-drawer')).toBeTruthy();
    expect(elementOf(fixture).querySelector('generic-drawer .accept')).toBeNull();
  });

  it('closes the drawer and then asks to accept', async () => {
    const fixture = await createFixture({
      history: fakeResource({ value: historyPage([]) }),
      current: fakeResource({ value: CURRENT_DOC }),
    });
    fixture.componentRef.setInput('acceptable', true);
    fixture.detectChanges();
    let requests = 0;
    fixture.componentInstance.acceptRequested.subscribe(() => requests++);

    clickRow(fixture, 0);
    elementOf(fixture).querySelector<HTMLButtonElement>('generic-drawer .accept button')?.click();
    fixture.detectChanges();

    expect(requests).toBe(1);
    expect(elementOf(fixture).querySelector('generic-drawer')).toBeNull();
  });

  it('tells its owner when the current version is opened, but not a retired one', async () => {
    const fixture = await createFixture({
      history: fakeResource({ value: historyPage([ENTRY]) }),
      current: fakeResource({ value: CURRENT_DOC }),
      version: fakeResource({ value: FULL_DOC }),
    });
    fixture.detectChanges();
    let opened = 0;
    fixture.componentInstance.currentOpened.subscribe(() => opened++);

    clickRow(fixture, 1);
    expect(opened).toBe(0);

    clickRow(fixture, 0);
    expect(opened).toBe(1);
  });

  it('puts Close first in the footer and the main action last, to its right', async () => {
    const fixture = await createFixture({
      history: fakeResource({ value: historyPage([ENTRY]) }),
      current: fakeResource({ value: CURRENT_DOC }),
    });
    fixture.componentRef.setInput('acceptable', true);
    fixture.componentRef.setInput('revocable', true);
    fixture.detectChanges();

    clickRow(fixture, 0);

    const drawer = elementOf(fixture).querySelector('generic-drawer');
    const footer = Array.from(drawer?.querySelectorAll('.actions button') ?? []);
    expect(footer.map(button => button.textContent?.trim())).toEqual([
      'termsHistory.close',
      'termsHistory.revoke',
      'termsHistory.accept',
    ]);
    // Same order as the upcoming version: what it says, what changed, then the text.
    const order = Array.from(
      drawer?.querySelectorAll('.change-summary, app-terms-section-change, .terms-text') ?? [],
    ).map(node => node.className || node.tagName.toLowerCase());
    expect(order).toEqual(['change-summary', 'app-terms-section-change', 'terms-text']);
  });

  it('closes the drawer from its close button', async () => {
    const fixture = await createFixture({
      history: fakeResource({ value: historyPage([ENTRY]) }),
      version: fakeResource({ value: FULL_DOC }),
    });
    fixture.detectChanges();
    clickRow(fixture, 0);

    const close = Array.from(
      elementOf(fixture).querySelectorAll<HTMLButtonElement>('generic-drawer .actions button'),
    ).find(button => button.textContent?.includes('termsHistory.close'));
    close?.click();
    fixture.detectChanges();

    expect(elementOf(fixture).querySelector('generic-drawer')).toBeNull();
  });
});
