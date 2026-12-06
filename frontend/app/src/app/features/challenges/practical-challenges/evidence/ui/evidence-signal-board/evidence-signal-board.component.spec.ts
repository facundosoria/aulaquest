import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import { EvidenceFlag, EvidenceGap } from '../../evidence-panel.models';
import { EvidenceSignalBoardComponent } from './evidence-signal-board.component';

const TEXTS: Record<string, string> = {
  'evidencePanel.explorer.signals.titleOne': '1 signal to review',
  'evidencePanel.explorer.signals.titleMany': '{{ count }} signals to review',
  'evidencePanel.explorer.signals.range': '{{ from }}–{{ to }} of {{ total }}',
  'evidencePanel.explorer.signals.previous': 'Previous signals',
  'evidencePanel.explorer.signals.next': 'Next signals',
  'evidencePanel.explorer.signals.limit': 'What it does not prove: {{ limit }}',
  'evidencePanel.explorer.signals.view': 'See in the trail',
  'evidencePanel.explorer.signals.viewShort': 'See',
  'evidencePanel.process.stats.signals.none': 'No signals',
  'evidencePanel.charts.reviewSignals.types.externalPaste': 'External paste',
  'evidencePanel.charts.reviewSignals.types.largeInsertion': 'Large insertion',
  'evidencePanel.charts.reviewSignals.types.captureDisabled': 'Capture disabled',
  'evidencePanel.charts.reviewSignals.types.clockSkew': 'Clock skew',
  'evidencePanel.charts.reviewSignals.types.unexplainedGap': 'Unexplained gap',
  'evidencePanel.charts.reviewSignals.explain.externalPaste.why': 'Why external paste.',
  'evidencePanel.charts.reviewSignals.explain.externalPaste.limit': 'Limit external paste.',
  'evidencePanel.charts.reviewSignals.explain.largeInsertion.why': 'Why large insertion.',
  'evidencePanel.charts.reviewSignals.explain.largeInsertion.limit': 'Limit large insertion.',
  'evidencePanel.charts.reviewSignals.explain.captureDisabled.why': 'Why capture disabled.',
  'evidencePanel.charts.reviewSignals.explain.captureDisabled.limit': 'Limit capture disabled.',
  'evidencePanel.charts.reviewSignals.explain.clockSkew.why': 'Why clock skew.',
  'evidencePanel.charts.reviewSignals.explain.clockSkew.limit': 'Limit clock skew.',
  'evidencePanel.charts.reviewSignals.explain.unexplainedGap.why': 'Why gap.',
  'evidencePanel.charts.reviewSignals.explain.unexplainedGap.limit': 'Limit gap.',
  'evidencePanel.charts.reviewSignals.sections.technical.title': 'Technical notes',
};

const flag = (code: string, eventIds: string[] = ['e1'], category?: string): EvidenceFlag => ({
  code,
  severity: 'WARN',
  category,
  evidenceEventIds: eventIds,
  detail: null,
});

const GAP: EvidenceGap = {
  kind: 'HEARTBEAT_GAP',
  from: 10,
  to: 20,
  fromAt: '2026-11-22T08:00:00Z',
  toAt: '2026-11-22T08:10:00Z',
  status: 'UNEXPLAINED',
};

describe('EvidenceSignalBoardComponent', () => {
  let fixture: ComponentFixture<EvidenceSignalBoardComponent>;

  const render = (flags: EvidenceFlag[], gaps: EvidenceGap[] = []): HTMLElement => {
    fixture.componentRef.setInput('flags', flags);
    fixture.componentRef.setInput('gaps', gaps);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };
  const callouts = (root: HTMLElement): HTMLElement[] =>
    Array.from(root.querySelectorAll<HTMLElement>('generic-callout'));
  const pagerButtons = (root: HTMLElement): HTMLButtonElement[] =>
    Array.from(root.querySelectorAll<HTMLButtonElement>('.board-pager button'));

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideFakeI18n(TEXTS)] });
    fixture = TestBed.createComponent(EvidenceSignalBoardComponent);
  });

  it('shows a compact "no signals" state when nothing is worth a look', () => {
    const root = render([]);
    expect(callouts(root).length).toBe(0);
    expect(root.textContent).toContain('No signals');
    expect(root.querySelector('.board-pager')).toBeNull();
  });

  it('titles the board with the number of signals and shows each one with its limit', () => {
    const root = render([flag('EXTERNAL_PASTE'), flag('LARGE_INSERTION')]);
    expect(root.querySelector('h3')?.textContent).toContain('2 signals to review');
    expect(callouts(root).length).toBe(2);
    const text = root.textContent ?? '';
    expect(text).toContain('External paste');
    expect(text).toContain('Why external paste.');
    expect(text).toContain('What it does not prove: Limit external paste.');
    expect(root.querySelector('.board-pager')).toBeNull();
  });

  it('uses the danger tone for a grave signal and warning for the rest', () => {
    const root = render([
      flag('CAPTURE_DISABLED', ['e2'], 'EVIDENCE_INTEGRITY'),
      flag('EXTERNAL_PASTE'),
    ]);
    expect(callouts(root).length).toBe(2);
    expect(callouts(root)[0].querySelector('.tone-danger')).not.toBeNull();
    expect(callouts(root)[1].querySelector('.tone-warning')).not.toBeNull();
  });

  it('pages the signals two at a time', () => {
    const root = render([
      flag('EXTERNAL_PASTE'),
      flag('LARGE_INSERTION'),
      flag('CAPTURE_DISABLED', ['e2'], 'EVIDENCE_INTEGRITY'),
    ]);
    expect(callouts(root).length).toBe(2);
    expect(root.textContent).toContain('1–2 of 3');
    const [previous, next] = pagerButtons(root);
    expect(previous.disabled).toBe(true);
    expect(next.disabled).toBe(false);

    next.click();
    fixture.detectChanges();
    expect(callouts(root).length).toBe(1);
    expect(root.textContent).toContain('3–3 of 3');
    expect(root.textContent).toContain('Capture disabled');
    expect(pagerButtons(root)[1].disabled).toBe(true);

    pagerButtons(root)[0].click();
    fixture.detectChanges();
    expect(root.textContent).toContain('1–2 of 3');
  });

  it('emits the first evidence event of a signal and disables the button without events', () => {
    const emitted: string[] = [];
    fixture.componentInstance.eventRequested.subscribe(id => emitted.push(id));
    const root = render([flag('EXTERNAL_PASTE', ['e7', 'e8']), flag('LARGE_INSERTION', [])]);
    const buttons = callouts(root).map(item => item.querySelector('button')!);
    expect(buttons[1].disabled).toBe(true);
    buttons[0].click();
    expect(emitted).toEqual(['e7']);
  });

  it('keeps technical notes out of the signals and lists them under the disclosure', () => {
    const root = render([flag('EXTERNAL_PASTE'), flag('CLOCK_SKEW', [])]);
    expect(callouts(root).length).toBe(1);
    expect(root.querySelector('generic-disclosure')?.textContent).toContain('Technical notes');
    expect(root.querySelectorAll('.note').length).toBe(1);
    expect(root.querySelector('.note')?.textContent).toContain('Clock skew');
    expect(root.querySelector('.note button')).toBeNull();
  });

  it('shows the notes even when there are no signals', () => {
    const root = render([flag('CLOCK_SKEW', [])]);
    expect(root.textContent).toContain('No signals');
    expect(root.querySelectorAll('.note').length).toBe(1);
  });

  it('emits the event of a note, or the first unexplained gap when it cites none', () => {
    const events: string[] = [];
    const gaps: EvidenceGap[] = [];
    fixture.componentInstance.eventRequested.subscribe(id => events.push(id));
    fixture.componentInstance.gapRequested.subscribe(gap => gaps.push(gap));
    const root = render(
      [flag('CLOCK_SKEW', ['e3']), flag('UNEXPLAINED_GAP', [], 'TECHNICAL_NOTE')],
      [{ ...GAP, status: 'RECONCILED' }, GAP],
    );
    const buttons = Array.from(root.querySelectorAll<HTMLButtonElement>('.note button'));
    expect(buttons.length).toBe(2);
    buttons[0].click();
    buttons[1].click();
    expect(events).toEqual(['e3']);
    expect(gaps).toEqual([GAP]);
  });
});
