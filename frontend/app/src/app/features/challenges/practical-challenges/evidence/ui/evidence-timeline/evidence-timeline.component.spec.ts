import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { CdkVirtualScrollViewport } from '@angular/cdk/scrolling';

import { vi } from 'vitest';

import { DECORATIVE_ICON_NAMES, GenericIcon } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { RegionalFormatService } from '../../../../../../core/format';
import { EvidenceGap, TimelineItem } from '../../evidence-panel.models';
import {
  EvidenceTimelineComponent,
  type EvidenceReference,
  TIMELINE_TYPE_FILTERS,
} from './evidence-timeline.component';

/** One timeline item, minimal but complete. */
const item = (overrides: Partial<TimelineItem> = {}): TimelineItem => ({
  eventId: 'evt-1',
  sessionId: 's-1',
  type: 'FILE_CHANGED',
  serverTs: '2026-01-01T00:00:00Z',
  clientTs: null,
  confidence: 'ATTESTED',
  confidenceExplanation: 'observed',
  confidenceReferences: [],
  source: 'SERVER',
  summary: 'changed Main.java',
  payloadAvailable: false,
  payloadErased: false,
  flagCodes: [],
  ...overrides,
});

/** A preview that names nothing and counts nothing; tests set only what they read. */
const preview: NonNullable<TimelineItem['preview']> = {
  subject: null,
  detail: null,
  addedLines: null,
  removedLines: null,
  lines: null,
  characters: null,
  bytes: null,
  applied: null,
};

/** One gap, a time-anchored silence by default. */
const gap = (overrides: Partial<EvidenceGap> = {}): EvidenceGap => ({
  kind: 'HEARTBEAT_GAP',
  from: 0,
  to: 0,
  fromAt: '2026-01-01T00:10:00Z',
  toAt: '2026-01-01T00:15:00Z',
  status: 'UNEXPLAINED',
  ...overrides,
});

/**
 * The timeline of DSH-003/DSH-009/DSH-010: it renders each item with its
 * confidence and flags, offers the two filters of CON-502, and exposes the
 * load-more / retry affordances without ever showing a verdict.
 */
describe('EvidenceTimelineComponent', () => {
  let fixture: ComponentFixture<EvidenceTimelineComponent>;
  let component: EvidenceTimelineComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EvidenceTimelineComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(EvidenceTimelineComponent);
    component = fixture.componentInstance;
  });

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  const render = (items: readonly TimelineItem[]): void => {
    fixture.componentRef.setInput('items', items);
    fixture.detectChanges();
    const element = fixture.debugElement.query(By.directive(CdkVirtualScrollViewport))
      ?.nativeElement as HTMLElement | undefined;
    if (element && typeof element.scrollTo !== 'function') {
      element.scrollTo = vi.fn();
    }
  };

  /** Paints the virtual rows: the viewport only renders them once it has a height. */
  const renderRows = async (count = 1): Promise<void> => {
    const viewport = fixture.debugElement.query(By.directive(CdkVirtualScrollViewport))
      .componentInstance as CdkVirtualScrollViewport;
    Object.defineProperty(viewport.elementRef.nativeElement, 'clientHeight', { value: 500 });
    viewport.checkViewportSize();
    viewport.setRenderedRange({ start: 0, end: count });
    await Promise.resolve();
    await fixture.whenStable();
    fixture.detectChanges();
  };

  afterEach(() => {
    try {
      fixture.destroy();
      vi.restoreAllMocks();
      vi.unstubAllGlobals();
    } finally {
      TestBed.resetTestingModule();
    }
  });

  it('names the subject of a fact in its row, not only its type', async () => {
    render([
      item({
        preview: {
          subject: 'src/Main.java',
          detail: 'MODIFY',
          addedLines: 4,
          removedLines: 2,
          lines: null,
          characters: null,
          bytes: null,
          applied: null,
        },
      }),
    ]);
    await renderRows();

    const row = (fixture.nativeElement as HTMLElement).querySelector('.timeline__row');
    expect(row?.querySelector('.timeline__subject')?.textContent).toContain('src/Main.java');
    expect(row?.querySelector('.timeline__qualifier')?.textContent).toContain('Modificación');
    expect(row?.querySelector('.timeline__qualifier')?.textContent).toContain('+4');
    // The type stays visible as its own label, so group > type > fact reads in order.
    expect(row?.querySelector('.timeline__kind')?.textContent).toContain(
      'Cambio de archivo capturado',
    );
  });

  it('names the provider, the model and the credential of an AI answer in its row', async () => {
    render([
      item({
        type: 'AI_RESPONSE',
        preview: { ...preview, provider: 'gemini', model: 'gem-y', credentialScope: 'STUDENT' },
      }),
    ]);
    await renderRows();

    const qualifier = (fixture.nativeElement as HTMLElement).querySelector('.timeline__qualifier');
    expect(qualifier?.textContent).toContain('gemini');
    expect(qualifier?.textContent).toContain('gem-y');
    expect(qualifier?.textContent).toContain('Key del alumno');
  });

  it('says in the row of a terminal command whether the student or the agent ran it', async () => {
    render([
      item({
        type: 'PTY_COMMAND',
        preview: { ...preview, subject: 'tpi-run dotnet run', launchedBy: 'AGENT' },
      }),
    ]);
    await renderRows();

    const qualifier = (fixture.nativeElement as HTMLElement).querySelector('.timeline__qualifier');
    expect(qualifier?.textContent).toContain('Agente');
  });

  it('shows the skipped key, the classifier mark and the token cap in the row', async () => {
    render([
      item({
        type: 'AI_RESPONSE',
        preview: {
          ...preview,
          skippedKeys: [{ provider: 'gemini', reason: 'provider_not_admitted' }],
          classifierStatus: 'UNREADABLE',
        },
      }),
      item({
        eventId: 'e2',
        type: 'AI_POLICY_DENIED',
        preview: {
          ...preview,
          detail: 'TOKEN_CAP',
          tokenCap: { usedTokens: 5200, capTokens: 5000, assistance: 'AGENT' },
        },
      }),
      item({
        eventId: 'e3',
        type: 'AI_POLICY_DENIED',
        preview: {
          ...preview,
          detail: 'ASSISTANT_CLASSIFIER_UNAVAILABLE',
          classifierStatus: 'UNAVAILABLE',
        },
      }),
    ]);
    await renderRows();

    const qualifiers = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.timeline__qualifier'),
    ).map(node => node.textContent ?? '');
    expect(qualifiers[0]).toContain('Se salteó la key de Gemini: el curso no admite ese proveedor');
    expect(qualifiers[0]).toContain('intención ilegible, se aplicó el filtro');
    expect(qualifiers[1]).toContain('Tope de tokens alcanzado');
    expect(qualifiers[1]).toContain('usó 5200 de 5000');
    expect(qualifiers[1]).toContain('Agente');
    expect(qualifiers[2]).toContain('Clasificador de intención no disponible');
    expect(qualifiers[2]).toContain('sin clasificar');
  });

  it('adds nothing about the origin when the preview of an AI answer has none', async () => {
    render([item({ type: 'AI_RESPONSE', preview: { ...preview } })]);
    await renderRows();

    expect((fixture.nativeElement as HTMLElement).querySelector('.timeline__qualifier')).toBeNull();
  });

  it('falls back to the event type when the record carries no preview', async () => {
    render([item({ preview: null })]);
    await renderRows();

    const row = (fixture.nativeElement as HTMLElement).querySelector('.timeline__row');
    expect(row?.querySelector('.timeline__subject')?.textContent).toContain(
      'Cambio de archivo capturado',
    );
    expect(row?.querySelector('.timeline__kind')).toBeNull();
  });

  describe('agent turns', () => {
    /** The AI requests of one agent turn: its question first, then one continuation per further step. */
    const turnRequests = (count: number, turnId = 'turn-1'): TimelineItem[] =>
      Array.from({ length: count }, (_, index) =>
        item({
          eventId: `req-${turnId}-${index}`,
          type: 'AI_REQUEST',
          serverTs: `2026-01-01T00:00:0${index}Z`,
          preview: { ...preview, turnId, continuation: index > 0 },
        }),
      );

    it('folds the continuation requests into the turn of their question', async () => {
      render(turnRequests(5));
      await renderRows(5);

      expect(component.rows().length).toBe(1);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('.timeline__turn-toggle'),
      ).toBeNull();
    });

    it('keeps the requests without a turn flat and still folds a turn whose question is not loaded', () => {
      render([
        ...turnRequests(3).map(request => ({ ...request, preview: { ...preview } })),
        ...turnRequests(3, 'turn-2').slice(1),
      ]);

      expect(component.rows().length).toBe(4);
    });

    it('does not mix the steps of two turns', () => {
      render([...turnRequests(3), ...turnRequests(2, 'turn-2')]);

      expect(component.rows().length).toBe(2);
    });
  });

  it('hides the capture bookkeeping by default and shows it with the switch, losing nothing', () => {
    render([
      item({ eventId: 'work', type: 'FILE_CHANGED' }),
      item({ eventId: 'beat', type: 'HEARTBEAT' }),
      item({
        eventId: 'auto',
        type: 'GIT_PUSH_ACCEPTED',
        preview: { ...preview, detail: 'AUTO_PERIODIC' },
      }),
      item({
        eventId: 'asked',
        type: 'GIT_PUSH_ACCEPTED',
        preview: { ...preview, detail: 'STUDENT' },
      }),
    ]);
    expect(component.visibleItems().map(row => row.eventId)).toEqual(['work', 'asked']);
    expect(component.items().length).toBe(4);
    expect(text()).toContain('2 eventos del sistema ocultos');

    component.showTechnical.set(true);
    fixture.detectChanges();
    expect(component.visibleItems().map(row => row.eventId)).toEqual([
      'work',
      'beat',
      'auto',
      'asked',
    ]);
    expect(text()).toContain('Se muestran los 2 eventos del sistema');
  });

  it('hides the starter loaded when the session opened, and shows it with the switch', () => {
    const file = (eventId: string, op: string, serverTs: string): TimelineItem =>
      item({
        eventId,
        type: 'FILE_CHANGED',
        serverTs,
        preview: { ...preview, detail: op },
      });
    render([
      file('starter', 'CREATE', '2026-10-31T16:20:41Z'),
      file('typed', 'MODIFY', '2026-10-31T16:21:30Z'),
      file('later', 'CREATE', '2026-10-31T16:25:00Z'),
    ]);
    fixture.componentRef.setInput('sessions', [
      {
        sessionId: 's-1',
        state: 'CLOSED',
        startedAt: '2026-10-31T16:20:39Z',
        endedAt: null,
        chainVerdict: 'OK',
      },
    ]);
    fixture.detectChanges();
    expect(component.visibleItems().map(row => row.eventId)).toEqual(['typed', 'later']);

    component.showTechnical.set(true);
    expect(component.visibleItems().map(row => row.eventId)).toEqual(['starter', 'typed', 'later']);
  });

  it('keeps a technical type visible when the professor narrows the list to it', () => {
    render([item({ eventId: 'work' }), item({ eventId: 'beat', type: 'HEARTBEAT' })]);
    fixture.componentRef.setInput('typeSelections', ['HEARTBEAT']);
    fixture.detectChanges();
    expect(component.visibleItems().map(row => row.eventId)).toEqual(['beat']);
  });

  it('filters the list and chronology by the five shared evidence groups', () => {
    render([
      item({ eventId: 'file', type: 'FILE_CHANGED' }),
      item({ eventId: 'session', type: 'SESSION_STARTED' }),
      item({ eventId: 'run', type: 'RUN_FINISHED' }),
      item({ eventId: 'ai', type: 'AI_RESPONSE' }),
      item({ eventId: 'quality', type: 'BATCH_REJECTED' }),
    ]);
    for (const [group, id] of [
      ['workspace', 'file'],
      ['connection', 'session'],
      ['execution', 'run'],
      ['ai', 'ai'],
      ['quality', 'quality'],
    ]) {
      fixture.componentRef.setInput('groupSelections', [group]);
      fixture.detectChanges();
      expect(component.eventDots().map(dot => dot.key)).toEqual([id]);
    }
    fixture.componentRef.setInput('groupSelections', []);
    fixture.detectChanges();
    expect(component.eventDots().length).toBe(5);
  });

  it('names each row by its trail filter with a tile, never by confidence keys', async () => {
    render([
      item({ eventId: 'file', type: 'FILE_CHANGED' }),
      item({ eventId: 'tutor', type: 'AI_REQUEST', serverTs: '2026-01-01T00:01:00Z' }),
      item({ eventId: 'command', type: 'PTY_COMMAND', serverTs: '2026-01-01T00:02:00Z' }),
      item({ eventId: 'paste', type: 'EDITOR_PASTE', serverTs: '2026-01-01T00:03:00Z' }),
    ]);
    await renderRows(4);
    const root = fixture.nativeElement as HTMLElement;
    const tiles = Array.from(root.querySelectorAll('.timeline__symbol')).map(tile =>
      tile.getAttribute('data-category'),
    );
    expect(tiles).toEqual(['files', 'ai', 'terminal', 'other']);
    const icons = fixture.debugElement
      .queryAll(By.css('.timeline__symbol generic-icon'))
      .map(icon => (icon.componentInstance as GenericIcon).name());
    expect(icons).toEqual(['folder', 'bot', 'chevron', 'edit']);
    // The sober look does not draw the kit's decorative glyphs, so no tile may depend on one.
    expect(icons.filter(name => DECORATIVE_ICON_NAMES.has(name))).toEqual([]);
    expect(root.querySelector('.timeline__row')?.textContent).not.toContain(
      'Comprobado por el servidor',
    );
  });

  it('keys the identity colors with a named legend and gives each marker its kind', () => {
    render([
      item({ eventId: 'file', type: 'FILE_CHANGED' }),
      item({ eventId: 'tutor', type: 'AI_REQUEST', serverTs: '2026-01-01T01:00:00Z' }),
    ]);
    const root = fixture.nativeElement as HTMLElement;
    const legend = root.querySelector('.timeline__legend');
    expect(legend?.getAttribute('aria-label')).toBe('Colores por tipo de evento');
    expect(
      Array.from(legend?.querySelectorAll('li') ?? []).map(entry => [
        entry.querySelector('.timeline__swatch')?.getAttribute('data-category'),
        entry.textContent?.trim(),
      ]),
    ).toEqual([
      ['files', 'Archivos'],
      ['ai', 'Tutor IA'],
      ['terminal', 'Terminal'],
      ['other', 'Otros'],
    ]);
    expect(
      Array.from(root.querySelectorAll('.timeline__dot')).map(dot =>
        dot.getAttribute('data-category'),
      ),
    ).toEqual(['files', 'ai']);
  });

  it('leaves a marker of mixed kinds without a single identity color', () => {
    render([
      item({ eventId: 'file', type: 'FILE_CHANGED' }),
      item({ eventId: 'tutor', type: 'AI_REQUEST', serverTs: '2026-01-01T00:00:01Z' }),
    ]);
    expect(component.chartMarkers()[0].count).toBe(2);
    expect(component.chartMarkers()[0].category).toBe('');
  });

  it('uses the clustered-events icon instead of implying all nearby events belong to the first group', () => {
    render([
      item({ eventId: 'file', type: 'FILE_CHANGED' }),
      item({ eventId: 'request', type: 'AI_REQUEST' }),
    ]);
    const root = fixture.nativeElement as HTMLElement;
    expect(component.chartMarkers()[0].count).toBe(2);
    const icon = fixture.debugElement.query(By.css('.timeline__dot--cluster generic-icon'));
    expect((icon.componentInstance as GenericIcon).name()).toBe('more-vertical');
    expect(root.querySelector('.timeline__dot--cluster')?.getAttribute('aria-label')).toContain(
      '2 eventos cercanos',
    );
  });

  it('keeps pagination available when a selected group has no loaded events yet', () => {
    fixture.componentRef.setInput('hasMore', true);
    render([item()]);
    const next = vi.fn();
    component.loadMore.subscribe(next);
    fixture.componentRef.setInput('groupSelections', ['ai']);
    fixture.detectChanges();
    expect(component.rows()).toEqual([]);
    expect(text()).toContain('cargados');
    expect(text()).not.toContain('historia completa');
    component.onScrolledIndex(0);
    expect(next).toHaveBeenCalled();
  });

  it('offers a search and the trail filters, never a confidence select', () => {
    render([item()]);
    const root = fixture.nativeElement as HTMLElement;
    const filters = root.querySelector('.timeline__filters');
    expect(filters?.getAttribute('role')).toBe('search');
    expect(filters?.querySelector('generic-search-field')).not.toBeNull();
    expect(component.categoryOptions().map(option => option.label)).toEqual([
      'Todos',
      'Archivos',
      'Tutor IA',
      'Terminal',
      'Otros',
    ]);
    expect(filters?.querySelector('generic-popover')).toBeNull();
    expect(root.querySelector('generic-select[label="Confianza"]')).toBeNull();
  });

  it('narrows the loaded rows by free text without asking the server again', () => {
    render([
      item({ eventId: 'service', preview: { ...preview, subject: 'src/ProductoService.java' } }),
      item({ eventId: 'test', preview: { ...preview, subject: 'src/ProductoServiceTest.java' } }),
      item({ eventId: 'command', type: 'PTY_COMMAND' }),
    ]);
    const emitted: unknown[] = [];
    component.filtersChanged.subscribe(value => emitted.push(value));

    component.query.set('servicetest');
    fixture.detectChanges();
    expect(component.rows().map(row => (row.kind === 'item' ? row.item.eventId : ''))).toEqual([
      'test',
    ]);
    expect(component.loadedMessage()).toContain('1 visibles de 3');

    component.clearFilters();
    fixture.detectChanges();
    expect(component.rows().length).toBe(3);
    expect(emitted).toEqual([]);
  });

  it('selects every type of a trail filter, recorded or not, so an empty filter shows nothing', () => {
    render([item()]);
    fixture.componentRef.setInput('availableTypes', ['FILE_CHANGED', 'FUTURE_EVENT']);
    fixture.detectChanges();
    expect(component.categoryTypes('files')).toEqual(['FILE_CHANGED', 'FILE_SNAPSHOT']);
    expect(component.categoryTypes('ai')).toContain('AI_RESPONSE');
    expect(component.categoryTypes('terminal')).toContain('GIT_PUSH_ACCEPTED');
    expect(component.categoryTypes('other')).toContain('FUTURE_EVENT');
    expect(component.categoryTypes('other')).toContain('EDITOR_PASTE');
    expect(component.categoryTypes('other')).not.toContain('FILE_CHANGED');
  });

  it('emits the types of the chosen trail filter and clears them for all events', () => {
    render([item()]);
    fixture.componentRef.setInput('confidenceFilter', 'ATTESTED');
    fixture.detectChanges();
    const emitted: unknown[] = [];
    component.filtersChanged.subscribe(value => emitted.push(value));

    component.onCategory(['files']);
    fixture.componentRef.setInput('typeSelections', ['FILE_CHANGED', 'FILE_SNAPSHOT']);
    fixture.detectChanges();
    expect(component.category()).toBe('files');
    component.onCategory(['all']);
    fixture.componentRef.setInput('typeSelections', []);
    fixture.detectChanges();

    expect(emitted).toEqual([
      {
        type: null,
        types: ['FILE_CHANGED', 'FILE_SNAPSHOT'],
        groups: [],
        confidence: 'ATTESTED',
      },
      { type: null, types: [], groups: [], confidence: 'ATTESTED' },
    ]);
    expect(component.category()).toBe('all');
  });

  it('shows no trail filter as active when a chart or a signal narrows the list', () => {
    render([item()]);
    fixture.componentRef.setInput('typeSelections', ['RUN_FINISHED']);
    fixture.detectChanges();
    component.showExternalSelection();
    expect(component.category()).toBe('');
    fixture.componentRef.setInput('typeSelections', []);
    fixture.detectChanges();
    expect(component.category()).toBe('all');
  });

  it('keeps the event help and the mark action in the inspector, outside the row button', async () => {
    const fact = item({ payloadAvailable: true });
    render([fact]);
    fixture.componentRef.setInput('selectedItem', fact);
    fixture.componentRef.setInput('detailState', 'loading');
    fixture.detectChanges();
    await renderRows();
    const root = fixture.nativeElement as HTMLElement;
    const help = root.querySelector('app-evidence-event-help');
    expect(help).not.toBeNull();
    expect(help?.closest('.timeline__row-hit')).toBeNull();
    expect(help?.closest('.timeline__detail-actions')?.textContent).toContain('Agregar marca');
    expect(root.querySelector('.timeline__summary')?.textContent?.trim()).toBe(
      'Cambio de archivo capturado',
    );
    expect(root.querySelector('.timeline__summary')?.textContent).not.toContain('Origen');
    expect(root.querySelector('.timeline__detail-meta app-confidence-label')).not.toBeNull();
    expect(root.querySelector('button button')).toBeNull();
    const marks: TimelineItem[] = [];
    component.markRequested.subscribe(value => marks.push(value));
    root
      .querySelector<HTMLButtonElement>('.timeline__detail-actions generic-button button')!
      .click();
    expect(marks).toEqual([fact]);
  });

  it('closes the inspector from its own button and with Escape, gaps included', () => {
    const fact = item({
      eventId: 'evt-a',
      serverTs: '2026-01-01T00:05:00Z',
      payloadAvailable: true,
    });
    render([fact, item({ eventId: 'evt-b', serverTs: '2026-01-01T00:20:00Z' })]);
    fixture.componentRef.setInput('gaps', [gap()]);
    let closed = 0;
    component.detailClosed.subscribe(() => (closed += 1));
    const root = fixture.nativeElement as HTMLElement;
    const close = (): HTMLButtonElement | null =>
      root.querySelector<HTMLButtonElement>(
        '.timeline__detail-actions button[aria-label="Cerrar el panel de evidencia"]',
      );

    component.selectRow(0, fact);
    fixture.componentRef.setInput('selectedItem', fact);
    fixture.detectChanges();
    expect(close()?.textContent).toContain('Cerrar');
    close()!.click();
    // The container answers the close by dropping the open fact.
    fixture.componentRef.setInput('selectedItem', null);
    fixture.detectChanges();
    expect(closed).toBe(1);
    expect(component.inspectedItem()).toBeNull();
    expect(text()).toContain('Elegí un momento del recorrido');

    component.selectRow(1);
    fixture.detectChanges();
    expect(component.inspectedGap()).toEqual(gap());
    root
      .querySelector('.timeline__detail-pane')!
      .dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();
    expect(component.inspectedGap()).toBeNull();
    expect(close()).toBeNull();
  });

  it('keeps the signal chip on the qualifier line, so a flagged row needs no third line', async () => {
    render([
      item({ flagCodes: ['CLOCK_SKEW'], preview: { ...preview, subject: 'src/Main.java' } }),
      item({ eventId: 'evt-2', serverTs: '2026-01-01T00:01:00Z', flagCodes: ['A', 'B'] }),
    ]);
    await renderRows(2);

    const summaries = (fixture.nativeElement as HTMLElement).querySelectorAll('.timeline__summary');
    expect(summaries[0].children.length).toBe(2);
    expect(summaries[0].querySelector('.timeline__qualifier-text')?.textContent).toContain(
      'Cambio de archivo capturado',
    );
    expect(
      summaries[0].querySelector('.timeline__qualifier .timeline__flag')?.textContent,
    ).toContain('1 señal');
    // A flagged record without a preview still gets the line, holding only the chip.
    expect(summaries[1].children.length).toBe(2);
    expect(summaries[1].querySelector('.timeline__qualifier-text')).toBeNull();
    expect(
      summaries[1].querySelector('.timeline__qualifier .timeline__flag')?.textContent,
    ).toContain('2 señales');
  });

  it('groups nearby chronology markers without dropping events from the list', () => {
    render([
      item({ eventId: 'first', serverTs: '2026-01-01T00:00:00Z' }),
      item({ eventId: 'second', serverTs: '2026-01-01T00:00:01Z' }),
      item({ eventId: 'last', serverTs: '2026-01-01T01:00:00Z' }),
    ]);
    expect(component.rows().length).toBe(3);
    expect(component.chartMarkers().length).toBe(2);
    expect(component.chartMarkers()[0].count).toBe(2);
    expect(component.chartMarkers()[0].rowIndex).toBe(0);
    expect(component.chartMarkers()[0].ariaLabel).toContain('2 eventos');
  });

  it('keeps a single instant centered with a readable session band and a useful time scale', () => {
    render([item()]);
    expect(component.eventDots()[0].position).toBe(50);
    expect(component.sessionBands()[0].width).toBeGreaterThanOrEqual(14);
    expect(component.timelineTicks().length).toBeGreaterThan(0);
    expect(component.chartMarkers()[0].name).toContain('Cambio de archivo');
    expect(component.chartMarkers()[0].icon).toBe('folder');
    expect(component.viewportContentHeight()).toBe(component.rowHeight() + 2);
  });

  it('omits the finished pager instead of reserving a footer row', () => {
    render([item()]);
    expect((fixture.nativeElement as HTMLElement).querySelector('.timeline__pager')).toBeNull();
  });

  it('opens a resizable inline detail pane beside the list without a modal drawer', () => {
    render([item()]);
    fixture.componentRef.setInput('selectedItem', item());
    fixture.componentRef.setInput('detailState', 'ready');
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const pane = root.querySelector('.timeline__detail-pane');
    expect(pane).not.toBeNull();
    expect(root.querySelector('generic-drawer')).toBeNull();
    expect(root.querySelector('.timeline__list-col')).not.toBeNull();
    expect(text()).toContain('Origen del registro');
    expect(text()).toContain('Recepción en el servidor');
    expect(text()).toContain('No dice nada sobre la intención');
    expect(pane?.querySelectorAll('.timeline__detail-head').length).toBe(1);
  });

  it('measures the list column, updates row height and cleans up its observer', () => {
    fixture.destroy();
    const callbacks: ResizeObserverCallback[] = [];
    const observe = vi.fn();
    const unobserve = vi.fn();
    const disconnect = vi.fn();
    vi.stubGlobal(
      'ResizeObserver',
      class {
        constructor(callback: ResizeObserverCallback) {
          callbacks.push(callback);
        }
        observe = observe;
        unobserve = unobserve;
        disconnect = disconnect;
      },
    );
    fixture = TestBed.createComponent(EvidenceTimelineComponent);
    component = fixture.componentInstance;
    render([item()]);
    expect(observe).toHaveBeenCalled();
    const resize = (width: number): void =>
      callbacks.forEach(callback =>
        callback([{ contentRect: { width } } as ResizeObserverEntry], {} as ResizeObserver),
      );
    resize(260);
    expect(component.rowHeight()).toBe(88);
    resize(1200);
    expect(component.rowHeight()).toBe(76);
    fixture.destroy();
    expect(unobserve).toHaveBeenCalled();
    expect(disconnect).toHaveBeenCalled();
  });

  it('restores a scrolled list after appending rather than moving the reader to the start', () => {
    render([item()]);
    const viewport = component.viewport()!;
    vi.spyOn(viewport, 'getOffsetToRenderedContentStart').mockReturnValue(96);
    vi.spyOn(viewport, 'getRenderedRange').mockReturnValue({ start: 1, end: 2 });
    const scroll = vi.spyOn(viewport, 'scrollToIndex').mockImplementation(() => undefined);
    const frames: FrameRequestCallback[] = [];
    vi.spyOn(window, 'requestAnimationFrame').mockImplementation(callback => {
      frames.push(callback);
      return frames.length;
    });
    component.savePosition();
    render([item(), item({ eventId: 'evt-2' })]);
    frames.forEach(callback => callback(0));
    expect(scroll).toHaveBeenCalledWith(1, 'auto');
  });

  it('renders an empty time window, trailing gaps and confidence changes without inventing anchors', () => {
    render([]);
    expect(component.sessionBands()).toEqual([]);
    expect(component.timelineTicks()).toEqual([]);
    fixture.componentRef.setInput('gaps', [gap()]);
    fixture.detectChanges();
    expect(component.rows()).toEqual([{ kind: 'gap', gap: gap() }]);
    expect(component.flagCountLabel(1)).not.toContain('evidencePanel.');
    expect(component.flagCountLabel(2)).not.toContain('evidencePanel.');
    expect(component.clockSkewLabel(null)).not.toContain('evidencePanel.');
  });

  it('offers the type filters of the real event catalog', () => {
    // A type no producer writes would only return an empty page, so the list
    // mirrors the backend catalog instead of a made-up set.
    expect(TIMELINE_TYPE_FILTERS).toContain('FILE_CHANGED');
    expect(TIMELINE_TYPE_FILTERS).toContain('SESSION_STARTED');
    expect(TIMELINE_TYPE_FILTERS).toContain('GIT_PUSH_ACCEPTED');
    expect(TIMELINE_TYPE_FILTERS).toContain('AI_RESPONSE');
    expect(TIMELINE_TYPE_FILTERS).toContain('EDITOR_PASTE');
    expect(TIMELINE_TYPE_FILTERS).toContain('BATCH_REJECTED');
  });

  it('maps each item to one row, keeping its payload', () => {
    const first = item({ eventId: 'evt-a' });
    render([first]);

    expect(component.rows()).toEqual([{ kind: 'item', item: first }]);
  });

  it('formats the server instant in local time, never the raw ISO string', () => {
    const serverTs = '2026-01-01T00:05:00Z';
    render([item({ serverTs })]);

    const shown = TestBed.inject(RegionalFormatService).dateTime(serverTs);
    expect(component.timestamp(serverTs)).toBe(shown);
    expect(component.timestamp(serverTs)).not.toContain('T00:05:00Z');
  });

  it('orders loaded events by server time and places them on the horizontal overview', () => {
    render([
      item({ eventId: 'later', serverTs: '2026-01-01T00:20:00Z' }),
      item({ eventId: 'earlier', serverTs: '2026-01-01T00:05:00Z' }),
    ]);

    expect(component.rows()).toEqual([
      { kind: 'item', item: item({ eventId: 'earlier', serverTs: '2026-01-01T00:05:00Z' }) },
      { kind: 'item', item: item({ eventId: 'later', serverTs: '2026-01-01T00:20:00Z' }) },
    ]);
    expect(component.eventDots().map(dot => dot.key)).toEqual(['earlier', 'later']);
    const positions = component.eventDots().map(dot => dot.position);
    expect(positions[0]).toBeGreaterThan(0);
    expect(positions[1]).toBeLessThan(100);
    expect(positions[0]).toBeLessThan(positions[1]);
  });

  it('reports the loaded count and the complete-history state', () => {
    render([item()]);
    fixture.componentRef.setInput('hasMore', false);
    fixture.detectChanges();

    expect(text()).toContain('historia completa');
  });

  it('shows the load-more affordance while more pages exist', () => {
    render([item()]);
    fixture.componentRef.setInput('hasMore', true);
    fixture.detectChanges();

    expect(text()).toContain('Cargar más eventos');
  });

  it('shows the retry affordance when the last page failed', () => {
    render([item()]);
    fixture.componentRef.setInput('pageFailed', true);
    fixture.detectChanges();

    expect(text()).toContain('Reintentar');
  });

  it('reports the loading state in the count message', () => {
    render([item()]);
    fixture.componentRef.setInput('loading', true);
    fixture.detectChanges();

    expect(component.loadedMessage()).toContain('Cargando más eventos');
  });

  it('tracks a row by its event id, never by index (DSH-010)', () => {
    const first = item({ eventId: 'evt-a' });
    const second = item({ eventId: 'evt-b' });

    expect(component.trackRow(0, { kind: 'item', item: first })).toBe('evt-a');
    expect(component.trackRow(0, { kind: 'item', item: second })).toBe('evt-b');
  });

  it('labels a row accessibly with its event name and confidence', () => {
    expect(component.rowLabel({ kind: 'item', item: item() })).toBe(
      'Cambio de archivo capturado · Comprobado por el servidor',
    );
  });

  it('names the signals of a flagged row, not only its dashed frame', () => {
    expect(component.rowLabel({ kind: 'item', item: item({ flagCodes: ['CLOCK_SKEW'] }) })).toBe(
      'Cambio de archivo capturado · Comprobado por el servidor · 1 señal',
    );
  });

  it('detects CLOCK_SKEW for the client-timestamp affordance', () => {
    expect(component.hasClockSkew(item({ flagCodes: [] }))).toBe(false);
    expect(component.hasClockSkew(item({ flagCodes: ['CLOCK_SKEW'] }))).toBe(true);
  });

  it('highlights the flag-selected event row, not by colour alone (#6443)', () => {
    render([item({ eventId: 'evt-1' }), item({ eventId: 'evt-2' })]);
    expect(component.isRowHighlighted('evt-1')).toBe(false);

    fixture.componentRef.setInput('highlightEventId', 'evt-2');
    fixture.detectChanges();

    expect(component.isRowHighlighted('evt-2')).toBe(true);
    expect(component.isRowHighlighted('evt-1')).toBe(false);
  });

  it('does not highlight an event that is not part of the loaded rows', () => {
    render([item({ eventId: 'evt-1' })]);
    fixture.componentRef.setInput('highlightEventId', 'evt-99');
    fixture.detectChanges();

    expect(
      component
        .rows()
        .every(row => row.kind !== 'item' || !component.isRowHighlighted(row.item.eventId)),
    ).toBe(true);
  });

  it('keeps signal frames on chart markers and captured rows independently of selection', async () => {
    render([
      item({ eventId: 'evt-flagged', flagCodes: ['CLOCK_SKEW'] }),
      item({ eventId: 'evt-plain', serverTs: '2026-01-01T00:01:00Z' }),
    ]);
    await renderRows(2);

    const rows = (): NodeListOf<HTMLElement> =>
      (fixture.nativeElement as HTMLElement).querySelectorAll('.timeline__row');
    expect(rows()[0].classList.contains('timeline__row--flagged')).toBe(true);
    expect(rows()[1].classList.contains('timeline__row--flagged')).toBe(false);
    expect(component.eventDots().map(dot => dot.highlighted)).toEqual([true, false]);

    fixture.componentRef.setInput('highlightEventId', 'evt-plain');
    fixture.detectChanges();
    fixture.componentRef.setInput('highlightEventId', null);
    fixture.detectChanges();

    expect(rows()[0].classList.contains('timeline__row--flagged')).toBe(true);
    expect(rows()[0].textContent).toContain('1 señal');
    expect(rows()[1].classList.contains('timeline__row--highlighted')).toBe(false);
    expect(component.eventDots().map(dot => dot.highlighted)).toEqual([true, false]);
  });

  it('interleaves a time-anchored gap between the events around its window (DSH-003)', () => {
    render([
      item({ eventId: 'evt-a', serverTs: '2026-01-01T00:05:00Z' }),
      item({ eventId: 'evt-b', serverTs: '2026-01-01T00:20:00Z' }),
    ]);
    fixture.componentRef.setInput('gaps', [gap()]);
    fixture.detectChanges();

    expect(component.rows()).toEqual([
      { kind: 'item', item: item({ eventId: 'evt-a', serverTs: '2026-01-01T00:05:00Z' }) },
      { kind: 'gap', gap: gap() },
      { kind: 'item', item: item({ eventId: 'evt-b', serverTs: '2026-01-01T00:20:00Z' }) },
    ]);
  });

  it('places a gap whose window closes before every event at the start', () => {
    render([item({ serverTs: '2026-01-01T00:20:00Z' })]);
    fixture.componentRef.setInput('gaps', [gap({ toAt: '2026-01-01T00:10:00Z' })]);
    fixture.detectChanges();

    expect(component.rows()).toEqual([
      { kind: 'gap', gap: gap({ toAt: '2026-01-01T00:10:00Z' }) },
      { kind: 'item', item: item({ serverTs: '2026-01-01T00:20:00Z' }) },
    ]);
  });

  it('appends a sequence gap, which carries no window, after the events', () => {
    render([item({ eventId: 'evt-a' })]);
    fixture.componentRef.setInput('gaps', [
      gap({ kind: 'SEQ_GAP', from: 5, to: 9, fromAt: null, toAt: null }),
    ]);
    fixture.detectChanges();

    expect(component.rows()).toEqual([
      { kind: 'item', item: item({ eventId: 'evt-a' }) },
      { kind: 'gap', gap: gap({ kind: 'SEQ_GAP', from: 5, to: 9, fromAt: null, toAt: null }) },
    ]);
  });

  it('keeps one row per event when the gap list is empty', () => {
    render([item({ eventId: 'evt-a' }), item({ eventId: 'evt-b' })]);

    expect(component.rows().every(row => row.kind === 'item')).toBe(true);
    expect(component.rows().length).toBe(2);
  });

  it('tracks a gap row by its kind, range, window and status', () => {
    const seqGap = gap({ kind: 'SEQ_GAP', from: 5, to: 9, fromAt: null, toAt: null });
    const silenceB = gap({ fromAt: '2026-01-01T00:30:00Z', toAt: '2026-01-01T00:35:00Z' });

    expect(component.trackRow(0, { kind: 'gap', gap: seqGap })).toBe(
      'gap-SEQ_GAP-5-9---UNEXPLAINED',
    );
    expect(component.trackRow(1, { kind: 'gap', gap: silenceB })).toBe(
      'gap-HEARTBEAT_GAP-0-0-2026-01-01T00:30:00Z-2026-01-01T00:35:00Z-UNEXPLAINED',
    );
  });

  it('labels a gap row accessibly with its kind, range and status', () => {
    const silence = component.rowLabel({ kind: 'gap', gap: gap() });

    const formatter = TestBed.inject(RegionalFormatService);
    const from = formatter.dateTime('2026-01-01T00:10:00Z');
    const to = formatter.dateTime('2026-01-01T00:15:00Z');
    expect(silence).toBe(`Hueco por latido (${from} a ${to}), Sin explicación registrada`);

    const seq = component.rowLabel({
      kind: 'gap',
      gap: gap({ kind: 'SEQ_GAP', from: 5, to: 9, fromAt: null, toAt: null }),
    });

    expect(seq).toBe('Hueco de secuencia (del 5 al 9), Sin explicación registrada');
  });

  it('requests the next page when the visible window nears the end', () => {
    render([item(), item({ eventId: 'evt-2' })]);
    fixture.componentRef.setInput('hasMore', true);
    fixture.detectChanges();
    const emitted: unknown[] = [];
    component.loadMore.subscribe(() => emitted.push(undefined));

    component.onScrolledIndex(0);

    expect(emitted.length).toBe(1);
  });

  it('never prefetches while a page is already in flight', () => {
    render([item()]);
    fixture.componentRef.setInput('hasMore', true);
    fixture.componentRef.setInput('loading', true);
    fixture.detectChanges();
    const emitted: unknown[] = [];
    component.loadMore.subscribe(() => emitted.push(undefined));

    component.onScrolledIndex(0);

    expect(emitted.length).toBe(0);
  });

  it('never prefetches once the timeline is exhausted', () => {
    render([item()]);
    fixture.componentRef.setInput('hasMore', false);
    fixture.detectChanges();
    const emitted: unknown[] = [];
    component.loadMore.subscribe(() => emitted.push(undefined));

    component.onScrolledIndex(0);

    expect(emitted.length).toBe(0);
  });

  it('maps the item payload flags to the tri-state of the detail action', () => {
    expect(
      component.detailActionState(item({ payloadAvailable: true, payloadErased: false })),
    ).toBe('available');
    expect(
      component.detailActionState(item({ payloadAvailable: false, payloadErased: true })),
    ).toBe('erased');
    expect(component.detailActionState(item({ payloadAvailable: true, payloadErased: true }))).toBe(
      'erased',
    );
    expect(
      component.detailActionState(item({ payloadAvailable: false, payloadErased: false })),
    ).toBe('unavailable');
  });

  it('opens the detail of the clicked row, and follows the last row clicked', () => {
    const first = item({ eventId: 'evt-a', payloadAvailable: true });
    const second = item({ eventId: 'evt-b', payloadAvailable: true });
    render([first, second]);
    const emitted: TimelineItem[] = [];
    component.detailRequested.subscribe(value => emitted.push(value));

    component.selectRow(0, first);
    component.selectRow(1, second);

    // The detail follows the last click instead of staying pinned to the first.
    expect(emitted.map(value => value.eventId)).toEqual(['evt-a', 'evt-b']);
  });

  it('marks the clicked row on the chart', () => {
    render([item({ eventId: 'evt-a' }), item({ eventId: 'evt-b' })]);

    component.selectRow(1, item({ eventId: 'evt-b' }));

    expect(component.selectedTimelineRow()).toBe(1);
  });

  it('never opens a detail for a row whose payload cannot be read', () => {
    const unavailable = item({ payloadAvailable: false, payloadErased: false });
    render([unavailable]);
    const emitted: TimelineItem[] = [];
    component.detailRequested.subscribe(value => emitted.push(value));

    component.selectRow(0, unavailable);

    // The chart still marks the row; only the read is skipped.
    expect(component.selectedTimelineRow()).toBe(0);
    expect(emitted).toEqual([]);
  });

  it('marks a gap row without opening any detail', () => {
    render([item({ eventId: 'evt-a' })]);
    const emitted: TimelineItem[] = [];
    component.detailRequested.subscribe(value => emitted.push(value));

    component.selectRow(1);

    expect(component.selectedTimelineRow()).toBe(1);
    expect(emitted).toEqual([]);
  });

  it('reports a row picked in the list, so the signal mark can be dropped', () => {
    render([item({ eventId: 'evt-a' })]);
    let selected = 0;
    component.rowSelected.subscribe(() => (selected += 1));

    component.selectRow(0, item({ eventId: 'evt-a' }));

    expect(selected).toBe(1);
  });

  it('shows a signal fact in the inspector without reading its content', () => {
    const fact = item({ eventId: 'evt-b', payloadAvailable: true });
    render([item({ eventId: 'evt-a' }), fact]);
    const requested: TimelineItem[] = [];
    let picked = 0;
    component.detailRequested.subscribe(value => requested.push(value));
    component.rowSelected.subscribe(() => (picked += 1));

    fixture.componentRef.setInput('highlightEventId', 'evt-b');
    fixture.detectChanges();

    expect(component.inspectedItem()).toEqual(fact);
    expect(component.inspectedIndex()).toBe(1);
    expect(requested).toEqual([]);
    expect(picked).toBe(0);
    expect(text()).toContain('Ver detalle');
  });

  it('follows a link of the open detail and offers to go back to where it came from', () => {
    const turn = item({ eventId: 'evt-a', payloadAvailable: true });
    const output = item({ eventId: 'evt-b', payloadAvailable: true });
    render([turn, output]);
    const requested: string[] = [];
    const references: EvidenceReference[] = [];
    component.detailRequested.subscribe(value => requested.push(value.eventId));
    component.referenceRequested.subscribe(value => references.push(value));
    fixture.componentRef.setInput('selectedItem', turn);
    fixture.detectChanges();
    expect(component.backTarget()).toBeNull();

    component.openDetailById('evt-b');
    fixture.componentRef.setInput('selectedItem', output);
    fixture.detectChanges();
    expect(requested).toEqual(['evt-b']);
    expect(component.backTarget()).toEqual(turn);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[data-testid="detail-back"]'),
    ).not.toBeNull();

    component.goBack();
    fixture.componentRef.setInput('selectedItem', turn);
    fixture.detectChanges();
    expect(requested).toEqual(['evt-b', 'evt-a']);
    expect(component.backTarget()).toBeNull();

    component.openDetailById('evt-unloaded');
    expect(references).toEqual([{ eventId: 'evt-unloaded' }]);
    component.openDetail(output);
    expect(component.backTarget()).toBeNull();
  });

  it('opens the output of a command of a turn, and asks the page when it is not loaded', () => {
    const turn = item({ eventId: 'evt-turn', type: 'AI_REQUEST', payloadAvailable: true });
    const command = item({
      eventId: 'evt-cmd',
      type: 'PTY_COMMAND',
      serverTs: '2026-01-01T00:01:00Z',
    });
    const chunk = item({
      eventId: 'evt-out',
      type: 'PTY_OUTPUT',
      serverTs: '2026-01-01T00:01:01Z',
      payloadAvailable: true,
    });
    render([turn, command, chunk]);
    const requested: string[] = [];
    const references: EvidenceReference[] = [];
    component.detailRequested.subscribe(value => requested.push(value.eventId));
    component.referenceRequested.subscribe(value => references.push(value));
    fixture.componentRef.setInput('selectedItem', turn);
    fixture.detectChanges();

    component.openOutputOf('evt-cmd');
    expect(requested).toEqual(['evt-out']);
    fixture.componentRef.setInput('selectedItem', chunk);
    fixture.detectChanges();
    expect(component.backTarget()).toEqual(turn);

    render([turn]);
    fixture.componentRef.setInput('selectedItem', turn);
    fixture.detectChanges();
    component.openOutputOf('evt-cmd');
    expect(references).toEqual([{ eventId: 'evt-cmd', output: true }]);
    fixture.componentRef.setInput('selectedItem', chunk);
    fixture.detectChanges();
    expect(component.backTarget()).toEqual(turn);
  });

  it('walks the sequence from the inspector, gaps included', () => {
    const first = item({ eventId: 'evt-a', serverTs: '2026-01-01T00:05:00Z' });
    const last = item({
      eventId: 'evt-b',
      serverTs: '2026-01-01T00:20:00Z',
      payloadAvailable: true,
    });
    render([first, last]);
    fixture.componentRef.setInput('gaps', [gap()]);
    fixture.detectChanges();
    const requested: string[] = [];
    component.detailRequested.subscribe(value => requested.push(value.eventId));

    component.selectRow(0, first);
    component.step(1);
    fixture.detectChanges();
    expect(component.inspectedGap()).toEqual(gap());
    expect(text()).toContain('Intervalo sin evidencia');
    expect(text()).toContain('2 de 3 en la secuencia');

    component.step(1);
    expect(requested).toEqual(['evt-b']);
    fixture.componentRef.setInput('selectedItem', last);
    fixture.detectChanges();
    expect(component.inspectedIndex()).toBe(2);
    component.step(1);
    expect(component.inspectedIndex()).toBe(2);
  });

  it('reveals a gap the container points at once its row is loaded', () => {
    render([]);
    let picked = 0;
    component.rowSelected.subscribe(() => (picked += 1));
    component.revealGap(gap());
    fixture.detectChanges();
    expect(component.inspectedGap()).toBeNull();

    fixture.componentRef.setInput('items', [item({ serverTs: '2026-01-01T00:20:00Z' })]);
    fixture.componentRef.setInput('gaps', [gap()]);
    fixture.detectChanges();

    expect(component.inspectedGap()).toEqual(gap());
    expect(picked).toBe(0);
  });

  it('reports a dot picked on the chart, so the signal mark can be dropped', () => {
    render([item({ eventId: 'evt-a' })]);
    let selected = 0;
    component.rowSelected.subscribe(() => (selected += 1));

    component.scrollToRow(0);

    // Picking a dot is the professor navigating on their own: the mark must go.
    expect(selected).toBe(1);
  });

  describe('agent turns and actions', () => {
    const turn = 'turn-1';
    const agentItems = (): TimelineItem[] => [
      item({
        eventId: 'req',
        type: 'AI_REQUEST',
        serverTs: '2026-01-01T00:00:00Z',
        preview: { ...preview, turnId: turn },
      }),
      item({
        eventId: 'list',
        type: 'AI_TOOL_CALL',
        serverTs: '2026-01-01T00:00:03Z',
        preview: {
          ...preview,
          subject: '.',
          detail: 'list_dir',
          turnId: turn,
          toolKind: 'LIST',
          toolCallId: 'c1',
        },
      }),
      item({
        eventId: 'edit',
        type: 'AI_TOOL_CALL',
        serverTs: '2026-01-01T00:00:10Z',
        preview: {
          ...preview,
          subject: 'src/A.js',
          turnId: turn,
          toolKind: 'EDIT',
          toolCallId: 'c2',
        },
      }),
      item({
        eventId: 'resolved',
        type: 'AGENT_EDIT_RESOLVED',
        serverTs: '2026-01-01T00:00:12Z',
        preview: {
          ...preview,
          subject: 'src/A.js',
          detail: 'ACCEPTED',
          turnId: turn,
          toolCallId: 'c2',
        },
      }),
      item({
        eventId: 'changed',
        type: 'FILE_CHANGED',
        serverTs: '2026-01-01T00:00:13Z',
        preview: {
          ...preview,
          subject: 'src/A.js',
          detail: 'MODIFY',
          addedLines: 3,
          removedLines: 1,
        },
      }),
      item({
        eventId: 'resp',
        type: 'AI_RESPONSE',
        serverTs: '2026-01-01T00:00:20Z',
        preview: { ...preview, turnId: turn },
      }),
    ];
    const rowIds = (): string[] =>
      component.rows().map(row => (row.kind === 'item' ? row.item.eventId : 'gap'));

    it('shows a turn as one row with what it did, and opens it only to reveal an event', async () => {
      render(agentItems());

      expect(rowIds()).toEqual(['req']);
      await renderRows();
      const row = (fixture.nativeElement as HTMLElement).querySelector('.timeline__row');
      expect(row?.textContent).toContain('Turno del agente');
      expect(row?.textContent).toContain('1 paso');
      expect(row?.textContent).toContain('2 herramientas');
      expect(row?.textContent).toContain('1 edición');
      expect(row?.querySelector('.timeline__turn-toggle')).toBeNull();

      fixture.componentRef.setInput('highlightEventId', 'list');
      fixture.detectChanges();

      expect(rowIds()).toEqual(['req', 'list', 'edit', 'resp']);
    });

    it('names the category above its subfilters and says how the tutor rows group', () => {
      render(agentItems());
      component.onCategory(['ai']);
      fixture.detectChanges();

      expect(text()).toContain('Dentro de Tutor IA');
      expect(text()).toContain('cada turno es una sola fila');
      const group = (fixture.nativeElement as HTMLElement).querySelector(
        '.timeline__subfilters [role="group"]',
      );
      expect(group?.getAttribute('aria-label')).toBe('Dentro de Tutor IA');

      component.onSubfilter(['aiRequests']);
      fixture.detectChanges();
      expect(text()).toContain('sin agrupar por turno');
    });

    it('names the row of a turn with the question that opened it', async () => {
      render(agentItems());
      fixture.componentRef.setInput('turnQuestions', new Map([[turn, 'Agregá la validación']]));
      fixture.detectChanges();
      await renderRows();

      const row = (fixture.nativeElement as HTMLElement).querySelector('.timeline__row');
      expect(row?.textContent).toContain('“Agregá la validación”');
    });

    it('shows an accepted agent edit, its resolution and the file it wrote as one row', async () => {
      render(agentItems());
      fixture.componentRef.setInput('highlightEventId', 'list');
      fixture.detectChanges();
      await renderRows(4);

      const rows = (fixture.nativeElement as HTMLElement).querySelectorAll('.timeline__row');
      expect(rows[2].textContent).toContain('src/A.js');
      expect(rows[2].textContent).toContain('Edición del agente');
      expect(rows[2].textContent).toContain('+3');
      expect(rows[2].classList.contains('timeline__row--member')).toBe(true);
      expect(text()).not.toContain('aplicado en el editor');
    });

    it('lists the events of the action in the inspector, one click away', async () => {
      render(agentItems());
      fixture.componentRef.setInput('highlightEventId', 'list');
      fixture.detectChanges();
      await renderRows(4);

      component.selectRow(2);
      fixture.detectChanges();

      expect(component.inspectedFolded()).toEqual(['resolved', 'changed']);
      expect(text()).toContain('Eventos de esta acción');
    });

    it('shows the events one by one when the professor turns the grouping off or searches', () => {
      render(agentItems());
      component.groupActions.set(false);
      fixture.detectChanges();
      expect(rowIds()).toEqual(['req', 'list', 'edit', 'resolved', 'changed', 'resp']);

      component.groupActions.set(true);
      component.query.set('src/A.js');
      fixture.detectChanges();
      expect(rowIds()).toEqual(['edit', 'resolved', 'changed']);
    });
  });

  it('splits the tutor into requests and answers and asks the server only for the chosen ones', () => {
    fixture.componentRef.setInput('availableTypes', ['AI_REQUEST', 'AI_RESPONSE', 'AI_TOOL_CALL']);
    render([item()]);
    const emitted: { types?: readonly string[] }[] = [];
    component.filtersChanged.subscribe(value => emitted.push(value));

    component.onCategory(['ai']);
    fixture.componentRef.setInput('typeSelections', ['AI_REQUEST']);
    fixture.detectChanges();
    // The tool calls are not offered on their own: the conversation of each turn already shows them.
    expect(component.subfilterOptions().map(option => option.label)).toEqual([
      'Pedidos',
      'Respuestas',
    ]);

    component.onSubfilter(['aiResponses']);
    expect(emitted.at(-1)?.types).toEqual(['AI_RESPONSE']);
    component.onSubfilter(['aiRequests', 'aiResponses']);
    expect(emitted.at(-1)?.types).toEqual(['AI_REQUEST', 'AI_RESPONSE']);
    component.onSubfilter([]);
    expect(emitted.at(-1)?.types).toContain('AI_TOOL_CALL');

    component.onCategory(['files']);
    expect(component.subfilter()).toEqual([]);
  });
});
