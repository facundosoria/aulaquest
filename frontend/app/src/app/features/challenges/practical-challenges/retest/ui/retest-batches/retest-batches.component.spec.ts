import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { RegionalFormatService } from '../../../../../../core/format';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { RetestBatch, RetestSummary } from '../../data-access/challenge-retest.models';
import { RetestBatchesComponent } from './retest-batches.component';

const summary = (): RetestSummary => ({
  total: 1,
  waiting: 0,
  running: 0,
  ready: 0,
  rising: 0,
  falling: 0,
  unchanged: 0,
  noLongerCompiling: 0,
  failed: 0,
  skipped: 0,
  firstGraded: 0,
  awaitingAi: 0,
  aiCalls: 0,
  finished: true,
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
  items: null,
  ...overrides,
});

describe('RetestBatchesComponent', () => {
  let fixture: ComponentFixture<RetestBatchesComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: RegionalFormatService,
          useValue: { dateTime: (): string => '30/10/2026 09:00' },
        },
      ],
    });
  });

  function render(batches: readonly RetestBatch[], current: RetestBatch | null): HTMLElement {
    fixture = TestBed.createComponent(RetestBatchesComponent);
    fixture.componentRef.setInput('batches', batches);
    fixture.componentRef.setInput('currentBatch', current);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('lists every batch with its state, request date and reason, and marks the one being seen', () => {
    const element = render(
      [
        batch({ batchId: 'batch-2', requestedAt: '2026-10-31T12:00:00Z' }),
        batch({ batchId: 'batch-1', confirmedAt: '2026-10-30T13:00:00Z' }),
      ],
      batch({ batchId: 'batch-2', requestedAt: '2026-10-31T12:00:00Z' }),
    );
    const text = element.textContent ?? '';

    expect(text).toContain('Listo para confirmar');
    expect(text).toContain('Confirmado');
    expect(text).toContain('30/10/2026 09:00');
    expect(text).toContain('Fixed case 3');
    expect(text).toContain('Lo estás viendo');
    const open = Array.from(element.querySelectorAll('button')).find(button =>
      button.textContent?.includes('Abrir'),
    );
    expect(open?.getAttribute('aria-label')).toContain('Abrir el lote del 30/10/2026 09:00');
  });

  it('asks to open a batch that is not the one being seen', () => {
    const opened: string[] = [];
    const element = render([batch({ batchId: 'batch-1' }), batch({ batchId: 'batch-2' })], null);
    fixture.componentInstance.open.subscribe(id => opened.push(id));
    const buttons = Array.from(element.querySelectorAll('button'));
    const button = buttons.find(candidate => candidate.textContent?.includes('Abrir')) ?? null;

    button?.click();

    expect(opened).toEqual(['batch-1']);
  });

  it('tells how far the batch being seen got while it runs', () => {
    const running = batch({
      batchId: 'batch-2',
      summary: {
        total: 10,
        waiting: 2,
        running: 5,
        ready: 3,
        rising: 1,
        falling: 1,
        unchanged: 1,
        noLongerCompiling: 0,
        failed: 0,
        skipped: 0,
        firstGraded: 0,
        awaitingAi: 0,
        aiCalls: 0,
        finished: false,
      },
    });
    const text = render(
      [batch({ batchId: 'batch-2' }), batch({ batchId: 'batch-1' })],
      running,
    ).textContent;

    expect(text).toContain('En curso (3/10)');
    expect(text).toContain('Abierto');
  });
});
