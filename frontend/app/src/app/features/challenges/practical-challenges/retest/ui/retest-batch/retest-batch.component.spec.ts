import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { RegionalFormatService } from '../../../../../../core/format';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { RetestBatch, RetestItem, RetestSummary } from '../../data-access/challenge-retest.models';
import { RetestBatchComponent } from './retest-batch.component';

const summary = (overrides: Partial<RetestSummary> = {}): RetestSummary => ({
  total: 1,
  waiting: 0,
  running: 0,
  ready: 1,
  rising: 1,
  falling: 0,
  unchanged: 0,
  noLongerCompiling: 0,
  failed: 0,
  skipped: 0,
  firstGraded: 0,
  awaitingAi: 0,
  aiCalls: 0,
  finished: true,
  ...overrides,
});

const item = (overrides: Partial<RetestItem> = {}): RetestItem => ({
  attemptId: 'attempt-1',
  gradingKind: 'ENGINE',
  status: 'DISPATCHED',
  reasonCode: null,
  previousQuality: 60,
  previousRevision: 1,
  runStatus: 'COMPLETED',
  proposedQuality: 80,
  change: 'UP',
  regradeId: null,
  adjustmentId: null,
  aiState: null,
  aiCalls: null,
  failureDetail: null,
  ...overrides,
});

const batch = (overrides: Partial<RetestBatch> = {}): RetestBatch => ({
  batchId: 'batch-1',
  challengeId: 'challenge-1',
  testsSha: 'c'.repeat(40),
  reason: 'Fixed case 3',
  llmPolicy: 'KEEP',
  rubricMode: 'PINNED',
  requestedByUserId: 'professor-1',
  requestedAt: '2026-10-30T12:00:00Z',
  confirmedByUserId: null,
  confirmedAt: null,
  summary: summary(),
  items: [item()],
  ...overrides,
});

/** A batch as the deployed backend sends an open one: the nullable header keys are absent, not null. */
const wireOpenBatch = (overrides: Partial<RetestBatch> = {}): RetestBatch => {
  const value = { ...batch(overrides) } as Record<string, unknown>;
  if (value['confirmedAt'] == null) {
    delete value['confirmedAt'];
  }
  if (value['confirmedByUserId'] == null) {
    delete value['confirmedByUserId'];
  }
  return value as unknown as RetestBatch;
};

describe('RetestBatchComponent', () => {
  let fixture: ComponentFixture<RetestBatchComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: RegionalFormatService,
          useValue: {
            date: (): string => '30/10/2026',
            dateTime: (): string => '30/10/2026 09:00',
            timeWithSeconds: (): string => '09:00:05',
          },
        },
      ],
    });
  });

  function render(value: RetestBatch): string {
    fixture = TestBed.createComponent(RetestBatchComponent);
    fixture.componentRef.setInput('batch', value);
    fixture.detectChanges();
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  it('offers the confirmation and the exclude column for a finished open batch whose confirmed_at is absent', () => {
    const text = render(wireOpenBatch());

    expect(text).toContain('Confirmar y aplicar las notas');
    expect(text).toContain('Dejar afuera');
  });

  it('offers neither the confirmation nor the exclude column once the batch is confirmed', () => {
    const text = render(wireOpenBatch({ confirmedAt: '2026-10-30T13:00:00Z' }));

    expect(text).not.toContain('Confirmar y aplicar las notas');
    expect(text).not.toContain('Dejar afuera');
    // Nothing left to follow: the page says once what the confirmation did, the steps are not repeated.
    expect(text).not.toContain('Se corren los tests');
  });

  it('says "Sin nota nueva" when the proposed grade arrived missing instead of null', () => {
    const proposedMissing = { ...item(), proposedQuality: undefined } as unknown as RetestItem;
    const text = render(wireOpenBatch({ items: [proposedMissing] }));

    expect(text).toContain('Sin nota nueva');
  });

  it('says the grade is coming while the AI reinference runs and keeps its state visible', () => {
    const text = render(
      wireOpenBatch({
        items: [item({ aiState: 'RUNNING', proposedQuality: null, change: 'UNKNOWN' })],
      }),
    );

    expect(text).toContain('La IA está puntuando');
    expect(text).toContain('Esperando el resultado');
    expect(text).toContain('Sin resultado');
  });

  it('does not ask the professor to authorize anything while the AI is about to score', () => {
    const text = render(
      wireOpenBatch({ summary: summary({ awaitingAi: 3, aiCalls: 4, finished: false }) }),
    );

    expect(text).toContain('La IA va a puntuar');
    expect(text).not.toContain('Autorizar');
    expect(text).not.toContain('autorización');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-callout[tone="warning"]'),
    ).toBeNull();
  });

  it('shows the AI step only when some attempt needs the AI', () => {
    expect(render(wireOpenBatch())).not.toContain('Puntúa la IA');

    const withAi = render(
      wireOpenBatch({ summary: summary({ awaitingAi: 1, aiCalls: 1, finished: false }) }),
    );
    expect(withAi).toContain('Puntúa la IA');
  });

  it('names the exclude checkbox and the retry button with the student and the attempt of the row', () => {
    fixture = TestBed.createComponent(RetestBatchComponent);
    fixture.componentRef.setInput(
      'batch',
      wireOpenBatch({
        items: [item({ status: 'FAILED', reasonCode: 'RUN_FAILED', proposedQuality: 80 })],
      }),
    );
    fixture.componentRef.setInput(
      'students',
      new Map([['attempt-1', { name: 'Ana Pérez', studentNumber: '12345' }]]),
    );
    fixture.componentRef.setInput(
      'attempts',
      new Map([['attempt-1', { ordinal: 2, total: 2, submittedAt: null, countsForGrade: null }]]),
    );
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    const retry = Array.from(element.querySelectorAll('button')).find(button =>
      button.textContent?.includes('Volver a correr'),
    );
    expect(retry?.getAttribute('aria-label')).toBe(
      'Volver a correr el intento de Ana Pérez, Intento 2 de 2',
    );
    expect(element.textContent).toContain('Ana Pérez · Intento 2 de 2');
  });

  it('shows the name, legajo and attempt of each item instead of its ids', () => {
    fixture = TestBed.createComponent(RetestBatchComponent);
    fixture.componentRef.setInput('batch', wireOpenBatch());
    fixture.componentRef.setInput(
      'students',
      new Map([['attempt-1', { name: 'Ana Pérez', studentNumber: '12345' }]]),
    );
    fixture.componentRef.setInput(
      'attempts',
      new Map([
        [
          'attempt-1',
          { ordinal: 2, total: 2, submittedAt: '2026-10-20T10:00:00Z', countsForGrade: null },
        ],
      ]),
    );
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Ana Pérez');
    expect(text).toContain('Legajo 12345');
    expect(text).toContain('Intento 2 de 2');
    expect(text).toContain('entregado el 30/10/2026');
    expect(text).not.toContain('attempt-1');
  });

  it('tells the phase of the batch, how far it got and that it refreshes by itself', () => {
    fixture = TestBed.createComponent(RetestBatchComponent);
    fixture.componentRef.setInput(
      'batch',
      wireOpenBatch({ summary: summary({ total: 4, waiting: 1, running: 1, finished: false }) }),
    );
    fixture.componentRef.setInput('lastReadAt', new Date('2026-10-30T12:00:05Z'));
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(text).toContain('Corriendo los intentos');
    expect(text).toContain('Terminaron 2 de 4');
    expect(text).toContain('2 de 4');
    expect(text).toContain('Actualizado a las 09:00:05');
  });

  it('labels each attempt by where it stands, not by its raw status', () => {
    const text = render(
      wireOpenBatch({
        summary: summary({ running: 1, finished: false }),
        items: [
          item({ attemptId: 'a1', stage: 'RUNNING', runStatus: 'PENDING', proposedQuality: null }),
          item({ attemptId: 'a2', stage: 'READY', proposedQuality: 63 }),
          item({ attemptId: 'a3', stage: 'WAITING', status: 'QUEUED', proposedQuality: null }),
        ],
      }),
    );

    expect(text).toContain('Corriendo los tests');
    expect(text).toContain('Lista para confirmar');
    expect(text).toContain('En cola');
  });

  it('says the batch failed to refresh while it keeps the last one on screen', () => {
    fixture = TestBed.createComponent(RetestBatchComponent);
    fixture.componentRef.setInput('batch', wireOpenBatch());
    fixture.componentRef.setInput('pollFailed', true);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'No pudimos actualizar el estado',
    );
  });
});
