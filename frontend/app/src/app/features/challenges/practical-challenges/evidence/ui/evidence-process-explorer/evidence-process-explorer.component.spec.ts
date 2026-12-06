import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { vi } from 'vitest';

import {
  DEFAULT_SYSTEM_SETTINGS,
  SystemSettingsService,
} from '../../../../../../core/config/system-settings';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { momentOfEvent } from '../../data-access/evidence-moments';
import { EvidenceMoment } from '../../data-access/evidence-moments.models';
import { CreateReviewMark } from '../../data-access/review-marks.models';
import { EvidenceGap, EvidenceSession, TimelineItem } from '../../evidence-panel.models';
import { EvidenceMarkComposerComponent } from '../evidence-mark-composer/evidence-mark-composer.component';
import { EvidenceMomentInspectorComponent } from '../evidence-moment-inspector/evidence-moment-inspector.component';
import { EvidenceMomentListComponent } from '../evidence-moment-list/evidence-moment-list.component';
import { EvidenceProcessFiltersComponent } from '../evidence-process-filters/evidence-process-filters.component';
import { EvidenceProcessLanesComponent } from '../evidence-process-lanes/evidence-process-lanes.component';
import { EvidenceProcessStatsComponent } from '../evidence-process-stats/evidence-process-stats.component';
import { EvidenceSignalBoardComponent } from '../evidence-signal-board/evidence-signal-board.component';
import {
  EXPLORER_CLOCK_INTERVAL_MS,
  EvidenceProcessExplorerComponent,
} from './evidence-process-explorer.component';

/** One recorded event with the fields the explorer reads; the rest is neutral. */
const item = (eventId: string, type: string, serverTs: string, subject?: string): TimelineItem => ({
  eventId,
  sessionId: 's-1',
  type,
  serverTs,
  clientTs: null,
  confidence: 'ATTESTED',
  confidenceExplanation: 'observed',
  confidenceReferences: [],
  source: 'SERVER',
  summary: `event ${eventId}`,
  payloadAvailable: true,
  payloadErased: false,
  flagCodes: [],
  preview: subject
    ? {
        subject,
        detail: null,
        addedLines: null,
        removedLines: null,
        lines: null,
        characters: null,
        bytes: null,
        applied: null,
      }
    : null,
});

const session = (state: string): EvidenceSession => ({
  sessionId: 's-1',
  state,
  startedAt: '2026-01-01T00:00:00Z',
  endedAt: state === 'ENDED' ? '2026-01-01T00:30:00Z' : null,
  chainVerdict: 'OK',
});

describe('EvidenceProcessExplorerComponent', () => {
  let fixture: ComponentFixture<EvidenceProcessExplorerComponent>;
  let component: EvidenceProcessExplorerComponent;

  const items = [
    item('e-session', 'SESSION_STARTED', '2026-01-01T00:00:00Z'),
    item('e-main', 'FILE_CHANGED', '2026-01-01T00:05:00Z', 'src/Main.java'),
    item('e-util', 'FILE_CHANGED', '2026-01-01T00:10:00Z', 'src/Util.java'),
    item('e-beat', 'HEARTBEAT', '2026-01-01T00:12:00Z'),
  ];

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const child = <T>(type: new (...args: never[]) => T): T =>
    fixture.debugElement.query(By.directive(type)).componentInstance as T;
  const moment = (eventId: string): EvidenceMoment => {
    const found = momentOfEvent(component.moments(), eventId);
    if (!found) throw new Error(`no moment for ${eventId}`);
    return found;
  };
  const press = (key: string, target: EventTarget = root(), init: KeyboardEventInit = {}): void => {
    target.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, ...init }));
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EvidenceProcessExplorerComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: SystemSettingsService,
          useValue: {
            settings: signal({ ...DEFAULT_SYSTEM_SETTINGS, timeZone: 'America/Argentina/Cordoba' }),
          },
        },
      ],
    });
    fixture = TestBed.createComponent(EvidenceProcessExplorerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('attemptId', 'attempt-1');
    fixture.componentRef.setInput('items', items);
    fixture.componentRef.setInput('sessions', [session('ENDED')]);
    fixture.componentRef.setInput('complete', true);
  });

  describe('states', () => {
    it('waits for the first read before laying anything out', () => {
      fixture.componentRef.setInput('items', []);
      fixture.componentRef.setInput('complete', false);
      fixture.componentRef.setInput('loading', true);
      fixture.detectChanges();

      expect(root().querySelector('generic-page-loading')).not.toBeNull();
      expect(root().querySelector('app-evidence-moment-list')).toBeNull();
    });

    it('tells a failed first read with a retry', () => {
      fixture.componentRef.setInput('items', []);
      fixture.componentRef.setInput('complete', false);
      fixture.componentRef.setInput('failed', true);
      fixture.detectChanges();
      const retried = vi.fn();
      component.retryLoad.subscribe(retried);

      expect(root().querySelector('app-error-state')).not.toBeNull();
      expect(root().querySelector('app-evidence-moment-list')).toBeNull();
      root().querySelector<HTMLButtonElement>('app-error-state button')?.click();

      expect(retried).toHaveBeenCalledTimes(1);
    });

    it('keeps the layout when a later read fails and passes the failure to the list', () => {
      fixture.componentRef.setInput('failed', true);
      fixture.detectChanges();

      expect(root().querySelector('app-error-state')).toBeNull();
      expect(child(EvidenceMomentListComponent).failed()).toBe(true);
    });

    it('lays out strip, signals, lanes, filters, list and inspector, and counts the visible moments', () => {
      fixture.detectChanges();

      for (const selector of [
        'app-evidence-process-stats',
        'app-evidence-signal-board',
        'app-evidence-process-lanes',
        'app-evidence-process-filters',
        'app-evidence-moment-list',
        'app-evidence-moment-inspector',
        'app-evidence-mark-composer',
      ]) {
        expect(root().querySelector(selector)).not.toBeNull();
      }
      // The heartbeat is technical: it stays out until it is asked for.
      expect(component.visible().length).toBe(3);
      expect(child(EvidenceMomentListComponent).totalEvents()).toBe(4);
      expect(root().querySelector('[role="status"]')?.textContent).toContain('3 momentos visibles');
    });
  });

  describe('filters', () => {
    beforeEach(() => fixture.detectChanges());

    it('narrows the list and the lanes to the chosen category, and counts the rest', () => {
      child(EvidenceProcessStatsComponent).categorySelected.emit('files');
      fixture.detectChanges();

      expect(component.category()).toBe('files');
      expect(component.visible().map(m => m.category)).toEqual(['files', 'files']);
      expect(child(EvidenceMomentListComponent).moments()).toEqual(component.visible());
      expect([...child(EvidenceProcessLanesComponent).visibleIds()].length).toBe(2);
      expect(child(EvidenceProcessFiltersComponent).counts().files).toBe(2);
    });

    it('searches the subject of the moments, ignoring case and spaces around', () => {
      component.query.set('  MAIN.java ');
      fixture.detectChanges();

      expect(component.visible().map(m => m.subject)).toEqual(['src/Main.java']);
      expect(child(EvidenceMomentListComponent).query()).toBe('main.java');
    });

    it('shows the technical moments only when asked, and counts them', () => {
      expect(child(EvidenceProcessFiltersComponent).technicalCount()).toBe(1);
      component.showTechnical.set(true);
      fixture.detectChanges();

      expect(component.visible().length).toBe(4);
    });

    it('clears category, search and signals when the list asks for it', () => {
      component.category.set('terminal');
      component.query.set('zzz');
      component.signalsOnly.set(true);
      fixture.detectChanges();

      child(EvidenceMomentListComponent).filtersCleared.emit();

      expect(component.category()).toBe('all');
      expect(component.query()).toBe('');
      expect(component.signalsOnly()).toBe(false);
    });
  });

  describe('selection', () => {
    beforeEach(() => fixture.detectChanges());

    it('selects from the list and tells the inspector where it stands among the visible', () => {
      const main = moment('e-main');
      child(EvidenceMomentListComponent).momentSelected.emit(main.id);
      fixture.detectChanges();

      const inspector = child(EvidenceMomentInspectorComponent);
      expect(component.selectedId()).toBe(main.id);
      expect(inspector.moment()).toBe(component.selected());
      expect(inspector.position()).toEqual({
        index: component.visible().indexOf(main),
        total: 3,
      });
      expect(child(EvidenceProcessLanesComponent).selectedId()).toBe(main.id);
    });

    it('selects from the lanes and from the inspector links', () => {
      child(EvidenceProcessLanesComponent).momentSelected.emit(moment('e-util').id);
      expect(component.selectedId()).toBe(moment('e-util').id);

      child(EvidenceMomentInspectorComponent).momentRequested.emit(moment('e-main').id);
      expect(component.selectedId()).toBe(moment('e-main').id);
    });

    it('turns the technical moments on when one is selected', () => {
      expect(component.showTechnical()).toBe(false);

      component.select(moment('e-beat').id);

      expect(component.showTechnical()).toBe(true);
      expect(component.selected()?.technical).toBe(true);
    });

    it('clears the filters that hide the selected moment', () => {
      component.category.set('session');
      component.query.set('session');
      fixture.detectChanges();

      component.select(moment('e-main').id);

      expect(component.category()).toBe('all');
      expect(component.query()).toBe('');
      expect(component.visible()).toContain(moment('e-main'));
    });

    it('steps over the visible moments and stops at both ends', () => {
      const [first, second, third] = component.visible();

      component.step(1);
      expect(component.selectedId()).toBe(first.id);
      child(EvidenceMomentInspectorComponent).stepRequested.emit(1);
      expect(component.selectedId()).toBe(second.id);
      child(EvidenceProcessLanesComponent).stepRequested.emit(1);
      expect(component.selectedId()).toBe(third.id);
      component.step(1);
      expect(component.selectedId()).toBe(third.id);
      component.step(-1);
      expect(component.selectedId()).toBe(second.id);
    });

    it('starts from the last moment when stepping back with nothing selected', () => {
      component.step(-1);

      expect(component.selectedId()).toBe(component.visible().at(-1)?.id ?? null);
    });

    it('selects the first moment of a phase, from the overview of the inspector', () => {
      const phase = component.model().phases[0];

      child(EvidenceMomentInspectorComponent).phaseRequested.emit(phase.id);

      expect(component.selected()?.phaseId).toBe(phase.id);
    });

    it('closes the inspector and drops the payload read', () => {
      const closed = vi.fn();
      component.detailClosed.subscribe(closed);
      component.select(moment('e-main').id);

      child(EvidenceMomentInspectorComponent).closed.emit();
      fixture.detectChanges();

      expect(component.selectedId()).toBeNull();
      expect(child(EvidenceMomentInspectorComponent).moment()).toBeNull();
      expect(closed).toHaveBeenCalledTimes(1);
    });

    it('closes the payload of the previous moment unless the new one holds that event', () => {
      const closed = vi.fn();
      component.detailClosed.subscribe(closed);
      const main = moment('e-main');
      component.select(main.id);
      fixture.componentRef.setInput('selectedItem', main.primary);
      fixture.detectChanges();

      component.select(main.id);
      expect(closed).not.toHaveBeenCalled();

      component.select(moment('e-util').id);
      expect(closed).toHaveBeenCalledTimes(1);
    });

    it('passes the detail of the page to the inspector and its requests back up', () => {
      const requested = vi.fn();
      const retried = vi.fn();
      const referenced = vi.fn();
      component.detailRequested.subscribe(requested);
      component.detailRetry.subscribe(retried);
      component.referenceRequested.subscribe(referenced);
      fixture.componentRef.setInput('detailState', 'ready');
      fixture.componentRef.setInput('detailPayload', { path: 'src/Main.java' });
      fixture.detectChanges();
      const inspector = child(EvidenceMomentInspectorComponent);

      expect(inspector.detailState()).toBe('ready');
      expect(inspector.detailPayload()).toEqual({ path: 'src/Main.java' });
      expect(inspector.attemptId()).toBe('attempt-1');
      inspector.detailRequested.emit(items[1]);
      inspector.detailRetry.emit();
      inspector.referenceRequested.emit({ eventId: 'e-util' });

      expect(requested).toHaveBeenCalledWith(items[1]);
      expect(retried).toHaveBeenCalledTimes(1);
      expect(referenced).toHaveBeenCalledWith({ eventId: 'e-util' });
    });

    it('selects the gap moment a signal note asks for', () => {
      const gap: EvidenceGap = {
        kind: 'HEARTBEAT_GAP',
        from: 0,
        to: 0,
        fromAt: '2026-01-01T00:15:00Z',
        toAt: '2026-01-01T00:25:00Z',
        status: 'UNEXPLAINED',
      };
      fixture.componentRef.setInput('gaps', [gap]);
      fixture.detectChanges();

      child(EvidenceSignalBoardComponent).gapRequested.emit(gap);

      expect(component.selected()?.kind).toBe('gap');
    });

    it('shows the moment of an event a signal names', () => {
      child(EvidenceSignalBoardComponent).eventRequested.emit('e-util');

      expect(component.selected()).toBe(moment('e-util'));
    });
  });

  describe('keyboard', () => {
    beforeEach(() => fixture.detectChanges());

    it('moves with j and k', () => {
      press('j');
      const first = component.selectedId();
      press('j');
      expect(component.selectedId()).not.toBe(first);
      press('k');
      expect(component.selectedId()).toBe(first);
    });

    it('focuses the search with the slash', () => {
      const focus = vi.spyOn(child(EvidenceProcessFiltersComponent), 'focusSearch');

      press('/');

      expect(focus).toHaveBeenCalledTimes(1);
    });

    it('cites and uncites the selected moment with c, and does nothing without one', () => {
      press('c');
      expect(component.citedIds().size).toBe(0);

      component.select(moment('e-main').id);
      press('c');
      expect([...component.citedIds()]).toEqual([moment('e-main').id]);
      expect(child(EvidenceMarkComposerComponent).cited()).toEqual([moment('e-main')]);
      expect(child(EvidenceMomentListComponent).citedIds().size).toBe(1);
      expect(child(EvidenceMomentInspectorComponent).cited()).toBe(true);

      press('c');
      expect(component.citedIds().size).toBe(0);
    });

    it('picks a category with a number key, and every moment with 0', () => {
      press('1');
      expect(component.category()).toBe('ai');
      press('2');
      expect(component.category()).toBe('files');
      press('0');
      expect(component.category()).toBe('all');
    });

    it('ignores the keys typed in a text field and the ones with a modifier', () => {
      const field = document.createElement('input');
      root().appendChild(field);

      press('j', field);
      press('1', field);
      press('j', root(), { ctrlKey: true });
      press('c', root(), { metaKey: true });

      expect(component.selectedId()).toBeNull();
      expect(component.category()).toBe('all');
      expect(component.citedIds().size).toBe(0);
    });

    it('leaves the number keys to the lanes while they have the focus', () => {
      const lanes = root().querySelector('app-evidence-process-lanes')!;

      press('3', lanes);

      expect(component.category()).toBe('all');
    });

    it('ignores the shortcuts while the mark drawer is open', () => {
      component.markOpen.set(true);

      press('j');

      expect(component.selectedId()).toBeNull();
    });
  });

  describe('revealing an event asked from outside', () => {
    it('selects its moment, moves the focus to the inspector and answers true', () => {
      const handled = vi.fn();
      component.revealHandled.subscribe(handled);
      fixture.detectChanges();
      const focus = vi.spyOn(child(EvidenceMomentInspectorComponent), 'focus');

      fixture.componentRef.setInput('revealEventId', 'e-util');
      fixture.detectChanges();
      fixture.detectChanges();

      expect(component.selected()).toBe(moment('e-util'));
      expect(focus).toHaveBeenCalledTimes(1);
      expect(handled).toHaveBeenCalledTimes(1);
      expect(handled).toHaveBeenCalledWith(true);
    });

    it('does not select it again when the model is rebuilt, and does again for a new id', () => {
      const handled = vi.fn();
      component.revealHandled.subscribe(handled);
      fixture.componentRef.setInput('revealEventId', 'e-util');
      fixture.detectChanges();
      component.select(moment('e-main').id);

      fixture.componentRef.setInput('flags', []);
      fixture.componentRef.setInput('items', [...items]);
      fixture.detectChanges();
      expect(component.selected()).toBe(moment('e-main'));
      expect(handled).toHaveBeenCalledTimes(1);

      fixture.componentRef.setInput('revealEventId', null);
      fixture.detectChanges();
      fixture.componentRef.setInput('revealEventId', 'e-util');
      fixture.detectChanges();
      expect(component.selected()).toBe(moment('e-util'));
      expect(handled).toHaveBeenCalledTimes(2);
    });

    it('answers false when the snapshot is complete and holds no such event', () => {
      const handled = vi.fn();
      component.revealHandled.subscribe(handled);

      fixture.componentRef.setInput('revealEventId', 'absent');
      fixture.detectChanges();

      expect(handled).toHaveBeenCalledWith(false);
      expect(component.selectedId()).toBeNull();
    });

    it('waits while the snapshot is still arriving, then answers', () => {
      const handled = vi.fn();
      component.revealHandled.subscribe(handled);
      fixture.componentRef.setInput('complete', false);
      fixture.componentRef.setInput('items', items.slice(0, 2));
      fixture.componentRef.setInput('revealEventId', 'e-util');
      fixture.detectChanges();
      expect(handled).not.toHaveBeenCalled();

      fixture.componentRef.setInput('items', items);
      fixture.detectChanges();

      expect(handled).toHaveBeenCalledWith(true);
      expect(component.selected()).toBe(moment('e-util'));
    });

    it('answers false when the snapshot failed and holds no such event', () => {
      const handled = vi.fn();
      component.revealHandled.subscribe(handled);
      fixture.componentRef.setInput('complete', false);
      fixture.componentRef.setInput('failed', true);
      fixture.componentRef.setInput('revealEventId', 'absent');
      fixture.detectChanges();

      expect(handled).toHaveBeenCalledWith(false);
    });

    it('turns the technical events on for a technical moment', () => {
      fixture.componentRef.setInput('revealEventId', 'e-beat');
      fixture.detectChanges();

      expect(component.showTechnical()).toBe(true);
      expect(component.selected()?.technical).toBe(true);
    });
  });

  describe('marks', () => {
    const mark: CreateReviewMark = {
      motive: 'EXTERNAL_COPY',
      severity: 'SUSPICION',
      rationale: 'Pegó un bloque entero que no escribió él ni salió del tutor.',
      evidenceEventIds: ['e-main', 'e-util'],
      confirm: false,
    };

    beforeEach(() => {
      fixture.detectChanges();
      for (const eventId of ['e-main', 'e-util']) {
        component.select(moment(eventId).id);
        component.toggleCite();
      }
      fixture.detectChanges();
    });

    it('cites in time order and hands the composer the cited moments', () => {
      expect(child(EvidenceMarkComposerComponent).cited()).toEqual([
        moment('e-main'),
        moment('e-util'),
      ]);
    });

    it('does not cite a gap, which has no event', () => {
      const gap: EvidenceGap = {
        kind: 'HEARTBEAT_GAP',
        from: 0,
        to: 0,
        fromAt: '2026-01-01T00:15:00Z',
        toAt: '2026-01-01T00:25:00Z',
        status: 'UNEXPLAINED',
      };
      fixture.componentRef.setInput('gaps', [gap]);
      fixture.detectChanges();
      const before = component.citedIds().size;

      component.select(component.moments().find(m => m.kind === 'gap')?.id ?? '');
      component.toggleCite();

      expect(component.citedIds().size).toBe(before);
    });

    it('does not cite a tutor interaction, neither by method nor with the c shortcut', () => {
      fixture.componentRef.setInput('items', [
        ...items,
        {
          ...item('e-tutor', 'TUTOR_INTERACTION', '2026-01-01T00:11:00Z'),
          recordKind: 'TUTOR_INTERACTION',
        },
      ]);
      fixture.detectChanges();
      const tutor = moment('e-tutor');
      expect(tutor.primary?.recordKind).toBe('TUTOR_INTERACTION');
      const before = new Set(component.citedIds());

      component.select(tutor.id);
      press('c');
      component.toggleCite();

      expect(component.citedIds()).toEqual(before);
      expect(component.citedIds().has(tutor.id)).toBe(false);
    });

    it('re-emits what the composer submits and passes the saving state down', () => {
      const submitted = vi.fn();
      component.markSubmitted.subscribe(submitted);
      fixture.componentRef.setInput('markSaving', true);
      fixture.componentRef.setInput('markFailed', true);
      fixture.detectChanges();
      const composer = child(EvidenceMarkComposerComponent);

      composer.submitted.emit(mark);

      expect(submitted).toHaveBeenCalledWith(mark);
      expect(composer.saving()).toBe(true);
      expect(composer.failed()).toBe(true);
    });

    it('empties the tray when the composer clears it', () => {
      child(EvidenceMarkComposerComponent).cleared.emit();

      expect(component.citedIds().size).toBe(0);
    });

    it('empties the tray, the form and the drawer once a mark was saved', () => {
      const composer = child(EvidenceMarkComposerComponent);
      const reset = vi.spyOn(composer, 'reset');
      component.markOpen.set(true);
      fixture.detectChanges();

      fixture.componentRef.setInput('markSavedTick', 1);
      fixture.detectChanges();

      expect(component.citedIds().size).toBe(0);
      expect(component.markOpen()).toBe(false);
      expect(reset).toHaveBeenCalledTimes(1);
    });

    it('keeps the tray while the mark has not been saved', () => {
      fixture.componentRef.setInput('markFailed', true);
      fixture.detectChanges();

      expect(component.citedIds().size).toBe(2);
    });
  });

  describe('a session in progress', () => {
    it('keeps counting only while a session is active', () => {
      vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
      try {
        vi.setSystemTime(new Date('2026-01-01T00:20:00Z'));
        fixture.componentRef.setInput('sessions', [session('ACTIVE')]);
        fixture.detectChanges();
        const before = component.model().stats.sessionMs;

        vi.advanceTimersByTime(EXPLORER_CLOCK_INTERVAL_MS * 3);
        fixture.detectChanges();

        expect(component.model().stats.sessionMs).toBeGreaterThan(before);

        fixture.componentRef.setInput('sessions', [session('ENDED')]);
        fixture.detectChanges();
        const ended = component.model().stats.sessionMs;
        vi.advanceTimersByTime(EXPLORER_CLOCK_INTERVAL_MS * 3);
        fixture.detectChanges();
        expect(component.model().stats.sessionMs).toBe(ended);
      } finally {
        fixture.destroy();
        vi.useRealTimers();
      }
    });
  });

  describe('revealing an event named by a signal', () => {
    it('waits for a later page and selects the moment once it arrives', () => {
      const unresolved = vi.fn();
      component.revealUnresolved.subscribe(unresolved);
      fixture.componentRef.setInput('complete', false);
      fixture.componentRef.setInput('loading', true);
      fixture.componentRef.setInput('items', items.slice(0, 2));
      fixture.detectChanges();

      component.revealEvent('e-util');
      fixture.detectChanges();
      expect(component.selectedId()).toBeNull();
      expect(unresolved).not.toHaveBeenCalled();

      fixture.componentRef.setInput('items', items);
      fixture.detectChanges();

      expect(component.selected()).toBe(moment('e-util'));
      expect(unresolved).not.toHaveBeenCalled();
    });

    it('keeps the pick of the user over a reveal still waiting for its page', () => {
      fixture.componentRef.setInput('complete', false);
      fixture.componentRef.setInput('loading', true);
      fixture.componentRef.setInput('items', items.slice(0, 2));
      fixture.detectChanges();
      component.revealEvent('e-util');
      fixture.detectChanges();

      component.select(moment('e-main').id);
      fixture.componentRef.setInput('items', items);
      fixture.componentRef.setInput('complete', true);
      fixture.detectChanges();

      expect(component.selected()).toBe(moment('e-main'));
    });

    it('drops a waiting reveal when another attempt is opened', () => {
      fixture.componentRef.setInput('complete', false);
      fixture.componentRef.setInput('loading', true);
      fixture.componentRef.setInput('items', items.slice(0, 2));
      fixture.detectChanges();
      component.revealEvent('e-util');
      fixture.detectChanges();

      fixture.componentRef.setInput('attemptId', 'attempt-2');
      fixture.detectChanges();
      fixture.componentRef.setInput('items', items);
      fixture.componentRef.setInput('complete', true);
      fixture.detectChanges();

      expect(component.selectedId()).toBeNull();
    });

    it('asks the page to fall back when the snapshot settles without that event', () => {
      const unresolved = vi.fn();
      component.revealUnresolved.subscribe(unresolved);
      fixture.componentRef.setInput('complete', false);
      fixture.componentRef.setInput('loading', true);
      fixture.detectChanges();

      component.revealEvent('absent');
      fixture.detectChanges();
      expect(unresolved).not.toHaveBeenCalled();

      fixture.componentRef.setInput('loading', false);
      fixture.componentRef.setInput('failed', true);
      fixture.detectChanges();

      expect(unresolved).toHaveBeenCalledTimes(1);
      expect(unresolved).toHaveBeenCalledWith('absent');
    });

    it('asks the page at once when the snapshot is already complete', () => {
      const unresolved = vi.fn();
      component.revealUnresolved.subscribe(unresolved);
      fixture.detectChanges();

      component.revealEvent('absent');

      expect(unresolved).toHaveBeenCalledTimes(1);
      expect(unresolved).toHaveBeenCalledWith('absent');
    });
  });
});
