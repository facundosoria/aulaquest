import { ComponentFixture, TestBed } from '@angular/core/testing';

import { By } from '@angular/platform-browser';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { EvidencePanelService } from '../../evidence-panel.service';
import { TimelineItem } from '../../evidence-panel.models';
import { EvidenceTimelineSnapshot } from '../../data-access/evidence-timeline-snapshot';
import { EvidenceAttemptInfoService } from '../../data-access/evidence-attempt-info.service';
import { EvidenceTimelineSnapshotStub } from '../../data-access/evidence-timeline-snapshot.testing';
import { EvidenceProcessExplorerComponent } from '../../ui/evidence-process-explorer/evidence-process-explorer.component';
import { EvidenceTimelineComponent } from '../../ui/evidence-timeline/evidence-timeline.component';
import { EvidencePanelPageComponent } from './evidence-panel-page.component';
import { EVIDENCE_TELEMETRY_CONFIG } from '../../data-access/evidence-telemetry-query';

/**
 * Flag-to-evidence linking (#6443): clicking a flag in the summary header shows, in the process
 * explorer, the moment of the first evidence event of that flag; when no moment stands for it, the
 * legacy chronology highlights and scrolls to it.
 */
describe('EvidencePanelPageComponent flag linking', () => {
  const explorer = (): EvidenceProcessExplorerComponent | null => {
    const debug = fixture.debugElement.query(By.directive(EvidenceProcessExplorerComponent));
    return debug ? (debug.componentInstance as EvidenceProcessExplorerComponent) : null;
  };
  const timeline = (): EvidenceTimelineComponent | null => {
    const debug = fixture.debugElement.query(By.directive(EvidenceTimelineComponent));
    return debug ? (debug.componentInstance as EvidenceTimelineComponent) : null;
  };
  const summary = {
    attemptId: 'intento-1',
    sessions: [
      {
        sessionId: 's-1',
        state: 'ENDED',
        startedAt: '2026-01-01T00:00:00Z',
        endedAt: null,
        chainVerdict: 'OK',
      },
    ],
    chainVerdict: 'OK',
    gaps: [],
    flags: [
      { code: 'CLOCK_SKEW', severity: 'MEDIUM', evidenceEventIds: ['evt-1'], detail: null },
      { code: 'DEVICE_CHANGED', severity: 'HIGH', evidenceEventIds: ['evt-2'], detail: null },
    ],
    capturers: [],
    confidenceCounts: { ATTESTED: 2, CORROBORATED: 0, CLIENT_REPORTED: 1 },
    anchors: [],
  };
  const fileChange = (eventId: string, serverTs: string): TimelineItem => ({
    eventId,
    sessionId: 's-1',
    type: 'FILE_CHANGED',
    serverTs,
    clientTs: null,
    summary: `evento ${eventId}`,
    confidence: 'ATTESTED',
    confidenceExplanation: 'El servidor lo observó directamente.',
    confidenceReferences: [],
    source: 'SERVER',
    payloadAvailable: false,
    payloadErased: false,
    flagCodes: [],
  });

  const serviceStub = {
    summaryValue: undefined as unknown,
    summaryError: undefined as unknown,
    select: vi.fn(),
    reload: vi.fn(),
    setTimelineQuery: vi.fn(),
    clearTimelineQuery: vi.fn(),
    timelinePageValue: undefined as unknown,
    timelinePageError: undefined as unknown,
    payloadValue: undefined as unknown,
    payloadError: undefined as unknown,
    auditValue: undefined as unknown,
    auditError: undefined as unknown,
    selectDetailEvent: vi.fn(),
    clearDetailEvent: vi.fn(),
    reloadDetail: vi.fn(),
  };

  let fixture: ComponentFixture<EvidencePanelPageComponent>;
  let component: EvidencePanelPageComponent;
  let snapshot: EvidenceTimelineSnapshotStub;

  beforeEach(() => {
    vi.clearAllMocks();
    serviceStub.summaryValue = undefined;
    serviceStub.summaryError = undefined;
    snapshot = new EvidenceTimelineSnapshotStub();
    TestBed.overrideComponent(EvidencePanelPageComponent, {
      set: {
        providers: [
          EvidenceAttemptInfoService,
          { provide: EvidenceTimelineSnapshot, useValue: snapshot },
        ],
      },
    });
    TestBed.configureTestingModule({
      imports: [EvidencePanelPageComponent],
      providers: [
        { provide: EvidencePanelService, useValue: serviceStub },
        provideSpanishI18n(),
        { provide: EVIDENCE_TELEMETRY_CONFIG, useValue: { enabled: false } },
      ],
    });
    fixture = TestBed.createComponent(EvidencePanelPageComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('intentoId', 'intento-1');
    serviceStub.summaryValue = summary;
  });

  it('asks the explorer to show the first evidence event of the clicked flag', () => {
    // The first pass selects the attempt, which empties the snapshot stub: load it afterwards.
    fixture.detectChanges();
    snapshot.items.set([fileChange('evt-1', '2026-01-01T00:00:10Z')]);
    snapshot.complete.set(true);
    fixture.detectChanges();

    component.onFlagClicked(summary.flags[0]);

    expect(component.activeTab()).toBe('summary');
    expect(component.explorerReveal()).toBe('evt-1');
    fixture.detectChanges();
    // The explorer found it: the request is spent, the legacy chronology stays out.
    expect(component.explorerReveal()).toBeNull();
    expect(component.legacyTrail()).toBe(false);
    expect(
      explorer()
        ?.selected()
        ?.events.some(event => event.eventId === 'evt-1'),
    ).toBe(true);
  });

  it('does nothing when a flag has no evidence events', () => {
    fixture.detectChanges();

    component.onFlagClicked({
      code: 'CLOCK_SKEW',
      severity: 'LOW',
      evidenceEventIds: [],
      detail: null,
    });

    expect(component.explorerReveal()).toBeNull();
    expect(component.highlightEventId()).toBeNull();
    expect(component.legacyTrail()).toBe(false);
  });

  it('highlights the event in the legacy chronology when the explorer has no moment for it', () => {
    // The first pass selects the attempt, which empties the snapshot stub: load it afterwards.
    fixture.detectChanges();
    snapshot.items.set([fileChange('evt-1', '2026-01-01T00:00:10Z')]);
    snapshot.complete.set(true);
    fixture.detectChanges();

    component.onFlagClicked(summary.flags[1]);
    fixture.detectChanges();

    expect(component.legacyTrail()).toBe(true);
    expect(component.chartSelection()).toEqual({ type: null, eventId: 'evt-2' });
    expect(component.highlightEventId()).toBe('evt-2');
    expect(explorer()).toBeNull();
    // Nothing in the snapshot is the event, so no row of the legacy list is marked.
    const rows = timeline()?.rows() ?? [];
    expect(
      rows.every(row => row.kind !== 'item' || !timeline()?.isRowHighlighted(row.item.eventId)),
    ).toBe(true);
  });

  it('waits for the snapshot before giving up on an event it does not hold yet', () => {
    fixture.detectChanges();

    component.onFlagClicked(summary.flags[0]);
    fixture.detectChanges();
    expect(component.explorerReveal()).toBe('evt-1');
    expect(component.legacyTrail()).toBe(false);

    // The first pass selects the attempt, which empties the snapshot stub: load it afterwards.
    fixture.detectChanges();
    snapshot.items.set([fileChange('evt-1', '2026-01-01T00:00:10Z')]);
    fixture.detectChanges();
    expect(component.explorerReveal()).toBeNull();
    expect(component.legacyTrail()).toBe(false);
  });
});
