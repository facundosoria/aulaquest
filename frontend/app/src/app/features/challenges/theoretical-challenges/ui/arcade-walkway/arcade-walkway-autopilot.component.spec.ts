import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { StudentQuestion } from '../../data-access/student-attempt.models';
import { ArcadeWalkwayComponent, SPEED, START_X } from './arcade-walkway.component';
import { SceneArt, sceneArt } from './arcade-scenes';
import { isChosen } from './walkway-stations';
import { levelAt } from './walkway-terrain';

/** A flat scene without extras: the tests are about the rules of the automatic walk. */
const FLAT_SCENE: SceneArt = {
  ...sceneArt('MEADOW'),
  door: null,
  props: undefined,
  terrain: undefined,
  finale: undefined,
  sign: { ...sceneArt('MEADOW').sign, art: undefined },
};

/** The longest a walk lasts, in seconds, as the component limits it: the first one is no different. */
const LEG_SECONDS = 4;
const FRAME_MS = 50;

describe('ArcadeWalkwayComponent with the autopilot', () => {
  const questions: StudentQuestion[] = [1, 2, 3].map(itemVersionId => ({
    itemVersionId,
    statement: `Pregunta ${itemVersionId}`,
    type: 'TRUE_FALSE',
    points: 0,
    payload: {},
  }));

  let fixture: ComponentFixture<ArcadeWalkwayComponent>;
  let walkway: ArcadeWalkwayComponent;
  let frames: Map<number, FrameRequestCallback>;
  let now: number;

  /** Replaces the animation frames with a queue that the test runs by hand. */
  const queueFrames = (): void => {
    frames = new Map<number, FrameRequestCallback>();
    let lastId = 0;
    vi.stubGlobal('requestAnimationFrame', (callback: FrameRequestCallback) => {
      lastId += 1;
      frames.set(lastId, callback);
      return lastId;
    });
    vi.stubGlobal('cancelAnimationFrame', (id: number) => frames.delete(id));
  };

  /** Runs frames of 50 ms until the condition holds; returns how many seconds it took. */
  const runUntil = (done: () => boolean, maxSeconds = 12): number => {
    let seconds = 0;
    while (!done() && seconds < maxSeconds) {
      const oldest = frames.keys().next();
      if (oldest.done) {
        // Nothing is moving: a timer (the stop at a chest) is what is left.
        vi.advanceTimersByTime(FRAME_MS);
      } else {
        const callback = frames.get(oldest.value);
        frames.delete(oldest.value);
        now += FRAME_MS;
        callback?.(now);
      }
      seconds += FRAME_MS / 1000;
    }
    fixture.detectChanges();
    return seconds;
  };

  const render = (
    navigation: 'FREE' | 'FORWARD_ONLY' = 'FREE',
    answers: Record<number, unknown> = {},
    asked: StudentQuestion[] = questions,
    scene: SceneArt = FLAT_SCENE,
  ): void => {
    fixture = TestBed.createComponent(ArcadeWalkwayComponent);
    fixture.componentRef.setInput('questions', asked);
    fixture.componentRef.setInput('answers', answers);
    fixture.componentRef.setInput('navigation', navigation);
    fixture.componentRef.setInput('sceneOverride', scene);
    fixture.componentRef.setInput('autopilot', true);
    fixture.detectChanges();
    walkway = fixture.componentInstance;
    // The walk starts after the first render, as the scene shows.
    fixture.detectChanges();
  };

  /**
   * Starts a fresh attempt and answers once the walk began, as a student does in the dialog. An
   * answer saved before the start is not opened again (O-6).
   */
  const answerAfterTheStart = (
    answers: Record<number, unknown>,
    asked: StudentQuestion[] = questions,
  ): void => {
    render('FREE', {}, asked);
    fixture.componentRef.setInput('answers', answers);
    fixture.detectChanges();
  };

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({ providers: [provideSpanishI18n({})] });
    now = performance.now();
    queueFrames();
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('walks to the first character at the pace of the other walks, not faster', () => {
    render();
    const distance = walkway.npcX(0) - walkway.talkDistance() - START_X;

    const seconds = runUntil(() => walkway.openIndex() === 0);

    expect(walkway.openIndex()).toBe(0);
    expect(walkway.playerX()).toBe(walkway.npcX(0) - walkway.talkDistance());
    expect(seconds).toBeLessThanOrEqual(LEG_SECONDS + 0.2);
    // The first walk used to be squeezed into 1,5 s: a far character made the player race.
    const pace = Math.max(SPEED, distance / LEG_SECONDS);
    expect(distance / seconds).toBeLessThanOrEqual(pace * 1.1);
  });

  it('shows no hint over the characters or chests: nobody presses a key to talk or to choose', () => {
    render();
    runUntil(() => walkway.openIndex() === 0);
    walkway.closeDialog();
    fixture.detectChanges();

    expect(walkway.promptLabel()).toBeNull();
    expect((fixture.nativeElement as HTMLElement).querySelector('.prompt')).toBeNull();
  });

  it('goes on to the next character, within the walk limit, when the dialog is closed', () => {
    render();
    runUntil(() => walkway.openIndex() === 0);

    walkway.closeDialog();
    const seconds = runUntil(() => walkway.openIndex() === 1);

    expect(walkway.openIndex()).toBe(1);
    expect(seconds).toBeLessThanOrEqual(LEG_SECONDS + 0.2);
  });

  it('goes to the door after the last character and asks whether to submit', () => {
    render();
    for (const index of [0, 1, 2]) {
      runUntil(() => walkway.openIndex() === index);
      walkway.closeDialog();
    }

    runUntil(() => walkway.confirmingExit());

    expect(walkway.confirmingExit()).toBe(true);
    expect(walkway.playerX()).toBe(walkway.doorX());
  });

  it('O-6: back in an attempt half answered, walks to the first question still unanswered', () => {
    render('FREE', { 1: { value: true }, 2: { value: false } });

    runUntil(() => walkway.openIndex() !== null);

    expect(walkway.openIndex()).toBe(2);
  });

  it('O-6: with every question answered before, walks straight to the door', () => {
    render('FREE', { 1: { value: true }, 2: { value: true }, 3: { value: true } });

    runUntil(() => walkway.confirmingExit());

    expect(walkway.confirmingExit()).toBe(true);
    expect(walkway.openIndex()).toBeNull();
  });

  it('O-8: «Entregar» with no answer warns like «Omitir» on a forward-only walkway', () => {
    render('FORWARD_ONLY');
    runUntil(() => walkway.openIndex() === 0);

    walkway.runDialogAction('deliver');

    expect(walkway.skipWarning()).toBe(0);
    expect(walkway.openIndex()).toBe(0);

    walkway.runDialogAction('deliver');

    expect(walkway.skipWarning()).toBeNull();
    expect(walkway.openIndex()).toBeNull();
  });

  it('O-8: «Entregar» with an answer delivers it, with no warning', () => {
    render('FORWARD_ONLY');
    runUntil(() => walkway.openIndex() === 0);
    fixture.componentRef.setInput('answers', { 1: { value: true } });
    fixture.detectChanges();

    walkway.runDialogAction('deliver');

    expect(walkway.skipWarning()).toBeNull();
    expect(walkway.openIndex()).toBeNull();
  });

  it('ignores the arrows and E: the student does not move the player', () => {
    render();
    const walking = frames.size;

    // The autopilot walks to the right; the left arrow would turn the player around.
    walkway.onKeyDown(new KeyboardEvent('keydown', { key: 'ArrowLeft', cancelable: true }));
    walkway.onKeyDown(new KeyboardEvent('keydown', { key: 'e', cancelable: true }));

    expect(walkway.direction()).not.toBe(-1);
    expect(frames.size).toBe(walking);
    expect(walkway.openIndex()).toBeNull();
  });

  it('does not start when the scene is not interactive', () => {
    fixture = TestBed.createComponent(ArcadeWalkwayComponent);
    fixture.componentRef.setInput('questions', questions);
    fixture.componentRef.setInput('sceneOverride', FLAT_SCENE);
    fixture.componentRef.setInput('autopilot', true);
    fixture.componentRef.setInput('interactive', false);
    fixture.detectChanges();
    fixture.detectChanges();

    expect(frames.size).toBe(0);
    expect(fixture.componentInstance.playerX()).toBe(START_X);
  });

  describe('showing the answer', () => {
    it('stops at the chest the student chose before going to the next character', () => {
      render('FREE');
      fixture.componentRef.setInput('answers', { 1: { value: true } });
      fixture.detectChanges();
      const chosen = (walkway.stations()[0]?.spots ?? []).findIndex(
        spot => spot.kind === 'door' && isChosen(spot, { value: true }),
      );
      const chestX = walkway.spotX(0, chosen);
      runUntil(() => walkway.openIndex() === 0);

      walkway.closeDialog();
      runUntil(() => walkway.playerX() === chestX);

      expect(chosen).toBeGreaterThanOrEqual(0);
      expect(walkway.playerX()).toBe(chestX);
      expect(walkway.openIndex()).toBeNull();

      runUntil(() => walkway.openIndex() === 1);
      expect(walkway.openIndex()).toBe(1);
    });

    it('keeps the chest closed while the option changes in the dialog and opens it when the player arrives', () => {
      render();
      runUntil(() => walkway.openIndex() === 0);
      const answered = { value: true };
      const chest = (walkway.stations()[0]?.spots ?? []).findIndex(
        spot => spot.kind === 'door' && isChosen(spot, answered),
      );
      const door = walkway.stations()[0]?.spots[chest];
      const open = (): boolean => door?.kind === 'door' && walkway.chestOpen(0, chest, door);

      (walkway as unknown as { answerFromDialog(i: number, r: unknown): void }).answerFromDialog(
        0,
        answered,
      );
      fixture.componentRef.setInput('answers', { 1: answered });
      fixture.detectChanges();
      expect(chest).toBeGreaterThanOrEqual(0);
      expect(open()).toBe(false);

      walkway.closeDialog();
      expect(open()).toBe(false);
      runUntil(() => walkway.playerX() === walkway.spotX(0, chest));

      expect(open()).toBe(true);
    });

    it('walks to the chest at the pace of the other walks, not squeezed into a short time', () => {
      const four: StudentQuestion[] = [
        {
          itemVersionId: 1,
          statement: 'Pregunta 1',
          type: 'MULTIPLE_CHOICE',
          points: 0,
          payload: { options: ['a', 'b', 'c', 'd'] },
        },
      ];
      render('FREE', {}, four);
      const doors = (walkway.stations()[0]?.spots ?? []).flatMap((spot, k) =>
        spot.kind === 'door' ? [{ spot, k }] : [],
      );
      const last = doors[doors.length - 1];
      const picked = last.spot.options?.[3].response;
      const chestX = walkway.spotX(0, last.k);
      runUntil(() => walkway.openIndex() === 0);
      // The student picked the D in the dialog.
      fixture.componentRef.setInput('answers', { 1: picked });
      fixture.detectChanges();
      const distance = Math.abs(chestX - walkway.playerX());

      walkway.closeDialog();
      const seconds = runUntil(() => walkway.playerX() === chestX);

      expect(doors.length).toBe(1);
      // The walk to the chest used to be squeezed into 1,2 s: the player raced to a far chest.
      expect(distance).toBeGreaterThan(0);
      expect(distance / seconds).toBeLessThanOrEqual(Math.max(SPEED, distance / LEG_SECONDS) * 1.1);
    });

    it('goes straight on when the question has no answer to show', () => {
      render();
      runUntil(() => walkway.openIndex() === 0);

      walkway.closeDialog();
      runUntil(() => walkway.openIndex() === 1);

      expect(walkway.openIndex()).toBe(1);
    });
  });

  describe('the delivery', () => {
    const reachTheDoor = (): void => {
      for (let step = 0; step < 4 && !walkway.confirmingExit(); step++) {
        runUntil(() => walkway.openIndex() !== null || walkway.confirmingExit());
        if (walkway.openIndex() !== null) walkway.closeDialog();
      }
      runUntil(() => walkway.confirmingExit());
    };

    it('warns that nothing was answered when the student reaches the door with no answers', () => {
      render('FREE');
      reachTheDoor();
      fixture.detectChanges();

      const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
      expect(walkway.pendingCount()).toBe(3);
      expect(text).toContain('No respondiste ninguna pregunta.');
    });

    it('goes back to the first question left without an answer when the student keeps playing', () => {
      render('FREE', { 1: { value: true } });
      reachTheDoor();

      walkway.cancelExit();
      runUntil(() => walkway.openIndex() !== null);

      expect(walkway.confirmingExit()).toBe(false);
      expect(walkway.openIndex()).toBe(1);
    });

    it('walks back to the last question after "Seguir jugando" when nothing is left, and opens its dialog by itself', () => {
      render('FREE', { 1: { value: true }, 2: { value: true }, 3: { value: true } });
      reachTheDoor();
      const station = (
        walkway as unknown as { questionStandX(index: number, side: -1 | 1): number }
      ).questionStandX(2, -1);

      walkway.cancelExit();
      runUntil(() => walkway.openIndex() !== null);

      // The student presses nothing: the player arrived and the dialog is already open.
      expect(walkway.playerX()).toBe(station);
      expect(walkway.openIndex()).toBe(2);
      // It walked back from the door, towards the start, but talks looking at the character.
      expect(walkway.facingLeft()).toBe(false);
      expect(walkway.confirmingExit()).toBe(false);
      expect(walkway.standingAtLast()).toBe(false);
      expect(walkway.waitingAtDoor()).toBe(false);
    });

    it('with a single question, "Seguir jugando" takes the player back to it and opens the dialog', () => {
      render('FREE', { 1: { value: true } }, questions.slice(0, 1));
      reachTheDoor();

      walkway.cancelExit();
      runUntil(() => walkway.openIndex() !== null);

      expect(walkway.openIndex()).toBe(0);
      expect(walkway.confirmingExit()).toBe(false);
    });

    it('goes through the door, then the result may show once the scene is closed', () => {
      render('FREE', { 1: { value: true }, 2: { value: true }, 3: { value: true } });
      const submitted = vi.fn();
      walkway.exit.subscribe(submitted);
      reachTheDoor();

      walkway.confirmExit();
      expect(submitted).toHaveBeenCalledTimes(1);
      expect(walkway.closing()).toBe(true);

      runUntil(() => !walkway.closing(), 6);

      expect(walkway.closing()).toBe(false);
      expect(walkway.playerX()).toBeGreaterThan(walkway.doorX());
    });
  });

  describe('the delivery to a mailbox', () => {
    const MAILBOX_SCENE: SceneArt = { ...FLAT_SCENE, finale: sceneArt('MEADOW').finale };

    it('posts the envelope and lights the slot while the player stays, then lets the result show', () => {
      render(
        'FREE',
        { 1: { value: true }, 2: { value: true }, 3: { value: true } },
        questions,
        MAILBOX_SCENE,
      );
      // Every question was answered before: the player walks straight to the mailbox.
      runUntil(() => walkway.confirmingExit());
      const doorX = walkway.doorX();
      const playerX = walkway.playerX();

      walkway.confirmExit();

      // The envelope is on its way: the slot is still dark and the player has not moved.
      expect(walkway.closing()).toBe(true);
      expect(walkway.posting()).toBe(true);
      expect(walkway.finaleLit()).toBe(false);

      runUntil(() => !walkway.closing(), 6);

      expect(walkway.posting()).toBe(false);
      expect(walkway.finaleLit()).toBe(true);
      expect(walkway.playerX()).toBe(playerX);
      expect(walkway.playerX()).toBeLessThanOrEqual(doorX);
    });
  });

  describe('going back to a question', () => {
    it('walks to any question from the chips of a free walkway', () => {
      render('FREE');
      runUntil(() => walkway.openIndex() === 0);

      expect(walkway.canJump()).toBe(true);
      walkway.jumpTo(2);
      runUntil(() => walkway.openIndex() === 2);

      expect(walkway.openIndex()).toBe(2);
    });

    it('goes straight to the question from the HUD, with no walk across the plateau in between', () => {
      const hilly = [1, 2, 3, 4, 5].map(itemVersionId => ({
        itemVersionId,
        statement: `Pregunta ${itemVersionId}`,
        type: 'TRUE_FALSE' as const,
        points: 0,
        payload: {},
      }));
      fixture = TestBed.createComponent(ArcadeWalkwayComponent);
      fixture.componentRef.setInput('questions', hilly);
      fixture.componentRef.setInput('answers', {});
      fixture.componentRef.setInput('navigation', 'FREE');
      fixture.componentRef.setInput('sceneOverride', {
        ...FLAT_SCENE,
        terrain: sceneArt('PIRATE_ISLAND').terrain,
      });
      fixture.componentRef.setInput('autopilot', true);
      fixture.detectChanges();
      walkway = fixture.componentInstance;
      fixture.detectChanges();
      runUntil(() => walkway.openIndex() === 0);
      expect(levelAt(walkway.terrain(), walkway.npcX(0))).toBe(
        levelAt(walkway.terrain(), walkway.npcX(4)),
      );

      walkway.jumpTo(4);
      fixture.detectChanges();

      // The HUD number is a direct shortcut: it places the player at the question and opens it,
      // whatever ladders or platforms lie between, so no walk has to cross them.
      expect(walkway.openIndex()).toBe(4);
    });

    it('does not let the student go back in a forward-only walkway', () => {
      render('FORWARD_ONLY');
      runUntil(() => walkway.openIndex() === 0);

      expect(walkway.canJump()).toBe(false);
      walkway.jumpTo(2);
      fixture.detectChanges();

      expect(walkway.openIndex()).toBe(0);
    });

    it('marks the answered questions and the one the player is at', () => {
      answerAfterTheStart({ 1: { value: true } });
      runUntil(() => walkway.openIndex() === 0);

      expect(walkway.questionChips().map(chip => [chip.answered, chip.current])).toEqual([
        [true, true],
        [false, false],
        [false, false],
      ]);
    });
  });

  describe('showing an ordering and a matching', () => {
    const ordering: StudentQuestion = {
      itemVersionId: 5,
      statement: 'Ordená los pasos',
      type: 'ORDERING',
      points: 0,
      payload: { items: ['push', 'add', 'commit', 'editar'] },
    };
    const matching: StudentQuestion = {
      itemVersionId: 6,
      statement: 'Uní cada cláusula',
      type: 'MATCHING',
      points: 0,
      payload: { left: ['WHERE', 'GROUP BY'], right: ['Filtra', 'Agrupa', 'Ordena'] },
    };

    it('visits the scrolls in the order the student gave', () => {
      answerAfterTheStart({ 5: { order: ['add', 'push', 'commit', 'editar'] } }, [ordering]);
      const spots = walkway.stations()[0]?.spots ?? [];
      const x = (item: string): number =>
        walkway.spotX(
          0,
          spots.findIndex(spot => spot.kind === 'scroll' && spot.item === item),
        );
      runUntil(() => walkway.openIndex() === 0);

      walkway.closeDialog();

      for (const item of ['add', 'push', 'commit', 'editar']) {
        runUntil(() => walkway.playerX() === x(item));
        expect(walkway.playerX()).toBe(x(item));
      }
    });

    it('takes each object to the pedestal the student put it on', () => {
      answerAfterTheStart({ 6: { pairs: [{ left: 'GROUP BY', right: 'Agrupa' }] } }, [matching]);
      const spots = walkway.stations()[0]?.spots ?? [];
      const objectX = walkway.spotX(
        0,
        spots.findIndex(spot => spot.kind === 'item' && spot.left === 'GROUP BY'),
      );
      const pedestalX = walkway.spotX(
        0,
        spots.findIndex(spot => spot.kind === 'pedestal' && spot.right === 'Agrupa'),
      );
      runUntil(() => walkway.openIndex() === 0);

      walkway.closeDialog();
      runUntil(() => walkway.playerX() === objectX);
      expect(walkway.playerX()).toBe(objectX);

      runUntil(() => walkway.playerX() === pedestalX);
      expect(walkway.playerX()).toBe(pedestalX);
    });
  });

  describe('showing an answer typed on a machine', () => {
    const cloze: StudentQuestion = {
      itemVersionId: 7,
      statement: 'Completá',
      type: 'CLOZE',
      points: 0,
      payload: {
        text: 'Java es ___ y vale ___',
        blanks: [
          { type: 'SHORT_ANSWER', payload: {} },
          { type: 'NUMERIC', payload: {} },
        ],
      },
    };
    const wholeMachine: StudentQuestion = {
      itemVersionId: 8,
      statement: '¿Cuánto es 2 + 2?',
      type: 'NUMERIC',
      points: 0,
      payload: {},
    };

    it('keeps a partially answered CLOZE open without replaying individual machines', () => {
      render('FREE', { 7: { blanks: [{ index: 1, response: { value: 4 } }] } }, [cloze]);
      expect(walkway.stations()[0]?.spots).toEqual([]);
      expect(walkway.isAnswered(7)).toBe(false);
      runUntil(() => walkway.openIndex() === 0);
      walkway.closeDialog();
      expect(walkway.isAnswered(7)).toBe(false);
    });

    it('goes straight on from a question that is answered by a machine of its own', () => {
      answerAfterTheStart({ 8: { value: 4 } }, [wholeMachine, cloze]);
      runUntil(() => walkway.openIndex() === 0);

      walkway.closeDialog();
      runUntil(() => walkway.openIndex() === 1);

      expect(walkway.openIndex()).toBe(1);
    });
  });

  describe('on a walkway with heights', () => {
    it('climbs the ladder rung by rung, at the pace of the climb, and not in one step', () => {
      fixture = TestBed.createComponent(ArcadeWalkwayComponent);
      fixture.componentRef.setInput('questions', questions);
      fixture.componentRef.setInput('sceneOverride', sceneArt('PIRATE_ISLAND'));
      fixture.componentRef.setInput('autopilot', true);
      fixture.detectChanges();
      fixture.detectChanges();
      walkway = fixture.componentInstance;
      const levels = new Set<number>();
      let climbed = false;
      // The second character stands on a higher floor than the first.
      runUntil(() => walkway.openIndex() === 0, 30);
      walkway.closeDialog();

      runUntil(() => {
        climbed ||= walkway.playerMode() === 'climb';
        if (walkway.playerMode() === 'climb') {
          levels.add(Math.round(walkway.playerLevel() * 10));
        }
        return walkway.openIndex() === 1;
      }, 30);

      expect(walkway.openIndex()).toBe(1);
      expect(climbed).toBe(true);
      expect(levels.size).toBeGreaterThan(3);
      expect(walkway.playerLevel()).toBe(levelAt(walkway.terrain(), walkway.playerX()));
    });
  });
});
