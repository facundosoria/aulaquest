import { WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpResourceRef } from '@angular/common/http';
import { describe, expect, it, vi } from 'vitest';

import { elementOf, textOf } from '../../../../testing/dom.testing';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { MyTermsHistoryPageResponse, TermsHistoryEvent } from '../../../../core/models/auth.model';
import { TermsNoticeSyncService } from '../../data-access/terms-notice-sync.service';
import { TermsService } from '../../data-access/terms.service';
import { MyTermsHistoryComponent } from './my-terms-history.component';

type EventsPage = MyTermsHistoryPageResponse;

interface FakeResource<T> {
  value: () => T | undefined;
  isLoading: () => boolean;
  error: () => unknown;
  reload: () => boolean;
}

/** Like Angular's `httpResource`, `value()` throws while `error()` is set. */
function fakeResource<T>(state: {
  value?: T;
  isLoading?: boolean;
  error?: unknown;
}): FakeResource<T> {
  return {
    value: (): T | undefined => {
      if (state.error) {
        throw new Error('Resource is currently in an error state', { cause: state.error });
      }
      return state.value;
    },
    isLoading: () => state.isLoading ?? false,
    error: () => state.error,
    reload: vi.fn(() => true),
  };
}

function eventsPage(events: TermsHistoryEvent[]): EventsPage {
  return { content: events, page: 0, size: 10, totalElements: events.length, totalPages: 1 };
}

/** The two counters the log listens to: the caller's own changes and the server's. */
const ownChanges = signal(0);
const serverChanges = signal(0);

async function createFixture(
  resource: FakeResource<EventsPage>,
): Promise<ComponentFixture<MyTermsHistoryComponent>> {
  ownChanges.set(0);
  serverChanges.set(0);
  await TestBed.configureTestingModule({
    imports: [MyTermsHistoryComponent],
    providers: [
      provideFakeI18n({ 'myTermsHistory.entryVersion': 'v. {{ version }}' }),
      {
        provide: TermsService,
        useValue: {
          myHistoryResource: (): HttpResourceRef<EventsPage | undefined> =>
            resource as unknown as HttpResourceRef<EventsPage | undefined>,
          ownAcceptanceChanges: ownChanges.asReadonly(),
        },
      },
      { provide: TermsNoticeSyncService, useValue: { serverChanges: serverChanges.asReadonly() } },
    ],
  }).compileComponents();
  return TestBed.createComponent(MyTermsHistoryComponent);
}

describe('MyTermsHistoryComponent', () => {
  it('shows its error with a retry when the log cannot be read', async () => {
    const resource = fakeResource<EventsPage>({ error: new Error('unavailable') });
    const fixture = await createFixture(resource);
    fixture.detectChanges();

    const callout = elementOf(fixture).querySelector('generic-callout[tone="danger"]');
    expect(callout?.textContent).toContain('myTermsHistory.loadError');
    callout?.querySelector<HTMLButtonElement>('button')?.click();
    expect(resource.reload).toHaveBeenCalledOnce();
  });

  it('shows an empty state when the account never accepted or revoked anything', async () => {
    const fixture = await createFixture(fakeResource({ value: eventsPage([]) }));
    fixture.detectChanges();
    expect(elementOf(fixture).textContent).toContain('myTermsHistory.empty');
    expect(elementOf(fixture).querySelector('.srow.stacked')).toBeNull();
  });

  it('puts the title on top and the events under it when there are events', async () => {
    const fixture = await createFixture(
      fakeResource({
        value: eventsPage([
          { versionCode: 'v1', eventType: 'ACCEPTED', occurredAt: '2025-01-01T00:00:00Z' },
        ]),
      }),
    );
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('.srow.stacked .events')).not.toBeNull();
  });

  it('lists ACCEPTED and REVOKED events with their version', async () => {
    const fixture = await createFixture(
      fakeResource({
        value: eventsPage([
          { versionCode: 'v1', eventType: 'ACCEPTED', occurredAt: '2025-01-01T00:00:00Z' },
          { versionCode: 'v1', eventType: 'REVOKED', occurredAt: '2025-06-01T00:00:00Z' },
          { versionCode: 'v2', eventType: 'ACCEPTED', occurredAt: '2025-06-02T00:00:00Z' },
        ]),
      }),
    );
    fixture.detectChanges();
    expect(elementOf(fixture).querySelectorAll('.event').length).toBe(3);
    expect(textOf(fixture)).toContain('v1');
    expect(textOf(fixture)).toContain('v2');
  });

  it('shows an early acceptance that a cancelled launch voided, so one version is not read as accepted twice', async () => {
    const fixture = await createFixture(
      fakeResource({
        value: eventsPage([
          { versionCode: 'v1.0.4', eventType: 'ACCEPTED', occurredAt: '2026-10-21T10:00:00Z' },
          { versionCode: 'v1.0.4', eventType: 'CANCELLED', occurredAt: '2026-10-22T10:00:00Z' },
          { versionCode: 'v1.0.4', eventType: 'ACCEPTED', occurredAt: '2026-10-24T10:00:00Z' },
        ]),
      }),
    );
    fixture.detectChanges();

    const kinds = Array.from(elementOf(fixture).querySelectorAll('.event')).map(
      node => node.textContent?.trim().split(' · ')[0],
    );
    expect(kinds).toEqual([
      'myTermsHistory.events.ACCEPTED',
      'myTermsHistory.events.CANCELLED',
      'myTermsHistory.events.ACCEPTED',
    ]);
    // Neither a good nor a bad thing: it is not coloured like the other two.
    const tone = (fixture.componentInstance as unknown as { tone: (type: string) => string }).tone;
    expect(['ACCEPTED', 'CANCELLED', 'REVOKED'].map(type => tone(type))).toEqual([
      'success',
      'neutral',
      'danger',
    ]);
  });

  it('hides the pager until there is more than a page, and counts the events meanwhile', async () => {
    const events = Array.from({ length: 20 }, (_, i) => ({
      versionCode: 'v1.0.' + i,
      eventType: 'ACCEPTED' as const,
      occurredAt: '2026-10-21T10:00:00Z',
    }));
    const fixture = await createFixture(fakeResource({ value: eventsPage(events) }));
    fixture.detectChanges();

    expect(elementOf(fixture).querySelector('generic-pagination')).toBeNull();
    expect(elementOf(fixture).querySelector('.count')?.textContent).toContain(
      'myTermsHistory.showingAll',
    );
  });

  it('says "one event" when there is a single one', async () => {
    const fixture = await createFixture(
      fakeResource({
        value: eventsPage([
          { versionCode: 'v1', eventType: 'ACCEPTED', occurredAt: '2026-10-21T10:00:00Z' },
        ]),
      }),
    );
    fixture.detectChanges();

    expect(elementOf(fixture).querySelector('.count')?.textContent).toContain(
      'myTermsHistory.showingOne',
    );
  });

  it('shows the pager once the events do not fit on a page', async () => {
    const events = Array.from({ length: 20 }, (_, i) => ({
      versionCode: 'v1.0.' + i,
      eventType: 'ACCEPTED' as const,
      occurredAt: '2026-10-21T10:00:00Z',
    }));
    const fixture = await createFixture(
      fakeResource({ value: { ...eventsPage(events), totalElements: 21, totalPages: 2 } }),
    );
    fixture.detectChanges();

    expect(elementOf(fixture).querySelector('generic-pagination')).toBeTruthy();
    expect(elementOf(fixture).querySelector('.count')).toBeNull();
  });

  it('is a row of the security tab, with its label and its help', async () => {
    const fixture = await createFixture(fakeResource({ value: eventsPage([]) }));
    fixture.detectChanges();
    const row = elementOf(fixture).querySelector('.srow');
    expect(row?.querySelector('.srow-label h3')?.textContent).toContain('myTermsHistory.title');
    expect(row?.querySelector('app-help-hint')).toBeTruthy();
  });

  it('reads the log again after the caller accepts or withdraws, without a page reload', async () => {
    const resource = fakeResource({ value: eventsPage([]) });
    const fixture = await createFixture(resource);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(resource.reload).not.toHaveBeenCalled();

    ownChanges.update(count => count + 1);
    await fixture.whenStable();
    expect(resource.reload).toHaveBeenCalledOnce();
  });

  it('takes a reader on a later page back to the first one, where the new entry lands', async () => {
    const resource = fakeResource({ value: eventsPage([]) });
    const fixture = await createFixture(resource);
    fixture.detectChanges();
    await fixture.whenStable();
    const page = (fixture.componentInstance as unknown as { page: WritableSignal<number> }).page;
    page.set(1);
    await fixture.whenStable();

    ownChanges.update(count => count + 1);
    await fixture.whenStable();
    expect(page()).toBe(0);
    expect(resource.reload).not.toHaveBeenCalled();
  });

  it('reads the log again when the terms changed on the server behind the caller', async () => {
    const resource = fakeResource({ value: eventsPage([]) });
    const fixture = await createFixture(resource);
    fixture.detectChanges();
    await fixture.whenStable();

    serverChanges.update(count => count + 1);
    await fixture.whenStable();
    expect(resource.reload).toHaveBeenCalledOnce();
  });

  it('keeps the entries on screen while it reads them again', async () => {
    const fixture = await createFixture(
      fakeResource({
        value: eventsPage([
          { versionCode: 'v1.0.1', eventType: 'ACCEPTED', occurredAt: '2026-10-21T10:00:00Z' },
        ]),
        isLoading: true,
      }),
    );
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('generic-spinner')).toBeNull();
    expect(textOf(fixture)).toContain('v1.0.1');
  });
});
