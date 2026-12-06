import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { StudentQuestion } from '../../data-access/student-attempt.models';
import { sceneArt } from './arcade-scenes';
import { ArcadeWalkwayComponent, MACHINE_CLOSE_MS } from './arcade-walkway.component';

/** A controlled walk: each callback represents the player physically reaching a stop. */
describe('Arcade answer animation', () => {
  let fixture: ComponentFixture<ArcadeWalkwayComponent>;
  let walkway: ArcadeWalkwayComponent;
  let arrivals: (() => void)[];
  let destinations: number[];
  let emitted = vi.fn();

  const render = (type: string, payload: unknown, response: unknown): void => {
    fixture = TestBed.createComponent(ArcadeWalkwayComponent);
    const question: StudentQuestion = {
      itemVersionId: 1,
      type,
      payload,
      points: 10,
      statement: 'Demo',
    };
    fixture.componentRef.setInput('questions', [question]);
    fixture.componentRef.setInput('answers', response === undefined ? {} : { 1: response });
    fixture.componentRef.setInput('sceneOverride', {
      ...sceneArt('MEADOW'),
      props: undefined,
      terrain: undefined,
      finale: undefined,
    });
    fixture.detectChanges();
    walkway = fixture.componentInstance;
    emitted = vi.fn();
    walkway.answer.subscribe(emitted);
    arrivals = [];
    destinations = [];
    const walker = walkway as unknown as {
      autoWalkTo: (x: number, arrive: () => void) => void;
    };
    vi.spyOn(walker, 'autoWalkTo').mockImplementation((x, arrive) => {
      destinations.push(x);
      arrivals.push(arrive);
    });
    walkway.openIndex.set(0);
  };

  const arrive = (): void => {
    expect(arrivals).toHaveLength(1);
    arrivals.shift()?.();
    fixture.detectChanges();
  };

  const next = (): void => {
    vi.advanceTimersByTime(500 / walkway.speedFactor());
    fixture.detectChanges();
  };

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  afterEach(() => {
    fixture?.destroy();
    vi.restoreAllMocks();
    vi.useRealTimers();
  });

  it('collects ordering objects one at a time in the selected order', () => {
    const order = ['commit', 'edit', 'push'];
    render('ORDERING', { items: ['edit', 'commit', 'push'] }, { order });
    walkway.closeDialog();
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(walkway.collectedOf(0)).toEqual([]);
    expect(host.querySelectorAll('.scroll')).toHaveLength(3);
    for (let index = 0; index < order.length; index++) {
      arrive();
      expect(walkway.collectedOf(0)).toEqual(order.slice(0, index + 1));
      expect(host.querySelectorAll('.scroll')).toHaveLength(2 - index);
      expect(walkway.busy()).toBe(true);
      next();
    }
    expect(destinations).toEqual([1, 0, 2].map(spot => walkway.spotX(0, spot)));
    expect(walkway.busy()).toBe(false);
    expect(walkway.answers()[1]).toEqual({ order });
    expect(emitted).not.toHaveBeenCalled();
  });

  it('keeps every ordering object on the scene while changing the dialog, until delivery and pickup', () => {
    render('ORDERING', { items: ['edit', 'commit', 'push'] }, undefined);
    const dialog = walkway as unknown as {
      answerFromDialog: (index: number, response: unknown) => void;
    };
    for (const order of [
      ['commit', 'edit', 'push'],
      ['push', 'commit', 'edit'],
    ]) {
      dialog.answerFromDialog(0, { order });
      fixture.componentRef.setInput('answers', { 1: { order } });
      fixture.detectChanges();
      expect(walkway.collectedOf(0)).toEqual([]);
      expect((fixture.nativeElement as HTMLElement).querySelectorAll('.scroll')).toHaveLength(3);
      expect(destinations).toEqual([]);
    }
    walkway.closeDialog();
    expect(walkway.collectedOf(0)).toEqual([]);
    arrive();
    expect(walkway.collectedOf(0)).toEqual(['push']);
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('.scroll')).toHaveLength(2);
    next();
    arrive();
    expect(walkway.collectedOf(0)).toEqual(['push', 'commit']);
    next();
    arrive();
    next();
    expect(walkway.collectedOf(0)).toEqual(['push', 'commit', 'edit']);
  });

  it('keeps matching crates and bridge planks in place while editing their dialog answers', () => {
    render('MATCHING', { left: ['a', 'b'], right: ['x', 'y'] }, undefined);
    const dialog = walkway as unknown as {
      answerFromDialog: (index: number, response: unknown) => void;
    };
    const response = {
      pairs: [
        { left: 'a', right: 'x' },
        { left: 'b', right: 'y' },
      ],
    };
    dialog.answerFromDialog(0, response);
    fixture.componentRef.setInput('answers', { 1: response });
    fixture.detectChanges();
    expect(walkway.itemOnFloor(0, 'a')).toBe(true);
    expect(walkway.itemOnFloor(0, 'b')).toBe(true);
    expect(walkway.occupant(0, 'x')).toBeNull();
    expect(walkway.occupant(0, 'y')).toBeNull();
    fixture.destroy();

    render(
      'MISSING_WORD',
      { text: '___ ___', gaps: [{ options: ['a', 'b'] }, { options: ['c', 'd'] }] },
      undefined,
    );
    const bridgeDialog = walkway as unknown as {
      answerFromDialog: (index: number, response: unknown) => void;
    };
    bridgeDialog.answerFromDialog(0, { selectedIndexes: [0, 1] });
    fixture.componentRef.setInput('answers', { 1: { selectedIndexes: [0, 1] } });
    fixture.detectChanges();
    expect(walkway.plankIn(0, 0)).toBeNull();
    expect(walkway.plankIn(0, 1)).toBeNull();
  });

  it('replays a changed order completely even if an earlier manual collection shares its prefix', () => {
    render('ORDERING', { items: ['edit', 'commit', 'push'] }, undefined);
    walkway.openIndex.set(null);
    walkway.useSpot(0, 0);
    fixture.componentRef.setInput('answers', { 1: { order: ['edit', 'push', 'commit'] } });
    fixture.detectChanges();
    walkway.openIndex.set(0);
    walkway.closeDialog();
    for (let index = 0; index < 3; index++) {
      arrive();
      next();
    }
    expect(walkway.collectedOf(0)).toEqual(['edit', 'push', 'commit']);
    expect(destinations).toEqual([0, 2, 1].map(spot => walkway.spotX(0, spot)));
  });

  it('carries each selected plank before filling its hole, leaving later holes empty', () => {
    const response = { selectedIndexes: [1, 0] };
    render(
      'MISSING_WORD',
      {
        text: 'A ___ B ___',
        gaps: [{ options: ['a', 'b'] }, { options: ['c', 'd'] }],
      },
      response,
    );
    walkway.closeDialog();
    expect(walkway.plankIn(0, 0)).toBeNull();
    expect(walkway.plankIn(0, 1)).toBeNull();
    arrive();
    expect(walkway.carried()).toMatchObject({ kind: 'plank', gap: 0, option: 1 });
    expect(walkway.plankIn(0, 0)).toBeNull();
    next();
    arrive();
    expect(walkway.carried()).toBeNull();
    expect(walkway.plankIn(0, 0)).toBe('b');
    expect(walkway.plankIn(0, 1)).toBeNull();
    next();
    arrive();
    expect(walkway.carried()).toMatchObject({ kind: 'plank', gap: 1, option: 0 });
    next();
    arrive();
    expect(walkway.plankIn(0, 1)).toBe('c');
    next();
    expect(destinations).toEqual([1, 2, 3, 5].map(spot => walkway.spotX(0, spot)));
    expect(walkway.busy()).toBe(false);
    expect(walkway.answers()[1]).toEqual(response);
    expect(emitted).not.toHaveBeenCalled();
  });

  it.each(['MATCHING', 'RANDOM_MATCHING'])(
    'delivers %s pairs one at a time, including swapped destinations',
    type => {
      const response = {
        pairs: [
          { left: 'a', right: 'y' },
          { left: 'b', right: 'x' },
        ],
      };
      render(type, { left: ['a', 'b'], right: ['x', 'y'] }, response);
      walkway.closeDialog();
      expect(walkway.occupant(0, 'x')).toBeNull();
      expect(walkway.occupant(0, 'y')).toBeNull();
      arrive();
      expect(walkway.carried()?.label).toBe('b');
      next();
      arrive();
      expect(walkway.occupant(0, 'x')).toBe('b');
      expect(walkway.occupant(0, 'y')).toBeNull();
      next();
      arrive();
      expect(walkway.carried()?.label).toBe('a');
      next();
      arrive();
      expect(walkway.occupant(0, 'y')).toBe('a');
      next();
      expect(walkway.busy()).toBe(false);
      expect(walkway.carried()).toBeNull();
      expect(walkway.answers()[1]).toEqual(response);
      expect(emitted).not.toHaveBeenCalled();
    },
  );

  const examples: {
    name: string;
    type: string;
    payload: unknown;
    response: unknown;
    stops: number;
  }[] = [
    {
      name: 'image drag fallback',
      type: 'DRAG_AND_DROP_IMAGE',
      payload: {},
      response: { placements: [] },
      stops: 0,
    },
    {
      name: 'marker drag fallback',
      type: 'DRAG_AND_DROP_MARKERS',
      payload: {},
      response: { placements: [] },
      stops: 0,
    },
    {
      name: 'single choice',
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['a', 'b'] },
      response: { selectedIndex: 0 },
      stops: 1,
    },
    {
      name: 'multiple answers',
      type: 'MULTIPLE_CHOICE',
      payload: { options: ['a', 'b'], multipleAnswers: true },
      response: { selectedIndexes: [0, 1] },
      stops: 0,
    },
    { name: 'false answer', type: 'TRUE_FALSE', payload: {}, response: { value: false }, stops: 1 },
    {
      name: 'short text',
      type: 'SHORT_ANSWER',
      payload: {},
      response: { answer: 'hello' },
      stops: 0,
    },
    {
      name: 'open text',
      type: 'OPEN_ANSWER',
      payload: {},
      response: { answer: 'hello' },
      stops: 0,
    },
    { name: 'numeric zero', type: 'NUMERIC', payload: {}, response: { value: 0 }, stops: 0 },
    {
      name: 'calculated',
      type: 'CALCULATED',
      payload: { values: { x: 2 } },
      response: { value: 4 },
      stops: 0,
    },
    {
      name: 'simple calculated',
      type: 'CALCULATED_SIMPLE',
      payload: { values: { x: 2 } },
      response: { value: 4 },
      stops: 0,
    },
    {
      name: 'calculated choice',
      type: 'CALCULATED_MULTIPLE_CHOICE',
      payload: { options: [2, 4], values: { x: 2 } },
      response: { selectedIndex: 1 },
      stops: 1,
    },
    {
      name: 'mixed CLOZE',
      type: 'CLOZE',
      payload: {
        text: '___ ___ ___ ___',
        blanks: [
          { type: 'MULTIPLE_CHOICE', payload: { options: ['a', 'b'] } },
          { type: 'TRUE_FALSE', payload: {} },
          { type: 'SHORT_ANSWER', payload: {} },
          { type: 'NUMERIC', payload: {} },
        ],
      },
      response: {
        blanks: [
          { index: 0, response: { selectedIndex: 1 } },
          { index: 1, response: { value: false } },
          { index: 2, response: { answer: 'hello' } },
          { index: 3, response: { value: 0 } },
        ],
      },
      stops: 4,
    },
    {
      name: 'partial CLOZE',
      type: 'CLOZE',
      payload: {
        text: '___ ___',
        blanks: [
          { type: 'TRUE_FALSE', payload: {} },
          { type: 'NUMERIC', payload: {} },
        ],
      },
      response: { blanks: [{ index: 1, response: { value: 0 } }] },
      stops: 1,
    },
    { name: 'unanswered', type: 'NUMERIC', payload: {}, response: undefined, stops: 0 },
  ];

  it.each(['SHORT_ANSWER', 'OPEN_ANSWER', 'NUMERIC', 'CALCULATED', 'CALCULATED_SIMPLE'])(
    'keeps the sent mark visible before closing a %s machine and handing control back',
    type => {
      render(type, {}, undefined);
      walkway.openIndex.set(null);
      walkway.signIndex.set(0);
      walkway.machineIndex.set(0);
      if (type === 'SHORT_ANSWER') walkway.confirmTypewriter('hello');
      else if (type === 'OPEN_ANSWER') walkway.confirmParchment('hello');
      else walkway.confirmCalculator(0);
      expect(emitted).toHaveBeenCalledOnce();
      expect(walkway.machineIndex()).toBe(0);
      expect(walkway.sentMark()).toBe(true);
      expect(walkway.busy()).toBe(true);
      vi.advanceTimersByTime(MACHINE_CLOSE_MS);
      expect(walkway.machineIndex()).toBeNull();
      expect(walkway.signIndex()).toBeNull();
      expect(walkway.busy()).toBe(false);
      expect(destinations).toEqual([]);
    },
  );

  it('opens each chosen CLOZE chest only on arrival, keeping the other chests closed', () => {
    const response = {
      blanks: [
        { index: 0, response: { value: false } },
        { index: 1, response: { value: true } },
      ],
    };
    render(
      'CLOZE',
      {
        text: '___ ___',
        blanks: [
          { type: 'TRUE_FALSE', payload: {} },
          { type: 'TRUE_FALSE', payload: {} },
        ],
      },
      response,
    );
    const dialog = walkway as unknown as {
      answerFromDialog: (index: number, response: unknown) => void;
    };
    dialog.answerFromDialog(0, response);
    walkway.closeDialog();
    const doors = (walkway.stations()[0]?.spots ?? []).flatMap((spot, index) =>
      spot.kind === 'door' ? [{ spot, index }] : [],
    );
    expect(doors.every(({ spot, index }) => !walkway.chestOpen(0, index, spot))).toBe(true);
    arrive();
    expect(doors.filter(({ spot, index }) => walkway.chestOpen(0, index, spot))).toHaveLength(1);
    next();
    arrive();
    expect(doors.filter(({ spot, index }) => walkway.chestOpen(0, index, spot))).toHaveLength(2);
    next();
    expect(walkway.busy()).toBe(false);
  });

  it('keeps a partially answered bridge incomplete instead of inventing a plank', () => {
    render(
      'MISSING_WORD',
      { text: '___ ___', gaps: [{ options: ['a', 'b'] }, { options: ['c', 'd'] }] },
      { selectedIndexes: [1, -1] },
    );
    walkway.closeDialog();
    arrive();
    next();
    arrive();
    next();
    expect(destinations).toHaveLength(2);
    expect(walkway.plankIn(0, 0)).toBe('b');
    expect(walkway.plankIn(0, 1)).toBeNull();
    expect(walkway.busy()).toBe(false);
  });

  it('finishes the ordered collection under reduced motion without leaving the scene busy', () => {
    render('ORDERING', { items: ['a', 'b', 'c'] }, { order: ['c', 'a', 'b'] });
    const walker = walkway as unknown as { autoWalkTo: (x: number, arrive: () => void) => void };
    vi.mocked(walker.autoWalkTo).mockRestore();
    const originalMatchMedia = window.matchMedia;
    window.matchMedia = (query: string): MediaQueryList =>
      ({ matches: query === '(prefers-reduced-motion: reduce)' }) as MediaQueryList;
    try {
      walkway.closeDialog();
      expect(walkway.collectedOf(0)).toEqual(['c']);
      next();
      expect(walkway.collectedOf(0)).toEqual(['c', 'a']);
      next();
      expect(walkway.collectedOf(0)).toEqual(['c', 'a', 'b']);
      next();
      expect(walkway.busy()).toBe(false);
      expect(walkway.carried()).toBeNull();
    } finally {
      window.matchMedia = originalMatchMedia;
    }
  });

  it('does not let a HUD jump cancel an object delivery and leave the scene stuck', () => {
    render(
      'MATCHING',
      { left: ['a', 'b'], right: ['x', 'y'] },
      { pairs: [{ left: 'a', right: 'x' }] },
    );
    fixture.componentRef.setInput('autopilot', true);
    // Turning the autopilot on starts its first walk once; here that start is not what is tested.
    fixture.detectChanges();
    arrivals = [];
    destinations = [];
    walkway.closeDialog();
    expect(walkway.canJump()).toBe(false);
    walkway.jumpTo(0);
    expect(destinations).toHaveLength(1);
    arrive();
    expect(walkway.carried()?.label).toBe('a');
    next();
    arrive();
    expect(walkway.occupant(0, 'x')).toBe('a');
  });

  it.each(examples)(
    'visits exactly the answered mechanics for $name and preserves the answer',
    example => {
      render(example.type, example.payload, example.response);
      walkway.closeDialog();
      for (let index = 0; index < example.stops; index++) {
        expect(walkway.busy()).toBe(true);
        arrive();
        next();
      }
      expect(destinations).toHaveLength(example.stops);
      expect(walkway.busy()).toBe(false);
      expect(walkway.carried()).toBeNull();
      expect(walkway.answers()[1]).toEqual(example.response);
      expect(emitted).not.toHaveBeenCalled();
      for (const [index, spot] of (walkway.stations()[0]?.spots ?? []).entries()) {
        if (spot.kind === 'door' && walkway.isChosen(spot, example.response)) {
          expect(walkway.chestOpen(0, index, spot)).toBe(true);
        }
      }
    },
  );
});
