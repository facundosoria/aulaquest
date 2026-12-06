import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import {
  EvidenceMoment,
  EvidenceMomentCategory,
  EvidenceMomentFacts,
  EvidenceMomentKind,
} from '../../data-access/evidence-moments.models';
import { EvidenceSession, TimelineItem } from '../../evidence-panel.models';
import { EvidenceProcessLanesComponent } from './evidence-process-lanes.component';

const START = Date.UTC(2026, 10, 22, 8, 0, 0);
const at = (minutes: number): number => START + minutes * 60_000;

const TEXTS: Record<string, string> = {
  'evidencePanel.explorer.lanes.presets.all': 'Whole attempt',
  'evidencePanel.explorer.lanes.presets.ia': 'Work with the AI',
  'evidencePanel.explorer.lanes.presets.end': 'Delivery',
  'evidencePanel.explorer.lanes.lanes.focus': 'App focus',
  'evidencePanel.explorer.lanes.lanes.ai': 'AI assistant',
  'evidencePanel.explorer.lanes.lanes.files': 'Files',
  'evidencePanel.explorer.lanes.lanes.terminal': 'Terminal',
  'evidencePanel.explorer.lanes.lanes.session': 'Session and delivery',
  'evidencePanel.explorer.lanes.lanes.team': 'Team signal',
  'evidencePanel.explorer.lanes.kinds.command': 'Command',
  'evidencePanel.explorer.lanes.turn': 'Request {{ number }}',
  'evidencePanel.explorer.lanes.turnError': 'Request {{ number }} · error',
  'evidencePanel.explorer.lanes.noSignal': 'no signal',
  'evidencePanel.explorer.lanes.away': 'away · {{ duration }}',
};

const NO_FACTS: EvidenceMomentFacts = {
  addedLines: null,
  removedLines: null,
  durationMs: null,
  operation: null,
  resolution: null,
  launchedBy: null,
  runKind: null,
  finished: null,
  count: null,
  steps: null,
  toolCalls: null,
  edits: null,
  commands: null,
  reads: null,
  turnReason: null,
};

const item = (eventId: string, ms: number): TimelineItem => ({
  eventId,
  sessionId: 's1',
  type: 'EVENT',
  serverTs: new Date(ms).toISOString(),
  clientTs: null,
  confidence: null,
  confidenceExplanation: '',
  confidenceReferences: [],
  source: 'CLIENT',
  summary: '',
  payloadAvailable: false,
  payloadErased: false,
  flagCodes: [],
});

const moment = (
  id: string,
  kind: EvidenceMomentKind,
  category: EvidenceMomentCategory,
  from: number,
  to: number = from,
  extra: Partial<EvidenceMoment> = {},
): EvidenceMoment => ({
  id,
  kind,
  category,
  actor: 'student',
  startMs: at(from),
  endMs: at(to),
  primary: item(id, at(from)),
  events: [item(id, at(from))],
  gap: null,
  technical: false,
  subject: null,
  flagCodes: [],
  reviewFlagCodes: [],
  turnId: null,
  turnNumber: null,
  child: false,
  facts: NO_FACTS,
  phaseId: 'p1',
  ...extra,
});

const MOMENTS: readonly EvidenceMoment[] = [
  moment('away', 'focusAway', 'focus', 0, 5),
  moment('turn', 'turn', 'ai', 2, 10, {
    turnNumber: 1,
    facts: { ...NO_FACTS, turnReason: 'error' },
  }),
  moment('edit', 'agentEdit', 'files', 12),
  moment('cmd', 'command', 'terminal', 15, 16, { subject: 'npm test' }),
  moment('gap', 'gap', 'session', 20, 25),
  moment('push', 'push', 'session', 30, 30, { reviewFlagCodes: ['EXTERNAL_PASTE'] }),
  moment('hb', 'heartbeats', 'session', 0, 30, {
    technical: true,
    events: [item('h1', at(0)), item('h2', at(10)), item('h3', at(20))],
  }),
  moment('snap', 'fileSnapshot', 'files', 13, 13, { technical: true }),
];

const SESSION: EvidenceSession = {
  sessionId: 's1',
  state: 'CLOSED',
  startedAt: new Date(at(0)).toISOString(),
  endedAt: new Date(at(30)).toISOString(),
  chainVerdict: 'OK',
};

describe('EvidenceProcessLanesComponent', () => {
  let fixture: ComponentFixture<EvidenceProcessLanesComponent>;
  let root: HTMLElement;

  const render = (moments: readonly EvidenceMoment[] = MOMENTS): void => {
    fixture.componentRef.setInput('moments', moments);
    fixture.componentRef.setInput('visibleIds', new Set(moments.map(entry => entry.id)));
    fixture.componentRef.setInput('sessions', [SESSION]);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  };
  const frame = (): HTMLElement => root.querySelector('.lanes-frame')!;
  const mark = (id: string): Element | null => root.querySelector(`[data-id="${id}"]`);
  const marks = (): number => root.querySelectorAll('.mark').length;
  const press = (key: string): void => {
    frame().dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
    fixture.detectChanges();
  };
  const view = (): { start: number; end: number; preset: string } =>
    (
      fixture.componentInstance as unknown as {
        viewWindow: () => { start: number; end: number; preset: string };
      }
    ).viewWindow();

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideFakeI18n(TEXTS)] });
    fixture = TestBed.createComponent(EvidenceProcessLanesComponent);
  });

  it('is a focusable group that explains the arrows, with the drawing hidden from readers', () => {
    render();
    expect(frame().getAttribute('role')).toBe('group');
    expect(frame().getAttribute('tabindex')).toBe('0');
    expect(frame().getAttribute('aria-label')).toBeTruthy();
    expect(root.querySelector('svg')?.getAttribute('aria-hidden')).toBe('true');
  });

  it('names the six lanes', () => {
    render();
    const labels = Array.from(root.querySelectorAll('.lane-label')).map(text =>
      text.textContent?.trim(),
    );
    expect(labels).toEqual([
      'App focus',
      'AI assistant',
      'Files',
      'Terminal',
      'Session and delivery',
      'Team signal',
    ]);
  });

  it('draws one mark per visible moment and the heartbeats as ticks', () => {
    render();
    expect(marks()).toBe(6);
    expect(root.querySelectorAll('.hb').length).toBe(3);
    expect(root.querySelectorAll('.in-app').length).toBe(1);
    expect(root.querySelectorAll('.signal-ring').length).toBe(1);
    expect(root.querySelectorAll('.error-cap').length).toBe(1);
  });

  it('labels a wide request, flags its error and writes the away block', () => {
    render();
    expect(root.textContent).toContain('Request 1');
    expect(root.querySelector('.away')).not.toBeNull();
  });

  it('draws the technical moments only when they are asked for', () => {
    render();
    expect(mark('snap')).toBeNull();
    fixture.componentRef.setInput('showTechnical', true);
    fixture.detectChanges();
    expect(mark('snap')).not.toBeNull();
    expect(marks()).toBe(7);
  });

  it('dims the moments that do not pass the filters', () => {
    render();
    fixture.componentRef.setInput('visibleIds', new Set(['cmd']));
    fixture.detectChanges();
    expect(mark('cmd')?.classList.contains('dim')).toBe(false);
    expect(mark('edit')?.classList.contains('dim')).toBe(true);
  });

  it('emits the moment of a clicked mark', () => {
    const chosen: string[] = [];
    fixture.componentInstance.momentSelected.subscribe(id => chosen.push(id));
    render();
    mark('edit')
      ?.querySelector('rect')
      ?.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    mark('push')
      ?.querySelector('rect')
      ?.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    expect(chosen).toEqual(['edit', 'push']);
  });

  it('marks the open moment with a band and a line', () => {
    render();
    expect(root.querySelector('.sel-band')).toBeNull();
    fixture.componentRef.setInput('selectedId', 'cmd');
    fixture.detectChanges();
    expect(root.querySelector('.sel-band')).not.toBeNull();
    expect(root.querySelector('.cursor')).not.toBeNull();
    expect(mark('cmd')?.classList.contains('is-sel')).toBe(true);
  });

  it('asks for the previous and next moment with the arrow keys', () => {
    const steps: (1 | -1)[] = [];
    fixture.componentInstance.stepRequested.subscribe(step => steps.push(step));
    render();
    press('ArrowRight');
    press('ArrowLeft');
    press('ArrowRight');
    expect(steps).toEqual([1, -1, 1]);
  });

  it('zooms with + and −, and returns to the whole attempt with 0', () => {
    render();
    const whole = view().end - view().start;
    expect(view().preset).toBe('all');
    press('+');
    expect(view().end - view().start).toBeCloseTo(whole / 1.6, 0);
    expect(view().preset).toBe('');
    press('-');
    expect(view().end - view().start).toBeCloseTo(whole, 0);
    press('+');
    press('0');
    expect(view().end - view().start).toBe(whole);
    expect(view().preset).toBe('all');
  });

  it('never zooms in past one minute', () => {
    render();
    for (let step = 0; step < 20; step++) press('+');
    expect(view().end - view().start).toBe(60_000);
  });

  it('shows the stretch of the AI work with its preset', () => {
    render();
    const button = Array.from(root.querySelectorAll('generic-segmented button')).find(entry =>
      entry.textContent?.includes('Work with the AI'),
    ) as HTMLButtonElement;
    button.click();
    fixture.detectChanges();
    expect(view().start).toBe(at(2) - 60_000);
    expect(view().end).toBe(at(10) + 90_000);
    expect(view().preset).toBe('ia');
  });

  it('shows the delivery with its preset', () => {
    render();
    const button = Array.from(root.querySelectorAll('generic-segmented button')).find(entry =>
      entry.textContent?.includes('Delivery'),
    ) as HTMLButtonElement;
    button.click();
    fixture.detectChanges();
    // The window runs past the last instant, so it slides back to end with the attempt.
    expect(view().end).toBe(at(30));
    expect(view().start).toBe(at(30) - 120_000);
    expect(view().preset).toBe('end');
  });

  it('recentres the window when the open moment falls outside it', () => {
    render();
    for (let step = 0; step < 4; step++) press('+');
    const before = view();
    expect(before.end - before.start).toBeLessThan(at(30) - at(0));
    const target = at(30);
    fixture.componentRef.setInput('selectedId', 'push');
    fixture.detectChanges();
    const after = view();
    expect(after.start <= target && target <= after.end).toBe(true);
    expect(after.end - after.start).toBeCloseTo(before.end - before.start, 0);
  });

  it('shows a tooltip over a mark and hides it when the pointer leaves', () => {
    render();
    mark('cmd')
      ?.querySelector('rect')
      ?.dispatchEvent(new MouseEvent('pointermove', { bubbles: true, clientX: 200, clientY: 80 }));
    fixture.detectChanges();
    expect(root.querySelector('.lanes-tip')?.textContent).toContain('npm test');
    frame().dispatchEvent(new MouseEvent('pointerleave'));
    fixture.detectChanges();
    expect(root.querySelector('.lanes-tip')).toBeNull();
  });
});
