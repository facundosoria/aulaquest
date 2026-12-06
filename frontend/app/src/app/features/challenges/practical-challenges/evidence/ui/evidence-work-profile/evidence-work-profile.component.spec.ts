import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { FakeResizeObserver } from '../../../../../../core/testing/fake-resize-observer';
import { EvidenceWorkProfileComponent } from './evidence-work-profile.component';

const url = '/api/practical-challenge/assessment/attempts/a1/evidence/timeline';

const item = (type: string, second: number, preview: object | null = null): object => ({
  eventId: `${type}-${second}`,
  sessionId: 's1',
  type,
  serverTs: new Date(Date.UTC(2026, 0, 1, 10, 0, second)).toISOString(),
  preview,
});

describe('EvidenceWorkProfileComponent', () => {
  let fixture: ComponentFixture<EvidenceWorkProfileComponent>;
  let http: HttpTestingController;

  const settle = async (): Promise<void> => {
    for (let round = 0; round < 3; round++) {
      TestBed.tick();
      await new Promise<void>(resolve => setTimeout(resolve, 0));
    }
    fixture.detectChanges();
  };
  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  beforeEach(() => {
    // The chart watches its size with a ResizeObserver once its engine has loaded, which jsdom
    // does not have. When an earlier file of the process already loaded the engine, that happens
    // while this spec still runs and throws "ResizeObserver is not defined" as an unhandled error.
    vi.stubGlobal('ResizeObserver', FakeResizeObserver);
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideSpanishI18n()],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(EvidenceWorkProfileComponent);
    fixture.componentRef.setInput('attemptId', 'a1');
  });
  afterEach(() => {
    try {
      http.verify({ ignoreCancelled: true });
    } finally {
      fixture.destroy();
      TestBed.resetTestingModule();
      vi.unstubAllGlobals();
    }
  });

  const start = async (): Promise<void> => {
    fixture.detectChanges();
    await settle();
  };

  it('reads only the five types it needs and lists the absences and the pastes in words', async () => {
    await start();
    const first = http.expectOne(request => request.url === url);
    expect(first.request.params.get('type')).toBe(
      'APP_FOCUS_GAINED,APP_FOCUS_LOST,EDITOR_INSERTION,EDITOR_PASTE,FILE_CHANGED',
    );
    expect(first.request.params.get('limit')).toBe('500');
    first.flush({
      items: [
        item('FILE_CHANGED', 5, { addedLines: 10, removedLines: 0 }),
        item('APP_FOCUS_LOST', 20),
        item('APP_FOCUS_GAINED', 80),
      ],
      nextCursor: 'c1',
    });
    await settle();
    const second = http.expectOne(request => request.url === url);
    expect(second.request.params.get('cursor')).toBe('c1');
    second.flush({
      items: [item('EDITOR_PASTE', 90, { subject: 'Main.java' })],
      nextCursor: null,
    });
    await settle();
    const page = fixture.componentInstance;
    expect(page.points().length).toBe(1);
    expect(page.absences().length).toBe(1);
    expect(page.insertions().length).toBe(1);
    expect(text()).toContain('1 min 0 s');
    expect(text()).toContain('Fuera de la app');
    expect(text()).toContain('Pegado');
    expect(text()).toContain('Main.java');
    // The absences one by one are in the process: only their total is here, and the table lists the pastes.
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('generic-table').length).toBe(1);
    expect(fixture.componentInstance.hint()).toContain('Burbuja rosa');
    expect((fixture.nativeElement as HTMLElement).querySelector('.work__legend')).toBeNull();
    expect(text()).toContain('Fuera de la app en total: 1 min 0 s en 1 salidas');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-evidence-info-hint button'),
    ).not.toBeNull();
  });

  it('goes to the event of a point of the line and of a paste, and ignores a point without one', async () => {
    await start();
    const chosen: string[] = [];
    fixture.componentInstance.eventSelected.subscribe(id => chosen.push(id));
    http
      .expectOne(request => request.url === url)
      .flush({
        items: [
          { ...item('FILE_CHANGED', 5, { addedLines: 3 }), eventId: 'file-1' },
          { ...item('EDITOR_PASTE', 9, { subject: 'Main.java' }), eventId: 'paste-1' },
        ],
        nextCursor: null,
      });
    await settle();
    const page = fixture.componentInstance;

    page.onPoint({ seriesId: 'work-profile-code', dataIndex: 0, data: { eventId: 'file-1' } });
    page.onPoint({ seriesId: 'work-profile-code', dataIndex: 1, data: { eventId: null } });
    page.onPoint({ seriesId: 'work-profile-code', dataIndex: 2, data: null });
    const tables = (fixture.nativeElement as HTMLElement).querySelectorAll('generic-table');
    tables[tables.length - 1].querySelector<HTMLElement>('tbody tr')?.click();

    expect(chosen).toEqual(['file-1', 'paste-1']);
  });

  it('says there is nothing to show when the attempt recorded none of those events', async () => {
    await start();
    http.expectOne(request => request.url === url).flush({ items: [], nextCursor: null });
    await settle();
    expect(text()).toContain('No hay cambios de código ni salidas de la app');
  });

  it('draws the chart when lines were added', async () => {
    await start();
    http
      .expectOne(request => request.url === url)
      .flush({
        items: [item('FILE_CHANGED', 1, { addedLines: 4, subject: 'a.java' })],
        nextCursor: null,
      });
    await settle();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('generic-time-chart')).not.toBeNull();
  });

  it('does not draw empty axes when no line was added', async () => {
    await start();
    http
      .expectOne(request => request.url === url)
      .flush({
        items: [item('FILE_CHANGED', 1, { addedLines: 0, subject: 'a.java' })],
        nextCursor: null,
      });
    await settle();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('generic-time-chart')).toBeNull();
    expect(text()).toContain('Sin actividad registrada');
  });

  it('keeps an absence that was still open and offers a retry on a failed read', async () => {
    await start();
    http
      .expectOne(request => request.url === url)
      .flush('boom', {
        status: 500,
        statusText: 'Error',
      });
    await settle();
    expect(fixture.componentInstance.failed()).toBe(true);
    fixture.componentInstance.load();
    http
      .expectOne(request => request.url === url)
      .flush({
        items: [item('APP_FOCUS_LOST', 10), item('FILE_CHANGED', 70, { addedLines: 3 })],
        nextCursor: null,
      });
    await settle();
    expect(fixture.componentInstance.failed()).toBe(false);
    expect(fixture.componentInstance.absences()[0].toMs).toBeNull();
  });

  it('warns that the totals may be incomplete when the pages never end', async () => {
    await start();
    for (let page = 0; page < 40; page++) {
      http
        .expectOne(request => request.url === url)
        .flush({ items: [item('FILE_CHANGED', page, { addedLines: 1 })], nextCursor: `c${page}` });
      await settle();
    }
    expect(fixture.componentInstance.truncated()).toBe(true);
    expect(text()).toContain('los totales pueden estar incompletos');
  });
});
