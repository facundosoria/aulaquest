import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import {
  EvidenceMomentCategoryFilter,
  EvidenceProcessStats,
} from '../../data-access/evidence-moments.models';
import { EvidenceProcessStatsComponent } from './evidence-process-stats.component';

const TEXTS: Record<string, string> = {
  'evidencePanel.process.stats.duration.label': 'Session duration',
  'evidencePanel.process.stats.duration.hours': '{{ hours }} h {{ minutes }} min',
  'evidencePanel.process.stats.duration.minutes': '{{ minutes }} min {{ seconds }} s',
  'evidencePanel.process.stats.duration.seconds': '{{ seconds }} s',
  'evidencePanel.process.stats.duration.sessionsOne': '1 session',
  'evidencePanel.process.stats.duration.sessionsMany': '{{ count }} sessions',
  'evidencePanel.process.stats.duration.ongoing': 'Ongoing',
  'evidencePanel.explorer.stats.session.hint': '{{ from }} to {{ to }} · {{ sessions }}',
  'evidencePanel.explorer.stats.away.label': 'Away from the app',
  'evidencePanel.explorer.stats.away.ofOne': 'in 1 exit',
  'evidencePanel.explorer.stats.away.ofMany': 'in {{ count }} exits',
  'evidencePanel.explorer.stats.away.hint': '{{ percent }} % of the session',
  'evidencePanel.explorer.stats.ai.label': 'AI assistant',
  'evidencePanel.explorer.stats.ai.ofOne': 'request',
  'evidencePanel.explorer.stats.ai.ofMany': 'requests',
  'evidencePanel.explorer.stats.ai.stepsOne': '1 step',
  'evidencePanel.explorer.stats.ai.stepsMany': '{{ count }} steps',
  'evidencePanel.explorer.stats.ai.failedOne': '1 failed',
  'evidencePanel.explorer.stats.ai.failedMany': '{{ count }} failed',
  'evidencePanel.explorer.stats.code.label': 'Delivered code',
  'evidencePanel.explorer.stats.code.none': 'No delivery',
  'evidencePanel.explorer.stats.code.acceptedOne': '1 agent change accepted',
  'evidencePanel.explorer.stats.code.acceptedMany': '{{ count }} agent changes accepted',
  'evidencePanel.explorer.stats.code.ownLinesOne': '1 own line',
  'evidencePanel.explorer.stats.code.ownLinesMany': '{{ count }} own lines',
  'evidencePanel.explorer.stats.runs.label': 'Runs',
  'evidencePanel.explorer.stats.runs.byAgentOne': '1 by the agent',
  'evidencePanel.explorer.stats.runs.byAgentMany': '{{ count }} by the agent',
  'evidencePanel.explorer.stats.runs.buildOne': '1 build',
  'evidencePanel.explorer.stats.runs.buildMany': '{{ count }} builds',
  'evidencePanel.explorer.stats.runs.test': '{{ count }} test',
  'evidencePanel.explorer.stats.runs.server': '{{ count }} server',
};

const STATS: EvidenceProcessStats = {
  sessionMs: 47 * 60_000,
  sessionCount: 1,
  sessionOngoing: false,
  firstStartMs: null,
  lastEndMs: null,
  awayMs: 12 * 60_000,
  awayCount: 6,
  aiRequests: 3,
  aiSteps: 28,
  aiFailedTurns: 2,
  submittedAddedLines: 366,
  submittedRemovedLines: 3,
  acceptedAgentEdits: 6,
  humanLines: 0,
  runs: 5,
  runsByAgent: 5,
  buildRuns: 2,
  testRuns: 1,
  serverRuns: 0,
};

describe('EvidenceProcessStatsComponent', () => {
  let fixture: ComponentFixture<EvidenceProcessStatsComponent>;

  const render = (stats: EvidenceProcessStats = STATS): HTMLElement => {
    fixture.componentRef.setInput('stats', stats);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };
  const cards = (root: HTMLElement): HTMLElement[] =>
    Array.from(root.querySelectorAll<HTMLElement>('generic-stat'));
  const press = (root: HTMLElement, index: number): void =>
    cards(root)[index].querySelector('button')?.click();

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideFakeI18n(TEXTS)] });
    fixture = TestBed.createComponent(EvidenceProcessStatsComponent);
  });

  it('renders the five figures as pressable stats', () => {
    const root = render();
    expect(cards(root).length).toBe(5);
    expect(root.querySelectorAll('button[aria-pressed]').length).toBe(5);
  });

  it('shows the session length, the time away with its share and the AI requests', () => {
    const text = render().textContent ?? '';
    expect(text).toContain('47 min 0 s');
    expect(text).toContain('12 min 0 s');
    expect(text).toContain('in 6 exits');
    expect(text).toContain('26 % of the session');
    expect(text).toContain('3');
    expect(text).toContain('28 steps · 2 failed');
  });

  it('shows the delivered lines with the accepted agent changes and the own lines', () => {
    const text = render().textContent ?? '';
    expect(text).toContain('+366 −3');
    expect(text).toContain('6 agent changes accepted · 0 own lines');
  });

  it('lists only the kinds of run that happened', () => {
    const text = render().textContent ?? '';
    expect(text).toContain('5 by the agent · 2 builds · 1 test');
    expect(text).not.toContain('server');
  });

  it('omits the share when the session has no time and the hints without data', () => {
    const text =
      render({
        ...STATS,
        sessionMs: 0,
        aiRequests: 0,
        aiSteps: null,
        aiFailedTurns: 0,
        submittedAddedLines: null,
        submittedRemovedLines: null,
        humanLines: null,
        runs: 0,
        runsByAgent: 0,
        buildRuns: 0,
        testRuns: 0,
      }).textContent ?? '';
    expect(text).not.toContain('% of the session');
    expect(text).not.toContain('steps');
    expect(text).toContain('No delivery');
  });

  it('adds the time range when the session has one', () => {
    const text =
      render({
        ...STATS,
        firstStartMs: Date.UTC(2026, 10, 22, 8, 0),
        lastEndMs: Date.UTC(2026, 10, 22, 9, 0),
      }).textContent ?? '';
    expect(text).toContain('1 session');
    expect(text).toContain(' to ');
  });

  it('emits the category of the pressed figure', () => {
    const emitted: EvidenceMomentCategoryFilter[] = [];
    fixture.componentInstance.categorySelected.subscribe(value => emitted.push(value));
    const root = render();
    press(root, 1);
    press(root, 2);
    press(root, 3);
    press(root, 4);
    expect(emitted).toEqual(['focus', 'ai', 'files', 'terminal']);
  });

  it('emits all when the session figure is pressed and leaves it unpressed', () => {
    const emitted: EvidenceMomentCategoryFilter[] = [];
    fixture.componentInstance.categorySelected.subscribe(value => emitted.push(value));
    const root = render();
    press(root, 0);
    fixture.detectChanges();
    expect(emitted).toEqual(['all']);
    expect(cards(root)[0].querySelector('button')?.getAttribute('aria-pressed')).toBe('false');
  });

  it('marks the active category as pressed and emits all when it is pressed again', () => {
    const emitted: EvidenceMomentCategoryFilter[] = [];
    fixture.componentInstance.categorySelected.subscribe(value => emitted.push(value));
    fixture.componentRef.setInput('activeCategory', 'ai');
    const root = render();
    expect(cards(root)[2].querySelector('button')?.getAttribute('aria-pressed')).toBe('true');
    expect(cards(root)[1].querySelector('button')?.getAttribute('aria-pressed')).toBe('false');
    press(root, 2);
    expect(emitted).toEqual(['all']);
  });
});
