import { ComponentFixture, TestBed } from '@angular/core/testing';

import { RegionalFormatService } from '../../../../../../core/format';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { EvidenceGap } from '../../evidence-panel.models';
import { EvidenceGapBlockComponent } from './evidence-gap-block.component';

/**
 * The gap block of DSH-003/DSH-009: a reconciled gap is information, not a
 * problem, and a silence (HEARTBEAT_GAP) is named by its instants, never by a
 * sequence range the backend reports as 0.
 */
describe('EvidenceGapBlockComponent', () => {
  let fixture: ComponentFixture<EvidenceGapBlockComponent>;
  let component: EvidenceGapBlockComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EvidenceGapBlockComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(EvidenceGapBlockComponent);
    component = fixture.componentInstance;
  });

  const render = (gap: EvidenceGap): string => {
    fixture.componentRef.setInput('gap', gap);
    fixture.detectChanges();
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  };

  it('names a sequence gap by its missing range', () => {
    const text = render({
      kind: 'SEQ_GAP',
      from: 4,
      to: 9,
      fromAt: null,
      toAt: null,
      status: 'UNEXPLAINED',
    });

    expect(text).toContain('4');
    expect(text).toContain('9');
    expect(text).toContain('Sin explicación');
  });

  it('marks a reconciled sequence gap as information, not a problem', () => {
    const text = render({
      kind: 'SEQ_GAP',
      from: 4,
      to: 9,
      fromAt: null,
      toAt: null,
      status: 'RECONCILED',
    });

    expect(text).toContain('llegaron después');
    expect(text).not.toContain('Sin explicación');
  });

  it('names a silence by its instants, never by the 0/0 range', () => {
    // The backend reports from/to as 0 for a HEARTBEAT_GAP and the instants in
    // fromAt/toAt: showing "between 0 and 0" would be wrong.
    const text = render({
      kind: 'HEARTBEAT_GAP',
      from: 0,
      to: 0,
      fromAt: '2026-01-01T10:00:00Z',
      toAt: '2026-01-01T10:05:00Z',
      status: 'UNEXPLAINED',
    });

    const formatter = TestBed.inject(RegionalFormatService);
    const from = formatter.dateTime('2026-01-01T10:00:00Z');
    const to = formatter.dateTime('2026-01-01T10:05:00Z');
    expect(text).toContain(from);
    expect(text).toContain(to);
    expect(text).not.toContain('2026-01-01T10:00:00Z');
    expect(text).not.toContain('entre 0 y 0');
    expect(text).toContain('Faltan señales');
  });

  it('marks a reconciled silence as information', () => {
    const text = render({
      kind: 'HEARTBEAT_GAP',
      from: 0,
      to: 0,
      fromAt: '2026-01-01T10:00:00Z',
      toAt: '2026-01-01T10:05:00Z',
      status: 'RECONCILED',
    });

    expect(text).toContain('interrupción de señales');
    expect(text).toContain('llegaron después');
  });

  it('does not rely on colour alone: the reconciled state changes the text', () => {
    const reconciled = render({
      kind: 'SEQ_GAP',
      from: 1,
      to: 2,
      fromAt: null,
      toAt: null,
      status: 'RECONCILED',
    });
    fixture.componentRef.setInput('gap', {
      kind: 'SEQ_GAP',
      from: 1,
      to: 2,
      fromAt: null,
      toAt: null,
      status: 'UNEXPLAINED',
    } satisfies EvidenceGap);
    fixture.detectChanges();
    const unexplained = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(reconciled).not.toBe(unexplained);
  });

  it('exposes whether the gap is reconciled', () => {
    fixture.componentRef.setInput('gap', {
      kind: 'SEQ_GAP',
      from: 1,
      to: 2,
      fromAt: null,
      toAt: null,
      status: 'RECONCILED',
    } satisfies EvidenceGap);
    expect(component.isReconciled()).toBe(true);

    fixture.componentRef.setInput('gap', {
      kind: 'SEQ_GAP',
      from: 1,
      to: 2,
      fromAt: null,
      toAt: null,
      status: 'UNEXPLAINED',
    } satisfies EvidenceGap);
    expect(component.isReconciled()).toBe(false);
  });
});
