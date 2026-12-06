import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import {
  AttemptSettlementDetails,
  AttemptSettlementStep,
} from '../../data-access/attempt-settlement.service';
import { RoadmapWorld, ROADMAP_WORLDS } from '../../data-access/roadmap-world';
import { StudentQuestion } from '../../data-access/student-attempt.models';
import { StudentPet } from '../../data-access/student-pet';
import { STUDENT_PET_IDS } from '../../../../../core/roadmap/student-pet.contract';
import { MechanicSound } from '../../../../../core/services/mechanic-sound';
import { PET_ART, petArt } from './pet-art';
import { QuestionOutcome } from './question-outcome';
import { ARCADE_SCENES, SceneArt, sceneArt } from './arcade-scenes';
import {
  ArcadeWalkwayComponent,
  MACHINE_CLOSE_MS,
  SPOT_GAP,
  NPC_SPACING,
  NPC_SPACING_SHARE,
  SPEED,
  START_X,
  TALK_RANGE,
  WalkwayNavigation,
} from './arcade-walkway.component';
import { levelAt } from './walkway-terrain';

/**
 * A flat scene with a drawn door and no art of its own on the mechanics: the walkway the
 * tests play on. It is the meadow without the extras, so a world can change its art
 * without breaking tests that are about the rules of the walkway.
 */
const FLAT_SCENE: SceneArt = {
  ...sceneArt('MEADOW'),
  door: null,
  props: undefined,
  terrain: undefined,
  finale: undefined,
  sign: { ...sceneArt('MEADOW').sign, art: undefined },
};

beforeEach(() => {
  TestBed.configureTestingModule({
    providers: [
      provideSpanishI18n({
        'theoretical.attempt.walkway.outcomeLabel': 'Pregunta {{ number }}: {{ outcome }}',
        'theoretical.attempt.review.outcome.partial': 'parcial',
      }),
    ],
  });
});

describe('ArcadeWalkwayComponent', () => {
  // Multiple answers have no station (an open answer has its lectern): these tests walk the dialog path.
  const questions: StudentQuestion[] = [7, 8, 9].map(itemVersionId => ({
    itemVersionId,
    statement: `Pregunta ${itemVersionId}`,
    type: 'MULTIPLE_CHOICE',
    points: 0,
    payload: { multipleAnswers: true, options: ['a', 'b'] },
  }));

  let fixture: ComponentFixture<ArcadeWalkwayComponent>;
  let walkway: ArcadeWalkwayComponent;

  const render = (
    navigation: WalkwayNavigation = 'FREE',
    answers: Record<number, unknown> = {},
    world: RoadmapWorld | null = null,
  ): HTMLElement => {
    fixture = TestBed.createComponent(ArcadeWalkwayComponent);
    fixture.componentRef.setInput('questions', questions);
    fixture.componentRef.setInput('answers', answers);
    fixture.componentRef.setInput('navigation', navigation);
    fixture.componentRef.setInput('world', world);
    fixture.componentRef.setInput('sceneOverride', world === null ? FLAT_SCENE : null);
    fixture.detectChanges();
    walkway = fixture.componentInstance;
    return fixture.nativeElement as HTMLElement;
  };

  const key = (name: string, type: 'keydown' | 'keyup' = 'keydown'): KeyboardEvent =>
    new KeyboardEvent(type, { key: name, cancelable: true });

  /** Puts the player in front of a character, as if they had walked there. */
  const standAt = (index: number): void => {
    walkway.playerX.set(walkway.npcX(index) - TALK_RANGE / 2);
    fixture.detectChanges();
  };

  for (const world of ['MEADOW', 'SPACE'] as const) {
    it(`uses ${world} modular artwork for questions, delivery and results without changing other worlds`, () => {
      const theme = world === 'MEADOW' ? 'meadow' : 'space';
      const host = render('FREE', {}, world);
      fixture.componentRef.setInput('interactive', false);
      fixture.componentRef.setInput('autopilot', true);
      walkway.openIndex.set(0);
      fixture.detectChanges();
      expect(
        host.querySelector(`.question-dialog.${theme}-panel app-arcade-${theme}-frame`),
      ).not.toBeNull();
      expect(host.querySelector('.dialog-ribbon')?.textContent).toContain('Pregunta');
      expect(host.querySelector('app-arcade-pirate-frame')).toBeNull();
      const code = Array.from({ length: 15 }, (_, index) => `const value${index} = ${index};`).join(
        '\n',
      );
      fixture.componentRef.setInput('questions', [
        {
          ...questions[0],
          statement: `Read the full program.\n\n\`\`\`typescript\n${code}\n\`\`\``,
          payload: {
            multipleAnswers: true,
            options: ['A long explanation. '.repeat(30), 'Another explanation. '.repeat(30)],
          },
        },
        ...questions.slice(1),
      ]);
      fixture.detectChanges();
      expect(host.querySelector('.question-dialog.wide')).not.toBeNull();
      expect(host.querySelector('.dialog-scroll')?.textContent).toContain('value14');
      expect(host.querySelector('.dialog-scroll .dialog-actions')).toBeNull();
      expect(host.querySelector('.question-dialog > .dialog-actions button')).not.toBeNull();
      walkway.closeDialog();
      walkway.confirmingExit.set(true);
      fixture.detectChanges();
      expect(
        host.querySelector(`[arcadeDeliverySign].${theme}-panel app-arcade-${theme}-frame`),
      ).not.toBeNull();
      walkway.confirmingExit.set(false);
      walkway.tourDone.set(true);
      fixture.detectChanges();
      expect(
        host.querySelector(`[arcadeFinishSign].${theme}-panel app-arcade-${theme}-frame`),
      ).not.toBeNull();
      fixture.componentRef.setInput('world', 'SNOW');
      fixture.detectChanges();
      expect(host.querySelector(`app-arcade-${theme}-frame`)).toBeNull();
    });
  }

  it('closes an unanswered question when the attempt is submitted and still allows review', () => {
    const host = render('FREE', {}, 'PIRATE_ISLAND');
    const answer = vi.fn();
    walkway.answer.subscribe(answer);
    walkway.openIndex.set(0);
    fixture.detectChanges();
    expect(host.querySelector('.question-dialog')).not.toBeNull();

    fixture.componentRef.setInput('submitted', true);
    fixture.detectChanges();
    expect(host.querySelector('.question-dialog')).toBeNull();
    expect(walkway.openIndex()).toBeNull();
    expect(answer).not.toHaveBeenCalled();

    walkway.reviewIndex.set(0);
    fixture.detectChanges();
    expect(host.querySelector('.question-dialog.review')).not.toBeNull();
  });

  it('compacts short Japan questions and keeps long questions in the complete reading panel', () => {
    const host = render('FREE', {}, 'JAPAN');
    fixture.componentRef.setInput('interactive', false);
    fixture.componentRef.setInput('autopilot', true);
    walkway.openIndex.set(0);
    fixture.detectChanges();

    expect(host.querySelector('.question-dialog.japan-compact')).not.toBeNull();
    expect(host.querySelectorAll('.japan-compact-header').length).toBe(1);
    expect(host.querySelector('.dialog-portrait')).not.toBeNull();
    expect(host.querySelector('.dialog-scroll .dialog-actions')).toBeNull();

    fixture.componentRef.setInput('questions', [
      { ...questions[0], statement: 'Read the complete explanation. '.repeat(100) },
      ...questions.slice(1),
    ]);
    fixture.detectChanges();
    expect(host.querySelector('.question-dialog.wide')).not.toBeNull();
    expect(host.querySelector('.japan-compact-header')).toBeNull();
    expect(host.querySelector('.question-dialog > .dialog-actions button')).not.toBeNull();

    fixture.componentRef.setInput('world', 'DESERT');
    fixture.detectChanges();
    expect(host.querySelector('.japan-compact')).toBeNull();
  });

  it('uses one grass surface with soil fill in Japan while retaining its platform and ladder layout', () => {
    const japan = sceneArt('JAPAN');
    const pirate = sceneArt('PIRATE_ISLAND');
    expect(japan.floor).toBe(pirate.floor);
    expect(japan.layers.at(-1)?.image).toBe(pirate.layers.at(-1)?.image);
    expect(japan.terrain?.platformFill).toBe(pirate.terrain?.platformFill);
    expect(japan.terrain?.platformTop).toBe(pirate.terrain?.platformTop);
    expect(japan.terrain?.pattern).toEqual([0, 1, 2, 1, 0]);
    expect(japan.terrain?.levelStep).toBe(17.8);
    expect(japan.terrain?.ladder).toContain('/japan/');
  });

  it('uses the original cyberpunk ground texture on elevated platforms', () => {
    const host = render('FREE', {}, 'CYBERPUNK');
    const platform = host.querySelector<HTMLElement>('.platform.cyberpunk-platform');
    expect(platform).not.toBeNull();
    expect(platform?.style.backgroundImage).toContain('cyberpunk/props/ground-body.svg');
    expect(platform?.style.backgroundImage).not.toContain('platform-left.png');
    expect(platform?.querySelector<HTMLElement>('.platform-top')?.style.backgroundImage).toContain(
      'cyberpunk/props/ground-surface.svg',
    );
  });

  it('jumps directly from a ladder to the selected HUD question without another automatic walk', () => {
    render('FREE', {}, 'PIRATE_ISLAND');
    walkway.measure(1000, 600);
    fixture.componentRef.setInput('autopilot', true);
    const ladder = walkway.terrain().ladders[0];
    walkway.playerX.set(ladder.x);
    walkway.playerLevel.set((ladder.low + ladder.high) / 2);
    walkway.playerMode.set('climb');
    walkway.playerLadder.set(0);
    const walker = walkway as unknown as { autoWalkTo: (x: number, arrive: () => void) => void };
    const walk = vi.spyOn(walker, 'autoWalkTo').mockImplementation(() => undefined);
    walkway.jumpTo(2);
    expect(walk).not.toHaveBeenCalled();
    expect(walkway.playerMode()).toBe('walk');
    expect(walkway.grounded()).toBe(true);
    expect(walkway.openIndex()).toBe(2);
    expect(Math.abs(walkway.playerX() - walkway.npcX(2))).toBeLessThanOrEqual(walkway.talkReach());
    walkway.jumpTo(0);
    expect(walkway.openIndex()).toBe(0);
    expect(walkway.grounded()).toBe(true);
    expect(walkway.playerMode()).toBe('walk');
  });

  it('keeps the speed and the question chips under an open question, to move fast between them', () => {
    const host = render('FREE', {}, 'PIRATE_ISLAND');
    walkway.measure(1000, 600);
    fixture.componentRef.setInput('autopilot', true);
    vi.spyOn(
      walkway as unknown as { autoWalkTo: (x: number, arrive: () => void) => void },
      'autoWalkTo',
    ).mockImplementation(() => undefined);

    walkway.jumpTo(1);
    fixture.detectChanges();

    expect(walkway.openIndex()).toBe(1);
    const hud = host.querySelector('.hud');
    expect(hud).not.toBeNull();
    expect(hud?.textContent).toContain(walkway.speedLabel());
    expect(walkway.questionChips().find(chip => chip.current)?.number).toBe(2);
  });

  it('shows an actionable empty-submission sign after delivery without waiting for outcomes', () => {
    const host = render('FREE', {}, 'PIRATE_ISLAND');
    const leave = vi.fn();
    walkway.leave.subscribe(leave);
    walkway.confirmExit();
    fixture.componentRef.setInput('submitted', true);
    fixture.componentRef.setInput('delivery', 'sent');
    fixture.componentRef.setInput('outcomes', null);
    fixture.detectChanges();
    fixture.detectChanges();
    walkway.finishSpecialFinale();
    fixture.detectChanges();
    expect(host.querySelector('.finish-sign')).toBeNull();
    fixture.componentRef.setInput('delivery', 'idle');
    fixture.detectChanges();
    fixture.detectChanges();
    expect(host.querySelector('.finish-title')?.textContent).toContain(
      'No respondiste ninguna pregunta',
    );
    const detail = host.querySelector<HTMLButtonElement>('.finish-detail')!;
    expect(detail.textContent).toContain('Ver resultado');
    detail.click();
    expect(walkway.reviewIndex()).toBe(0);
    expect(walkway.reviewView()?.status).toBe('No respondiste esta pregunta.');
    walkway.closeReview();
    fixture.detectChanges();
    host.querySelector<HTMLButtonElement>('.finish-back')!.click();
    expect(leave).toHaveBeenCalledTimes(1);
  });

  it('keeps bridge geometry and prop labels independent of answer length', () => {
    const host = render();
    const missing = (label: string): StudentQuestion => ({
      itemVersionId: 9901,
      statement: 'Complete ___',
      type: 'MISSING_WORD',
      points: 10,
      payload: { text: 'Complete ___', gaps: [{ options: [label, 'other'] }] },
    });
    fixture.componentRef.setInput('questions', [missing('short')]);
    fixture.detectChanges();
    const exit = walkway.doorX();
    fixture.componentRef.setInput('questions', [missing('very long answer '.repeat(100))]);
    fixture.detectChanges();
    expect(walkway.doorX()).toBe(exit);
    expect(Array.from(host.querySelectorAll('.plank-word')).map(node => node.textContent)).toEqual([
      'A',
      'B',
    ]);
  });

  it('resumes autopilot at the unanswered question selected in classic mode', () => {
    fixture = TestBed.createComponent(ArcadeWalkwayComponent);
    fixture.componentRef.setInput('questions', questions);
    fixture.componentRef.setInput('answers', { 7: { selectedIndexes: [0] } });
    fixture.componentRef.setInput('sceneOverride', FLAT_SCENE);
    fixture.componentRef.setInput('startIndex', 1);
    fixture.componentRef.setInput('autopilot', true);
    const go = vi
      .spyOn(fixture.componentInstance, 'goToQuestion')
      .mockImplementation(() => undefined);
    fixture.detectChanges();
    TestBed.tick();
    expect(go).toHaveBeenCalledWith(1);
  });

  it('continues to the exit after delivering the last question even when earlier ones are pending', () => {
    render('FREE', { 9: { selectedIndexes: [0] } });
    const walker = walkway as unknown as {
      enactAnswer: (index: number, then: () => void) => void;
      autoWalkTo: (x: number, arrive: () => void) => void;
    };
    vi.spyOn(walker, 'enactAnswer').mockImplementation((_index, then) => then());
    const walk = vi.spyOn(walker, 'autoWalkTo').mockImplementation((_x, arrive) => arrive());
    fixture.componentRef.setInput('autopilot', true);
    fixture.detectChanges();
    TestBed.tick();
    walkway.playerX.set(walkway.npcX(2) - walkway.talkDistance());
    walkway.openIndex.set(2);
    fixture.detectChanges();
    walk.mockClear();
    walkway.closeDialog();
    expect(walk.mock.calls.at(-1)?.[0]).toBe(walkway.doorX());
    expect(walkway.confirmingExit()).toBe(true);
    expect(walkway.pendingCount()).toBe(2);
  });

  it('places one character per question and the door after the last one', () => {
    const host = render();

    expect(host.querySelectorAll('.npc').length).toBe(3);
    expect(walkway.npcX(0)).toBe(START_X + NPC_SPACING);
    expect(walkway.doorX()).toBe(walkway.npcX(3));
    expect(walkway.playerX()).toBe(START_X);
  });

  it('spreads the characters with the width of the screen, never closer than the minimum', () => {
    render();

    walkway.measure(400);
    expect(walkway.spacing()).toBe(NPC_SPACING);

    walkway.measure(2000);
    expect(walkway.spacing()).toBe(2000 * NPC_SPACING_SHARE);
    expect(walkway.npcX(1)).toBe(START_X + 2 * 2000 * NPC_SPACING_SHARE);
  });

  it('keeps the player in front of the same character when the screen is resized', () => {
    render();
    walkway.measure(700);
    standAt(1);

    walkway.measure(2000);
    fixture.detectChanges();

    expect(walkway.nearby()).toBe(1);
  });

  it('walks while the arrow is held and stops when it is released', () => {
    render();

    walkway.onKeyDown(key('ArrowRight'));
    walkway.advance(0.05);
    expect(walkway.playerX()).toBeGreaterThan(START_X);
    expect(walkway.facingLeft()).toBe(false);

    walkway.onKeyUp(key('ArrowRight', 'keyup'));
    const stopped = walkway.playerX();
    walkway.advance(0.05);
    expect(walkway.playerX()).toBe(stopped);
  });

  it('jogs: crosses the space between two characters in less than two seconds', () => {
    render();
    walkway.measure(1600);

    expect(walkway.spacing() / SPEED).toBeLessThan(2.5);
    expect(SPEED).toBeGreaterThanOrEqual(400);
  });

  it('never walks out of the start of the walkway', () => {
    render();

    walkway.onKeyDown(key('a'));
    walkway.advance(1);

    expect(walkway.playerX()).toBe(START_X);
    expect(walkway.facingLeft()).toBe(true);
  });

  it('opens the dialog with the question when talking next to a character', () => {
    const host = render();
    standAt(1);

    expect(walkway.promptLabel()).toBe('Hablar (E)');
    walkway.onKeyDown(key('e'));
    fixture.detectChanges();

    expect(walkway.openIndex()).toBe(1);
    expect(host.querySelector('section.dialog')?.textContent).toContain('Pregunta 8');
  });

  it('passes the answer up and counts the character as talked to when closing', () => {
    render();
    const answered = vi.fn();
    walkway.answer.subscribe(answered);
    standAt(0);
    walkway.interact();
    fixture.detectChanges();

    fixture.debugElement
      .query(el => el.name === 'app-theory-question-answer')
      .triggerEventHandler('responseChange', { value: true });
    walkway.onKeyDown(key('Escape'));

    expect(answered).toHaveBeenCalledWith({ itemVersionId: 7, response: { value: true } });
    expect(walkway.openIndex()).toBeNull();
    expect(walkway.visited().has(0)).toBe(true);
  });

  it('ignores the walking keys while the dialog is open, so the question gets them', () => {
    render();
    standAt(0);
    walkway.interact();

    walkway.onKeyDown(key('d'));

    expect(walkway.direction()).toBe(0);
  });

  it('jumps to the next character still to talk to, and then to the door', () => {
    render();

    walkway.goToNext();
    expect(walkway.openIndex()).toBe(0);
    walkway.closeDialog();
    walkway.goToNext();
    expect(walkway.openIndex()).toBe(1);
    walkway.closeDialog();
    walkway.goToNext();
    walkway.closeDialog();

    expect(walkway.nextLabel()).toBe('Ir a la salida');
    walkway.goToNext();
    expect(walkway.nearby()).toBe('door');
  });

  it('stands beside and faces a character reached from the left', () => {
    render();
    walkway.goToNext();

    // Side by side: the sprites apart, whatever the size of the scene, and still within reach.
    const distance = walkway.npcX(0) - walkway.playerX();
    expect(distance).toBeCloseTo(walkway.talkDistance());
    expect(distance).toBeGreaterThan(TALK_RANGE / 2);
    expect(distance).toBeLessThanOrEqual(walkway.talkReach());
    expect(walkway.facingLeft()).toBe(false);
    expect(walkway.nearby()).toBe(0);
  });

  it('keeps the arrival side and faces left when returning in FREE mode', () => {
    render();
    walkway.visited.set(new Set([1, 2]));
    walkway.playerX.set(walkway.npcX(0) + TALK_RANGE * 2);
    walkway.goToNext();

    const distance = walkway.playerX() - walkway.npcX(0);
    expect(distance).toBeCloseTo(walkway.talkDistance());
    expect(distance).toBeGreaterThan(TALK_RANGE / 2);
    expect(distance).toBeLessThanOrEqual(walkway.talkReach());
    expect(walkway.facingLeft()).toBe(true);
    expect(walkway.nearby()).toBe(0);
  });

  it('does not jump back to a previous character in FORWARD_ONLY mode', () => {
    render('FORWARD_ONLY');
    walkway.playerX.set(walkway.npcX(2) + TALK_RANGE);
    walkway.goToNext();

    expect(walkway.openIndex()).toBeNull();
    expect(walkway.nearby()).toBe('door');
  });

  describe('at the door', () => {
    const atDoor = (answers: Record<number, unknown> = {}): HTMLElement => {
      const host = render('FREE', answers);
      walkway.playerX.set(walkway.doorX());
      fixture.detectChanges();
      return host;
    };

    const confirmation = (host: HTMLElement): HTMLElement | null =>
      host.querySelector<HTMLElement>('[role="alertdialog"]');

    const button = (host: HTMLElement, label: string): HTMLButtonElement =>
      Array.from(confirmation(host)?.querySelectorAll<HTMLButtonElement>('button') ?? []).find(
        candidate => candidate.textContent?.trim() === label,
      )!;

    it('asks whether to submit, with the kit confirmation, before submitting', () => {
      const host = atDoor();
      const exit = vi.fn();
      walkway.exit.subscribe(exit);

      expect(walkway.promptLabel()).toBe('Entregar (E)');
      walkway.interact();
      fixture.detectChanges();

      expect(exit).not.toHaveBeenCalled();
      expect(confirmation(host)?.textContent).toContain('¿Estás seguro de que querés entregar?');
      expect(host.querySelector('[cdkTrapFocus], .cdk-focus-trap-anchor')).toBeNull();
    });

    it('names both buttons with their action and starts on the safe one', () => {
      const host = atDoor();
      walkway.interact();
      fixture.detectChanges();

      expect(button(host, 'Entregar')).toBeDefined();
      expect(button(host, 'Seguir jugando')).toBeDefined();
      expect(button(host, 'Sí')).toBeUndefined();
      expect(button(host, 'No')).toBeUndefined();
    });

    it('warns how many questions are still unanswered', () => {
      const host = atDoor({ 7: { value: true } });

      walkway.interact();
      fixture.detectChanges();

      expect(host.querySelector('.exit-warning')?.textContent).toContain('faltan 2 preguntas');
    });

    it('submits with "Entregar"', () => {
      const host = atDoor();
      const exit = vi.fn();
      walkway.exit.subscribe(exit);
      walkway.interact();
      fixture.detectChanges();

      button(host, 'Entregar').click();
      fixture.detectChanges();

      expect(exit).toHaveBeenCalledTimes(1);
      expect(confirmation(host)).toBeNull();
    });

    it('ignores a held Enter or Space, so the key that opened it neither submits nor loops it', () => {
      atDoor();
      walkway.interact();
      fixture.detectChanges();

      for (const name of ['Enter', ' ']) {
        const held = new KeyboardEvent('keydown', { key: name, repeat: true, cancelable: true });
        walkway.onDocumentKeyDown(held);
        expect(held.defaultPrevented).toBe(true);
      }
      const fresh = new KeyboardEvent('keydown', { key: 'Enter', cancelable: true });
      walkway.onDocumentKeyDown(fresh);

      expect(fresh.defaultPrevented).toBe(false);
      expect(walkway.confirmingExit()).toBe(true);
    });

    it('goes back to the walkway with "Seguir jugando" or Escape, without submitting', () => {
      const host = atDoor();
      const exit = vi.fn();
      walkway.exit.subscribe(exit);
      walkway.interact();
      fixture.detectChanges();

      button(host, 'Seguir jugando').click();
      fixture.detectChanges();
      expect(walkway.confirmingExit()).toBe(false);

      walkway.interact();
      fixture.detectChanges();
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      fixture.detectChanges();

      expect(walkway.confirmingExit()).toBe(false);
      expect(exit).not.toHaveBeenCalled();
    });

    it('does not walk while the box is open', () => {
      atDoor();
      walkway.interact();
      const before = walkway.playerX();

      walkway.onKeyDown(key('ArrowLeft'));
      walkway.advance(0.05);

      expect(walkway.direction()).toBe(0);
      expect(walkway.playerX()).toBe(before);
    });
  });

  it('does not offer the door once the attempt was submitted', () => {
    render();
    fixture.componentRef.setInput('submitted', true);
    const exit = vi.fn();
    walkway.exit.subscribe(exit);
    walkway.playerX.set(walkway.doorX());

    walkway.interact();

    expect(walkway.promptLabel()).toBeNull();
    expect(exit).not.toHaveBeenCalled();
  });

  it('drops the jump button once the attempt was submitted', () => {
    const host = render();
    fixture.componentRef.setInput('submitted', true);
    fixture.detectChanges();

    const labels = Array.from(host.querySelectorAll('.hud button'), button =>
      button.textContent?.trim(),
    );
    walkway.goToNext();

    expect(labels).not.toContain('Ir al siguiente personaje');
    expect(walkway.openIndex()).toBeNull();
  });

  it('opens no question when talking to a character after submitting', () => {
    render();
    fixture.componentRef.setInput('submitted', true);
    walkway.playerX.set(walkway.npcX(0));

    walkway.interact();

    expect(walkway.promptLabel()).toBeNull();
    expect(walkway.openIndex()).toBeNull();
    expect(walkway.signIndex()).toBeNull();
  });

  it('marks the characters already answered', () => {
    const host = render('FREE', { 8: { value: false } });

    const marks = Array.from(host.querySelectorAll('.bubble')).map(mark =>
      mark.textContent?.trim(),
    );
    expect(marks).toEqual(['?', '✓', '?']);
    expect(walkway.answeredCount()).toBe(1);
  });

  describe('with free navigation', () => {
    it('lets the student go back and answer a character again', () => {
      render();
      standAt(0);
      walkway.interact();
      walkway.closeDialog();

      walkway.interact();

      expect(walkway.openIndex()).toBe(0);
    });
  });

  describe('when the student can only move forward', () => {
    it('does not let them walk past a character not talked to yet', () => {
      render('FORWARD_ONLY');

      expect(walkway.maxX()).toBe(walkway.npcX(0));
    });

    it('does not reopen a character already talked to', () => {
      render('FORWARD_ONLY');
      standAt(0);
      walkway.interact();
      walkway.closeDialog();

      expect(walkway.promptLabel()).toBe('Ya respondiste');
      walkway.interact();
      expect(walkway.openIndex()).toBeNull();
      expect(walkway.maxX()).toBe(walkway.npcX(1));
    });
  });

  it('keeps every pet smaller than the characters of its scene', () => {
    for (const scene of Object.values(ARCADE_SCENES)) {
      expect(scene?.petSize).toBeLessThan(scene.spriteSize);
    }
  });

  for (const world of ROADMAP_WORLDS) {
    it(`bounds background surfaces and offscreen animations in a long ${world} level`, () => {
      const host = render('FREE', {}, world);
      fixture.componentRef.setInput('interactive', false);
      const longRun = Array.from({ length: 80 }, (_, index) => ({
        ...questions[0],
        itemVersionId: 100 + index,
      }));
      fixture.componentRef.setInput('questions', longRun);
      fixture.detectChanges();
      walkway.measure(1280, 720);
      for (const at of [0, 40, 79]) {
        walkway.playerX.set(walkway.npcX(at));
        fixture.detectChanges();
        const layers = Array.from(host.querySelectorAll<HTMLElement>('.layer'));
        expect(layers.length).toBe(sceneArt(world).layers.length);
        for (const layer of layers) {
          expect(Number.parseFloat(layer.style.width)).toBeLessThanOrEqual(3082);
        }
        const sprites = Array.from(host.querySelectorAll<HTMLElement>('.npc .sprite'));
        expect(sprites.length).toBe(80);
        expect(
          sprites.filter(sprite => sprite.style.animationPlayState === 'running').length,
        ).toBeLessThan(12);
        expect(sprites[at].style.animationPlayState).toBe('running');
        expect(sprites[at === 0 ? 79 : 0].style.animationPlayState).toBe('paused');
      }
      // Review glides must cover the full interpolated path, including distant jumps.
      walkway.emptySubmission.set(true);
      fixture.componentRef.setInput('submitted', true);
      fixture.detectChanges();
      expect(walkway.renderedLayers()[0].backgroundPosition).toBe('520px');
      expect(walkway.renderedLayers()[0].left).toBe(-520);
      expect(walkway.renderedLayers()[0].width).toBe(
        walkway.layerWidth(sceneArt(world).layers[0].depth),
      );
    });
  }

  describe('in each scene', () => {
    /** Five characters: more than any scene draws, so they take turns. */
    const many: StudentQuestion[] = [7, 8, 9, 10, 11].map(itemVersionId => ({
      ...questions[0],
      itemVersionId,
    }));

    const renderIn = (world: RoadmapWorld | null): HTMLElement => {
      fixture = TestBed.createComponent(ArcadeWalkwayComponent);
      fixture.componentRef.setInput('questions', many);
      fixture.componentRef.setInput('world', world);
      fixture.detectChanges();
      walkway = fixture.componentInstance;
      return fixture.nativeElement as HTMLElement;
    };

    it('uses themed matching pieces and a contact height in every world', () => {
      for (const world of ROADMAP_WORLDS) {
        fixture = TestBed.createComponent(ArcadeWalkwayComponent);
        fixture.componentRef.setInput('world', world);
        fixture.componentRef.setInput('questions', [
          {
            itemVersionId: 101,
            type: 'MATCHING',
            statement: 'Match',
            points: 1,
            payload: { left: ['one', 'two'], right: ['first', 'second'] },
          },
        ]);
        fixture.componentRef.setInput('answers', {
          101: { pairs: [{ left: 'one', right: 'first' }] },
        });
        fixture.detectChanges();
        const host = fixture.nativeElement as HTMLElement;
        const base = host.querySelector<HTMLElement>('.pedestal.skinned');
        expect(base).not.toBeNull();
        expect(base!.style.backgroundImage).toContain('matching-base.png');
        expect(Number(base!.style.getPropertyValue('--matching-base-height'))).toBeGreaterThan(0);
        expect(
          base!.querySelector<HTMLElement>('.crate.on-pedestal')?.style.backgroundImage,
        ).toContain('matching-item.png');
        fixture.destroy();
      }
    });

    it('draws the meadow when the world is unknown', () => {
      renderIn(null);

      expect(walkway.art()).toBe(sceneArt('MEADOW'));
      expect(walkway.art().key).toBe('MEADOW');
    });

    it('flips the characters of a scene whose sheets look right, to face the player', () => {
      fixture = TestBed.createComponent(ArcadeWalkwayComponent);
      fixture.componentRef.setInput('questions', many);
      fixture.componentRef.setInput('sceneOverride', { ...FLAT_SCENE, charactersFaceRight: true });
      fixture.detectChanges();

      expect((fixture.nativeElement as HTMLElement).querySelector('.npc.flip')).not.toBeNull();
    });

    it('uses each character orientation and scale when a scene mixes sprite sheets', () => {
      const host = renderIn('ZOMBIE');
      const actors = Array.from(host.querySelectorAll<HTMLElement>('.npc'));

      expect(actors[0].style.getPropertyValue('--npc-scale')).toBe('1.35');
      expect(actors[0].classList.contains('flip')).toBe(false);
      expect(actors[3].classList.contains('flip')).toBe(true);
      expect(actors[4].style.getPropertyValue('--npc-scale')).toBe('1.35');
    });

    it('faces only the right-facing sprites toward the player in mixed scenes', () => {
      const host = renderIn('CEMETERY');
      const actors = Array.from(host.querySelectorAll<HTMLElement>('.npc'));

      expect(actors.map(actor => actor.classList.contains('flip'))).toEqual([
        true,
        false,
        false,
        true,
        true,
      ]);
      expect(actors[3].style.getPropertyValue('--npc-scale')).toBe('1.15');
    });

    it('draws a wooden door without a door picture, and the picture when the scene has one', () => {
      fixture = TestBed.createComponent(ArcadeWalkwayComponent);
      fixture.componentRef.setInput('questions', many);
      fixture.componentRef.setInput('sceneOverride', FLAT_SCENE);
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('.door.drawn')).not.toBeNull();

      fixture.componentRef.setInput('sceneOverride', {
        ...FLAT_SCENE,
        door: 'castle/background/door.png',
      });
      fixture.detectChanges();
      expect(host.querySelector('.door.drawn')).toBeNull();
      expect(host.querySelector<HTMLElement>('.door')?.style.backgroundImage).toContain('door.png');
    });

    it('draws the meadow for a world that has no art', () => {
      // Every world of the catalog has its scene now: this one comes from a newer roadmap.
      renderIn('A_NEW_WORLD' as RoadmapWorld);

      expect(walkway.art()).toBe(sceneArt('MEADOW'));
    });

    it('draws the cemetery world with its ghost and its dead', () => {
      const host = renderIn('CEMETERY');
      const layers = Array.from(host.querySelectorAll<HTMLElement>('.layer'));

      expect(layers.length).toBe(4);
      expect(layers[0].style.backgroundImage).toContain('cemetery/background/layer-1.png');
      expect(walkway.character(0)).toBe(sceneArt('CEMETERY').characters[0]);
    });

    it('draws the desert world with its own layers and creatures', () => {
      const host = renderIn('DESERT');
      const layers = Array.from(host.querySelectorAll<HTMLElement>('.layer'));

      expect(layers.length).toBe(sceneArt('DESERT').layers.length);
      expect(layers[0].style.backgroundImage).toContain('pyramids/background/layer-1.png');
      // The creatures already look left, toward the player.
      expect(host.querySelector('.npc.flip')).toBeNull();
    });

    it('uses a calm Splinter idle and portrait for the third meadow character', () => {
      renderIn('MEADOW');
      const character = walkway.character(2);
      expect(character.idle.image).toContain('splinter-idle.png');
      expect(character.portrait).toContain('splinter.png');
      expect(character.idle.frames).toBe(8);
      expect(character.scale).toBe(0.55);
      expect(walkway.spriteStyle(character.idle)['--duration']).toBe('2s');
    });

    it('reserves the celestial bull for the final meadow question', () => {
      renderIn('MEADOW');
      const character = walkway.character(many.length - 1);
      expect(character.idle.image).toContain('celestial-bull-idle.png');
      expect(character.portrait).toContain('celestial-bull.png');
      expect(character.idle.frames).toBe(8);
      expect(character.scale).toBe(0.55);
      expect(walkway.spriteStyle(character.idle)['--duration']).toBe('2s');
    });

    it('uses the celestial bull only for the last question across meadow quiz lengths', () => {
      renderIn('MEADOW');
      for (const count of [1, 2, 3, 4, 5, 10]) {
        const items = Array.from({ length: count }, (_, index) => ({
          ...questions[0],
          itemVersionId: index + 1,
        }));
        fixture.componentRef.setInput('questions', items);
        fixture.detectChanges();
        const characters = items.map((_, index) => walkway.character(index).idle.image);
        expect(characters.at(-1)).toContain('celestial-bull-idle.png');
        expect(characters.slice(0, -1).every(image => !image.includes('celestial-bull'))).toBe(
          true,
        );
        if (count > 1) expect(characters[0]).toContain('fukasaku-idle.png');
      }
    });

    it('keeps the first meadow character compact and plays its gentle idle', () => {
      renderIn('MEADOW');
      const character = walkway.character(0);
      expect(character.scale).toBe(0.55);
      expect(character.idle.frames).toBe(4);
      expect(walkway.spriteStyle(character.idle)['--duration']).toBe('2s');
    });

    it('takes turns among the characters of the scene and plays each sheet with its frames', () => {
      renderIn('DESERT');
      const characters = sceneArt('DESERT').characters;

      expect(walkway.character(characters.length)).toBe(characters[0]);
      expect(walkway.spriteStyle(characters[1].idle)['--frames']).toBe('2');
    });
  });

  describe("with the student's pet (roadmap)", () => {
    const renderWith = (pet: StudentPet | null): HTMLElement => {
      fixture = TestBed.createComponent(ArcadeWalkwayComponent);
      fixture.componentRef.setInput('questions', questions);
      fixture.componentRef.setInput('world', 'MEADOW');
      fixture.componentRef.setInput('pet', pet);
      fixture.detectChanges();
      walkway = fixture.componentInstance;
      return fixture.nativeElement as HTMLElement;
    };

    it("plays the student with their pet, sized to the scene's pixels", () => {
      const host = renderWith({ kind: 'CHICKEN', color: 'A' });
      const player = host.querySelector<HTMLElement>('.player')!;

      expect(player.querySelector<HTMLElement>('.sprite')?.style.backgroundImage).toContain(
        'pets/chicken-idle.png',
      );
      expect(player.style.getPropertyValue('--sprite')).toBe(`${sceneArt('MEADOW').petSize}cqh`);
    });

    it('puts a walking pet down on the floor, and leaves a flying one in the air', () => {
      const ground = (pet: StudentPet | null): string =>
        renderWith(pet).querySelector<HTMLElement>('.player')!.style.getPropertyValue('--ground');

      // The chicken leaves one empty row under its feet, the fox two, the bat flies.
      expect(ground({ kind: 'CHICKEN' })).toBe('1');
      expect(ground({ kind: 'FOX' })).toBe('2');
      expect(ground({ kind: 'BAT' })).toBe('0');
      expect(ground(null)).toBe('0');
    });

    it('draws every pet roadmap offers', () => {
      for (const kind of STUDENT_PET_IDS) {
        const image = renderWith({ kind }).querySelector<HTMLElement>('.player .sprite')?.style
          .backgroundImage;
        expect(image).toContain(PET_ART[kind]!.idle.image);
      }
    });

    it('draws the B variant of the chicken and the robot, and A for the rest', () => {
      const idle = (pet: StudentPet): string | undefined =>
        renderWith(pet).querySelector<HTMLElement>('.player .sprite')?.style.backgroundImage;

      expect(idle({ kind: 'CHICKEN', color: 'B' })).toContain('chicken_b-idle');
      expect(idle({ kind: 'CHICKEN', color: 'A' })).toContain('chicken-idle');
      expect(idle({ kind: 'ROBOT', color: 'B' })).toContain('robot_b-idle');
      expect(idle({ kind: 'ROBOT' })).toContain('robot-idle');
    });

    it('draws the flying demon for DEMON, the walking one for DEMON_WALK, and the saucer for OVNI', () => {
      expect(PET_ART.DEMON?.idle.image).toContain('flying_demon-idle');
      expect(PET_ART.DEMON?.ground).toBe(0);
      expect(PET_ART.DEMON_WALK?.idle.image).toContain('/demon-idle');
      expect(PET_ART.OVNI?.idle.image).toContain('flying_alien-idle');
    });

    it('plays every pet in every world, sized to that scene and standing as its sheet says', () => {
      fixture = TestBed.createComponent(ArcadeWalkwayComponent);
      fixture.componentRef.setInput('questions', questions);
      walkway = fixture.componentInstance;
      const host = fixture.nativeElement as HTMLElement;
      const variants: StudentPet[] = [
        ...STUDENT_PET_IDS.map(kind => ({ kind })),
        { kind: 'CHICKEN', color: 'B' },
        { kind: 'ROBOT', color: 'B' },
      ];

      // Every mismatch is named, so a failure says which world and which pet.
      const wrong: string[] = [];
      for (const world of ROADMAP_WORLDS) {
        for (const pet of variants) {
          fixture.componentRef.setInput('world', world);
          fixture.componentRef.setInput('pet', pet);
          fixture.detectChanges();
          const player = host.querySelector<HTMLElement>('.player')!;
          const art = petArt(pet)!;
          const image = player.querySelector<HTMLElement>('.sprite')?.style.backgroundImage ?? '';
          const size = player.style.getPropertyValue('--sprite');
          const ground = player.style.getPropertyValue('--ground');

          const fits =
            image.includes(art.idle.image) &&
            size === `${sceneArt(world).petSize}cqh` &&
            ground === String(art.ground);
          if (!fits) wrong.push(`${world} / ${pet.kind}${pet.color ?? ''}`);
        }
      }

      expect(wrong).toEqual([]);
    });

    it("falls back to the scene's character without a pet", () => {
      expect(
        renderWith(null).querySelector<HTMLElement>('.player')?.style.getPropertyValue('--sprite'),
      ).toBe(`${sceneArt('MEADOW').spriteSize}cqh`);
    });
  });

  it('is a still picture in the preview: no controls and no keys', () => {
    fixture = TestBed.createComponent(ArcadeWalkwayComponent);
    fixture.componentRef.setInput('sceneOverride', FLAT_SCENE);
    fixture.componentRef.setInput('questions', questions);
    fixture.componentRef.setInput('interactive', false);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    fixture.componentInstance.onKeyDown(key('ArrowRight'));

    expect(host.querySelector('.hud')).toBeNull();
    expect(fixture.componentInstance.direction()).toBe(0);
  });

  describe('with doors', () => {
    const doorQuestions: StudentQuestion[] = [
      { itemVersionId: 1, statement: '¿Verdadero?', type: 'TRUE_FALSE', points: 0, payload: {} },
      {
        itemVersionId: 2,
        statement: '¿Qué puerto?',
        type: 'MULTIPLE_CHOICE',
        points: 0,
        payload: { options: ['80', '443', '21'] },
      },
      {
        itemVersionId: 3,
        statement: '¿Sigla?',
        type: 'MULTIPLE_CHOICE',
        points: 0,
        payload: { multipleAnswers: true, options: ['HTTP', 'FTP'] },
      },
    ];

    const renderDoors = (
      navigation: WalkwayNavigation = 'FREE',
      locked: ReadonlySet<number> = new Set(),
    ): HTMLElement => {
      fixture = TestBed.createComponent(ArcadeWalkwayComponent);
      fixture.componentRef.setInput('sceneOverride', FLAT_SCENE);
      fixture.componentRef.setInput('questions', doorQuestions);
      fixture.componentRef.setInput('navigation', navigation);
      fixture.componentRef.setInput('lockedQuestions', locked);
      fixture.detectChanges();
      walkway = fixture.componentInstance;
      return fixture.nativeElement as HTMLElement;
    };

    const standAtDoor = (index: number, _choice: number): void => {
      walkway.playerX.set(walkway.spotX(index, 0));
      fixture.detectChanges();
    };

    /** Opens the selector of the question's single chest and confirms the option at that position. */
    const pickOption = (question: number, position: number): void => {
      walkway.useSpot(question, 0);
      walkway.choiceValue.set(String(position));
      walkway.confirmChoice();
    };

    it('puts one chest per question after its character, and none for the other types', () => {
      const host = renderDoors();

      expect(host.querySelectorAll('.choice-door').length).toBe(2);
      expect(walkway.spotX(0, 0)).toBe(walkway.npcX(0) + SPOT_GAP);
      expect(walkway.npcX(1)).toBe(walkway.spotX(0, 0) + NPC_SPACING);
      expect(walkway.npcX(3)).toBe(walkway.npcX(2) + NPC_SPACING);
    });

    it('shows nothing about the question when the player only comes near its doors (4.5)', () => {
      const host = renderDoors();

      standAtDoor(1, 2);

      expect(host.querySelector('.question-sign')).toBeNull();
      expect(host.querySelector('.dialog')).toBeNull();
      expect(walkway.promptLabel()).toBe('Abrir el cofre y elegir (E)');
    });

    it('shows the question on a sign, with no dialog, after talking to its character (4.5)', () => {
      const host = renderDoors();

      standAt(1);
      walkway.interact();
      fixture.detectChanges();
      standAtDoor(1, 2);

      expect(host.querySelector('.dialog')).toBeNull();
      expect(host.querySelector('.question-sign')?.textContent).toContain('¿Qué puerto?');
      expect(host.querySelector('.question-sign')?.textContent).toContain('443');
      expect(walkway.promptLabel()).toBe('Abrir el cofre y elegir (E)');
    });

    it('puts the sign away with Escape, and when the player walks away from the station (4.5)', () => {
      const host = renderDoors();
      standAt(1);
      walkway.interact();
      fixture.detectChanges();
      expect(host.querySelector('.question-sign')).not.toBeNull();

      walkway.onKeyDown(key('Escape'));
      fixture.detectChanges();
      expect(host.querySelector('.question-sign')).toBeNull();

      standAt(1);
      walkway.interact();
      fixture.detectChanges();
      expect(host.querySelector('.question-sign')).not.toBeNull();
      walkway.playerX.set(walkway.npcX(0) - 1000);
      fixture.detectChanges();
      expect(host.querySelector('.question-sign')).toBeNull();
      standAt(1);
      expect(host.querySelector('.question-sign')).toBeNull();
    });

    it('names the question panel and keeps it in the scene, not as a modal (a11y 1 and 9)', () => {
      const host = renderDoors();
      standAt(2);
      walkway.interact();
      fixture.detectChanges();

      const panel = host.querySelector('.dialog')!;
      expect(panel.tagName).toBe('SECTION');
      expect(panel.getAttribute('aria-label')).toContain('Pregunta');
      expect(panel.getAttribute('role')).toBeNull();
      expect(panel.getAttribute('aria-modal')).toBeNull();
      expect(host.querySelectorAll('.cdk-focus-trap-anchor').length).toBe(0);
    });

    it('hides the touch arrows, inert, when the screen is not touch (a11y 8)', () => {
      const host = renderDoors();

      const touch = host.querySelector<HTMLElement>('.touch-controls')!;
      expect(touch.hidden).toBe(true);
      expect(touch.hasAttribute('inert')).toBe(true);
      expect(touch.getAttribute('aria-hidden')).toBeNull();
    });

    it('keeps the dialog for the character of a question with no station (4.5)', () => {
      const host = renderDoors();

      standAt(2);
      walkway.interact();
      fixture.detectChanges();

      expect(host.querySelector('.dialog')).not.toBeNull();
      expect(host.querySelector('.question-sign')).toBeNull();
    });

    it('answers only after choosing and confirming in the chest, in the shape of the dialog', () => {
      renderDoors();
      const answered = vi.fn();
      walkway.answer.subscribe(answered);

      standAtDoor(0, 1);
      walkway.onKeyDown(key('e'));
      expect(answered).not.toHaveBeenCalled();
      walkway.choiceValue.set('1');
      walkway.confirmChoice();
      standAtDoor(1, 1);
      walkway.onKeyDown(key('e'));
      walkway.choiceValue.set('1');
      walkway.confirmChoice();

      expect(answered).toHaveBeenCalledWith({ itemVersionId: 1, response: { value: false } });
      expect(answered).toHaveBeenCalledWith({
        itemVersionId: 2,
        response: { selectedIndex: 1 },
      });
      expect(walkway.openIndex()).toBeNull();
    });

    it('marks the chosen door without saying whether it was right', () => {
      const host = renderDoors();
      fixture.componentRef.setInput('answers', { 2: { selectedIndex: 1 } });
      standAtDoor(1, 1);

      expect(host.querySelectorAll('.choice-door.chosen').length).toBe(1);
      expect(walkway.promptLabel()).toBe('Abrir el cofre y cambiar la respuesta (E)');
      expect(host.textContent).not.toMatch(/correct|incorrect/i);
    });

    it('still opens the dialog when talking to a character with no doors (4.5)', () => {
      renderDoors();
      standAt(2);

      walkway.onKeyDown(key('e'));

      expect(walkway.openIndex()).toBe(2);
    });

    it('opens no dialog for a character with doors: its sign shows instead (4.5)', () => {
      renderDoors();
      standAt(1);

      walkway.onKeyDown(key('e'));

      expect(walkway.openIndex()).toBeNull();
      expect(walkway.signIndex()).toBe(1);
    });

    it('in FORWARD_ONLY lets the player reach every door, and not change it after', () => {
      renderDoors('FORWARD_ONLY');
      const answered = vi.fn();
      walkway.answer.subscribe(answered);

      expect(walkway.maxX()).toBe(walkway.spotX(0, 0));
      standAtDoor(0, 0);
      walkway.interact();
      walkway.choiceValue.set('1');
      walkway.confirmChoice();

      expect(answered).toHaveBeenCalledTimes(1);
      expect(walkway.maxX()).toBe(walkway.spotX(1, 0));
    });

    it('in FORWARD_ONLY tells the page once when a door locks its question, and never in FREE (HU74)', () => {
      renderDoors('FORWARD_ONLY');
      const committed = vi.fn();
      walkway.committed.subscribe(committed);

      standAtDoor(0, 0);
      walkway.interact();
      walkway.choiceValue.set('1');
      walkway.confirmChoice();
      walkway.useSpot(0, 0);

      // The question is fixed: its chest does not open the selector again.
      expect(walkway.choiceIndex()).toBeNull();
      expect(committed).toHaveBeenCalledTimes(1);
      expect(committed).toHaveBeenCalledWith(0);

      renderDoors('FREE');
      const free = vi.fn();
      walkway.committed.subscribe(free);
      standAtDoor(0, 0);
      walkway.interact();
      walkway.choiceValue.set('1');
      walkway.confirmChoice();

      expect(free).not.toHaveBeenCalled();
    });

    it('in FORWARD_ONLY keeps a question fixed before locked: its doors neither answer nor confirm', () => {
      renderDoors('FORWARD_ONLY', new Set([0]));
      const answered = vi.fn();
      const committed = vi.fn();
      walkway.answer.subscribe(answered);
      walkway.committed.subscribe(committed);

      expect(walkway.isLocked(0)).toBe(true);
      standAtDoor(0, 0);
      walkway.interact();
      walkway.useSpot(0, 0);

      expect(answered).not.toHaveBeenCalled();
      expect(committed).not.toHaveBeenCalled();
    });

    it('ignores the locked questions in FREE, so their doors can be changed', () => {
      renderDoors('FREE', new Set([0]));
      const answered = vi.fn();
      walkway.answer.subscribe(answered);

      expect(walkway.isLocked(0)).toBe(false);
      standAtDoor(0, 0);
      pickOption(0, 0);
      pickOption(0, 1);

      // The selector opens again and both picks answer: in FREE nothing locks the question.
      expect(answered).toHaveBeenCalledTimes(2);
    });

    it('shows meadow petals only on the first interaction, even if the pick changes in FREE', () => {
      const host = renderDoors('FREE');
      const coinSound = vi.spyOn(fixture.debugElement.injector.get(MechanicSound), 'coins');
      vi.useFakeTimers();
      try {
        standAtDoor(0, 0);
        pickOption(0, 0);
        fixture.detectChanges();

        expect(walkway.goldPlaying().has(0)).toBe(true);
        expect(host.querySelectorAll('.choice-door .petal').length).toBeGreaterThan(0);
        expect(host.querySelectorAll('.choice-door .coin').length).toBe(0);
        expect(coinSound).not.toHaveBeenCalled();

        vi.advanceTimersByTime(2000);
        fixture.detectChanges();

        expect(host.querySelectorAll('.choice-door .petal').length).toBe(0);

        pickOption(0, 1);
        fixture.detectChanges();

        expect(walkway.goldPlaying().has(0)).toBe(false);
        expect(host.querySelectorAll('.choice-door .petal').length).toBe(0);
      } finally {
        vi.useRealTimers();
      }
    });

    it('spills the gold as the chest opens, before any option is confirmed, and answers nothing', () => {
      renderDoors('FREE');
      const answered = vi.fn();
      walkway.answer.subscribe(answered);

      standAtDoor(0, 0);
      walkway.useSpot(0, 0);

      expect(walkway.goldPlaying().has(0)).toBe(true);
      walkway.closeChoiceSelector();
      expect(answered).not.toHaveBeenCalled();
    });

    it('keeps the player at the same door when the screen is resized', () => {
      renderDoors();
      walkway.measure(700);
      standAtDoor(1, 0);

      walkway.measure(2000);
      fixture.detectChanges();

      expect(walkway.nearbySpot()).toEqual({ question: 1, spot: 0 });
    });
  });

  describe('with a bridge', () => {
    // Spots: planks 0-1 and hole 2 (first gap); planks 3-5 and hole 6 (second gap).
    const bridge: StudentQuestion = {
      itemVersionId: 4,
      statement: 'Completá',
      type: 'MISSING_WORD',
      points: 0,
      payload: {
        text: 'No existe: ___. Falla: ___.',
        gaps: [{ options: ['200', '404'] }, { options: ['500', '201', '302'] }],
      },
    };

    const renderBridge = (
      answers: Record<number, unknown> = {},
      navigation: WalkwayNavigation = 'FREE',
      list: StudentQuestion[] = [bridge],
    ): HTMLElement => {
      fixture = TestBed.createComponent(ArcadeWalkwayComponent);
      fixture.componentRef.setInput('sceneOverride', FLAT_SCENE);
      fixture.componentRef.setInput('questions', list);
      fixture.componentRef.setInput('answers', answers);
      fixture.componentRef.setInput('navigation', navigation);
      fixture.detectChanges();
      walkway = fixture.componentInstance;
      return fixture.nativeElement as HTMLElement;
    };

    const standAtSpot = (spot: number): void => {
      walkway.playerX.set(walkway.spotX(0, spot));
      fixture.detectChanges();
    };

    /** Walks right for as long as the walkway lets the player go on. */
    const walkRight = (): void => {
      walkway.direction.set(1);
      for (let step = 0; step < 10; step++) {
        walkway.advance(1);
      }
    };

    it('lets the student by a bridge that got locked empty in FORWARD_ONLY, so they never get stuck', () => {
      renderBridge({}, 'FORWARD_ONLY');
      expect(walkway.blocked().length).toBe(2);

      // Closing the dialog without an answer locks the bridge: it takes no more planks.
      walkway.visited.set(new Set([0]));

      expect(walkway.isLocked(0)).toBe(true);
      expect(walkway.blocked()).toEqual([]);
    });

    it('lays one short bridge per gap: its planks on the floor, then its hole over its own drop', () => {
      const host = renderBridge();

      expect(host.querySelectorAll('.plank').length).toBe(5);
      expect(host.querySelectorAll('.bridge .hole:not(.filled)').length).toBe(2);
      standAt(0);
      walkway.interact();
      fixture.detectChanges();
      standAtSpot(1);
      expect(host.querySelector('.question-sign')?.textContent).toContain('No existe:');
      expect(host.querySelector('.sign-gap.near')?.textContent).toContain('1: ___');
      expect(walkway.promptLabel()).toBe('Agarrar «B» (E)');
    });

    it('carries a plank to its hole and answers with it, as the dialog would', () => {
      const host = renderBridge();
      const answered = vi.fn();
      walkway.answer.subscribe(answered);

      standAtSpot(1);
      walkway.onKeyDown(key('e'));
      fixture.detectChanges();
      expect(walkway.carried()?.label).toBe('404');
      expect(host.querySelector('.plank.carried .plank-word')?.textContent).toBe('B');

      standAtSpot(2);
      expect(walkway.promptLabel()).toBe('Poner «B» (E)');
      walkway.onKeyDown(key('e'));

      expect(answered).toHaveBeenCalledWith({
        itemVersionId: 4,
        response: { selectedIndexes: [1, -1] },
      });
      expect(walkway.carried()).toBeNull();
    });

    it('does not fit a plank in the hole of another gap', () => {
      renderBridge();
      const answered = vi.fn();
      walkway.answer.subscribe(answered);

      walkway.useSpot(0, 0);
      standAtSpot(6);
      walkway.interact();

      expect(walkway.promptLabel()).toBe('Esa tabla va en otro espacio');
      expect(answered).not.toHaveBeenCalled();
    });

    it('takes a plank back out of its hole, leaving no answer when the bridge is empty', () => {
      const host = renderBridge({ 4: { selectedIndexes: [1, -1] } });
      const answered = vi.fn();
      walkway.answer.subscribe(answered);
      expect(host.querySelector('.hole.filled .plank-word')?.textContent).toBe('B');
      expect(host.querySelectorAll('.plank').length).toBe(4);

      standAtSpot(2);
      expect(walkway.promptLabel()).toBe('Sacar «B» (E)');
      walkway.interact();

      expect(walkway.carried()?.label).toBe('404');
      expect(answered).toHaveBeenCalledWith({ itemVersionId: 4, response: undefined });
    });

    it('drops a plank back where it was', () => {
      renderBridge();
      walkway.useSpot(0, 5);
      walkway.useSpot(0, 5);
      expect(walkway.carried()).toBeNull();
    });

    it('in FORWARD_ONLY locks the bridge once every hole has a plank', () => {
      renderBridge({ 4: { selectedIndexes: [1, -1] } }, 'FORWARD_ONLY');

      walkway.useSpot(0, 3);
      walkway.useSpot(0, 6);

      expect(walkway.isLocked(0)).toBe(true);
    });

    it('stops the player at the edge of the first empty hole, in reach to fill it', () => {
      renderBridge();

      walkRight();

      expect(walkway.playerX()).toBe(walkway.spotX(0, 2) - walkway.holeHalf());
      expect(walkway.nearbySpot()).toEqual({ question: 0, spot: 2 });
    });

    it('walks on to the edge of the second hole once the first one has its plank', () => {
      renderBridge({ 4: { selectedIndexes: [1, -1] } });

      walkRight();

      expect(walkway.playerX()).toBe(walkway.spotX(0, 6) - walkway.holeHalf());
    });

    it('crosses the bridge once both holes have a plank', () => {
      renderBridge({ 4: { selectedIndexes: [1, 0] } });

      walkRight();

      expect(walkway.playerX()).toBeGreaterThan(walkway.spotX(0, 6) + walkway.holeHalf());
    });

    it('crosses once the dialog fills the holes, as the walk would', () => {
      renderBridge();
      walkRight();
      expect(walkway.playerX()).toBe(walkway.spotX(0, 2) - walkway.holeHalf());

      fixture.componentRef.setInput('answers', { 4: { selectedIndexes: [1, 0] } });
      fixture.detectChanges();
      walkRight();

      expect(walkway.playerX()).toBeGreaterThan(walkway.spotX(0, 6) + walkway.holeHalf());
    });

    it('keeps the player at the edge of an empty hole when the screen is resized', () => {
      renderBridge();
      walkRight();

      walkway.measure(1600);

      expect(walkway.playerX()).toBe(walkway.spotX(0, 2) - walkway.holeHalf());
    });

    it('lets the player walk out of a hole whose plank was taken out under their feet', () => {
      renderBridge({ 4: { selectedIndexes: [1, 0] } });
      standAtSpot(2);

      fixture.componentRef.setInput('answers', { 4: { selectedIndexes: [-1, 0] } });
      fixture.detectChanges();
      walkway.direction.set(-1);
      walkway.advance(0.1);

      expect(walkway.playerX()).toBeLessThan(walkway.spotX(0, 2) - walkway.holeHalf());
    });

    it('goToNext shows the sign of the bridge in the way, not the next character beyond it', () => {
      renderBridge({}, 'FREE', [bridge, questions[0]]);

      walkway.goToNext();
      walkway.closeSign();
      walkway.goToNext();

      // The bridge is answered on the scene: its sign, as with E, and never the dialog.
      expect(walkway.signIndex()).toBe(0);
      expect(walkway.openIndex()).toBeNull();
      expect(walkway.npcX(0) - walkway.playerX()).toBeGreaterThan(TALK_RANGE / 2);
      expect(walkway.nearby()).toBe(0);
    });
  });

  describe('with scrolls', () => {
    // Spots: the scrolls 0-3, in the order of the payload, and the altar 4.
    const ordering: StudentQuestion = {
      itemVersionId: 5,
      statement: 'Ordená los pasos',
      type: 'ORDERING',
      points: 0,
      payload: { items: ['push', 'add', 'commit', 'editar'] },
    };

    const renderScrolls = (
      answers: Record<number, unknown> = {},
      navigation: WalkwayNavigation = 'FREE',
    ): HTMLElement => {
      fixture = TestBed.createComponent(ArcadeWalkwayComponent);
      fixture.componentRef.setInput('sceneOverride', FLAT_SCENE);
      fixture.componentRef.setInput('questions', [ordering]);
      fixture.componentRef.setInput('answers', answers);
      fixture.componentRef.setInput('navigation', navigation);
      fixture.detectChanges();
      walkway = fixture.componentInstance;
      return fixture.nativeElement as HTMLElement;
    };

    /** Collects a scroll and passes the answer back in, as the page does. */
    const collectAt = (spot: number, answered: ReturnType<typeof vi.fn>): void => {
      walkway.useSpot(0, spot);
      const last = answered.mock.calls.at(-1)?.[0] as { response: unknown } | undefined;
      fixture.componentRef.setInput('answers', { 5: last?.response });
      fixture.detectChanges();
    };

    it('lays one scroll per element and an altar, and shows the order on the sign', () => {
      const host = renderScrolls();

      expect(host.querySelectorAll('.scroll').length).toBe(4);
      expect(host.querySelector('.altar')).not.toBeNull();
      standAt(0);
      walkway.interact();
      walkway.playerX.set(walkway.spotX(0, 3));
      fixture.detectChanges();
      expect(walkway.promptLabel()).toBe('Juntar «D» como n.º 1 (E)');
      expect(host.querySelector('.sign-order')?.textContent).toContain('(sin juntar)');
    });

    it('goToNext shows the sign with the order, as E does, and not the dialog', () => {
      const host = renderScrolls();

      walkway.goToNext();
      fixture.detectChanges();

      expect(walkway.signIndex()).toBe(0);
      expect(walkway.openIndex()).toBeNull();
      expect(host.querySelector('.sign-order')?.textContent).toContain('(sin juntar)');
      expect(document.activeElement).toBe(host.querySelector('.scene'));
    });

    it('answers with the order collected, and the rest after it as they lie on the floor', () => {
      const host = renderScrolls();
      const answered = vi.fn();
      walkway.answer.subscribe(answered);

      collectAt(3, answered);
      collectAt(1, answered);

      expect(answered).toHaveBeenCalledWith({
        itemVersionId: 5,
        response: { order: ['editar', 'add', 'push', 'commit'] },
      });
      expect(walkway.collectedOf(0)).toEqual(['editar', 'add']);
      expect(host.querySelectorAll('.scroll').length).toBe(2);
      walkway.playerX.set(walkway.spotX(0, 1));
      expect(walkway.promptLabel()).toBe('Ya lo juntaste: n.º 2');
    });

    it('puts the scrolls back at the altar, leaving no answer', () => {
      const host = renderScrolls();
      const answered = vi.fn();
      walkway.answer.subscribe(answered);
      collectAt(2, answered);

      collectAt(4, answered);

      expect(answered.mock.calls.at(-1)?.[0]).toEqual({ itemVersionId: 5, response: undefined });
      expect(host.querySelectorAll('.scroll').length).toBe(4);
    });

    it('takes a saved full order as every scroll collected', () => {
      const host = renderScrolls({ 5: { order: ['editar', 'add', 'commit', 'push'] } });

      expect(host.querySelectorAll('.scroll').length).toBe(0);
      expect(walkway.collectedOf(0)).toEqual(['editar', 'add', 'commit', 'push']);
    });

    it('in FORWARD_ONLY locks the order once every scroll was collected', () => {
      renderScrolls({}, 'FORWARD_ONLY');
      const answered = vi.fn();
      walkway.answer.subscribe(answered);

      [3, 1, 2].forEach(spot => collectAt(spot, answered));
      expect(walkway.isLocked(0)).toBe(false);
      collectAt(0, answered);

      expect(walkway.isLocked(0)).toBe(true);
    });
  });

  describe('with crates and pedestals', () => {
    // Spots: the crates 0-1 (left), then the pedestals A 2, B 3 and C 4 (right).
    const matching: StudentQuestion = {
      itemVersionId: 6,
      statement: 'Uní cada cláusula',
      type: 'MATCHING',
      points: 0,
      payload: { left: ['WHERE', 'GROUP BY'], right: ['Filtra', 'Agrupa', 'Ordena'] },
    };

    let answered = vi.fn();

    const renderMatching = (
      answers: Record<number, unknown> = {},
      navigation: WalkwayNavigation = 'FREE',
    ): HTMLElement => {
      fixture = TestBed.createComponent(ArcadeWalkwayComponent);
      fixture.componentRef.setInput('sceneOverride', FLAT_SCENE);
      fixture.componentRef.setInput('questions', [matching]);
      fixture.componentRef.setInput('answers', answers);
      fixture.componentRef.setInput('navigation', navigation);
      fixture.detectChanges();
      walkway = fixture.componentInstance;
      answered = vi.fn();
      walkway.answer.subscribe(answered);
      return fixture.nativeElement as HTMLElement;
    };

    /** Uses a spot and passes the answer back in, as the page does. */
    const use = (spot: number): void => {
      const before = answered.mock.calls.length;
      walkway.useSpot(0, spot);
      if (answered.mock.calls.length > before) {
        const last = answered.mock.calls.at(-1)?.[0] as { response: unknown };
        fixture.componentRef.setInput('answers', { 6: last.response });
      }
      fixture.detectChanges();
    };

    it('lays a crate per left element and a pedestal per right one, with the texts on the sign', () => {
      const host = renderMatching();

      expect(host.querySelectorAll('.crate').length).toBe(2);
      expect(host.querySelectorAll('.pedestal').length).toBe(3);
      standAt(0);
      walkway.interact();
      fixture.detectChanges();
      walkway.playerX.set(walkway.spotX(0, 3));
      fixture.detectChanges();
      expect(host.querySelector('.question-sign')?.textContent).toContain('Agrupa');
      expect(walkway.promptLabel()).toBe('Traé un objeto');
    });

    it('carries a crate to a pedestal and answers with the pair, as the dialog would', () => {
      const host = renderMatching();

      use(1);
      expect(host.querySelector('.crate.carried .crate-word')?.textContent).toBe('B');
      walkway.playerX.set(walkway.spotX(0, 3));
      expect(walkway.promptLabel()).toBe('Poner «B» en B (E)');
      use(3);

      expect(answered).toHaveBeenCalledWith({
        itemVersionId: 6,
        response: { pairs: [{ left: 'GROUP BY', right: 'Agrupa' }] },
      });
      expect(host.querySelector('.pedestal .crate .crate-word')?.textContent).toBe('B');
      walkway.playerX.set(walkway.spotX(0, 1));
      expect(walkway.promptLabel()).toBe('Ya está en B');
    });

    it('places saved pairs only when the player arrives at each pedestal', () => {
      vi.useFakeTimers();
      const response = {
        pairs: [
          { left: 'WHERE', right: 'Filtra' },
          { left: 'GROUP BY', right: 'Agrupa' },
        ],
      };
      renderMatching({ 6: response });
      const arrivals: (() => void)[] = [];
      const destinations: number[] = [];
      const walker = walkway as unknown as {
        autoWalkTo: (x: number, arrive: () => void) => void;
      };
      const walk = vi.spyOn(walker, 'autoWalkTo').mockImplementation((x, arrive) => {
        destinations.push(x);
        arrivals.push(arrive);
      });
      try {
        walkway.openIndex.set(0);
        walkway.closeDialog();

        expect(walkway.occupant(0, 'Filtra')).toBeNull();
        expect(walkway.occupant(0, 'Agrupa')).toBeNull();
        expect(walkway.itemOnFloor(0, 'WHERE')).toBe(true);
        expect(walkway.itemOnFloor(0, 'GROUP BY')).toBe(true);
        expect(walkway.busy()).toBe(true);

        arrivals.shift()?.();
        expect(walkway.carried()?.label).toBe('WHERE');
        expect(walkway.itemOnFloor(0, 'WHERE')).toBe(false);
        expect(walkway.occupant(0, 'Filtra')).toBeNull();
        vi.advanceTimersByTime(500 / walkway.speedFactor());
        arrivals.shift()?.();
        expect(walkway.occupant(0, 'Filtra')).toBe('WHERE');
        expect(walkway.occupant(0, 'Agrupa')).toBeNull();
        expect(walkway.carried()).toBeNull();

        vi.advanceTimersByTime(500 / walkway.speedFactor());
        arrivals.shift()?.();
        expect(walkway.carried()?.label).toBe('GROUP BY');
        expect(walkway.occupant(0, 'Agrupa')).toBeNull();
        vi.advanceTimersByTime(500 / walkway.speedFactor());
        arrivals.shift()?.();
        expect(walkway.occupant(0, 'Agrupa')).toBe('GROUP BY');
        expect(walkway.carried()).toBeNull();
        vi.advanceTimersByTime(500 / walkway.speedFactor());

        expect(destinations).toEqual([0, 2, 1, 3].map(spot => walkway.spotX(0, spot)));
        expect(walkway.busy()).toBe(false);
        expect(walkway.answers()[6]).toEqual(response);
        expect(answered).not.toHaveBeenCalled();
      } finally {
        walk.mockRestore();
        vi.useRealTimers();
      }
    });

    it('sends the crate a pedestal held back to the floor when another one goes on it', () => {
      renderMatching({ 6: { pairs: [{ left: 'GROUP BY', right: 'Agrupa' }] } });

      use(0);
      use(3);

      expect(answered.mock.calls.at(-1)?.[0]).toEqual({
        itemVersionId: 6,
        response: { pairs: [{ left: 'WHERE', right: 'Agrupa' }] },
      });
      expect(walkway.itemOnFloor(0, 'GROUP BY')).toBe(true);
    });

    it('takes a crate off its pedestal, leaving no answer when every pedestal is empty', () => {
      renderMatching({ 6: { pairs: [{ left: 'WHERE', right: 'Filtra' }] } });

      use(2);

      expect(walkway.carried()).toEqual({
        kind: 'item',
        question: 0,
        left: 'WHERE',
        label: 'WHERE',
      });
      expect(answered.mock.calls.at(-1)?.[0]).toEqual({ itemVersionId: 6, response: undefined });
    });

    it('does not put a plank or a crate of another question on a pedestal', () => {
      renderMatching();
      walkway.carried.set({ kind: 'plank', question: 0, gap: 0, option: 0, label: '404' });
      walkway.playerX.set(walkway.spotX(0, 2));

      expect(walkway.promptLabel()).toBe('Eso no va acá');
      use(2);
      expect(answered).not.toHaveBeenCalled();
    });

    it('in FORWARD_ONLY locks the question once every crate is on a pedestal', () => {
      renderMatching({}, 'FORWARD_ONLY');

      use(0);
      use(2);
      expect(walkway.isLocked(0)).toBe(false);
      use(1);
      use(4);

      expect(walkway.isLocked(0)).toBe(true);
    });
  });

  describe('in the pirate island, where the walkway has heights', () => {
    // At 640 × 360 px: the characters stand at 580, 1000 and 1420, on levels 0, 1 and 2;
    // the door is at 1840, on the ship's deck (level 0.5), which starts near 1741.
    const renderPirates = (): void => {
      render('FREE', {}, 'PIRATE_ISLAND');
      walkway.measure(640, 360);
    };

    it('stops at the wall of a higher platform', () => {
      renderPirates();
      walkway.playerX.set(700 + walkway.npcX(1) - 1000);

      walkway.onKeyDown(key('ArrowRight'));
      walkway.advance(1);
      walkway.onKeyUp(key('ArrowRight', 'keyup'));

      expect(walkway.playerX()).toBeCloseTo(790 - 0.5 + walkway.npcX(1) - 1000);
      expect(walkway.playerLevel()).toBe(0);
    });

    it('climbs the step with ↑ and then reaches the next character', () => {
      renderPirates();
      walkway.playerX.set(780 + walkway.npcX(1) - 1000);

      walkway.onKeyDown(key('ArrowUp'));
      walkway.advance(0.1);
      expect(walkway.playerMode()).toBe('climb');
      walkway.advance(0.2);
      walkway.advance(0.2);
      walkway.onKeyUp(key('ArrowUp', 'keyup'));

      expect(walkway.playerMode()).toBe('walk');
      expect(walkway.playerLevel()).toBe(1);
      expect(walkway.playerX()).toBeCloseTo(790 + 14 + walkway.npcX(1) - 1000);

      walkway.onKeyDown(key('ArrowRight'));
      walkway.advance(0.3);
      walkway.onKeyUp(key('ArrowRight', 'keyup'));

      expect(walkway.nearby()).toBe(1);
      expect(walkway.promptLabel()).toBe('Hablar (E)');
    });

    it('stands at the foot of the wall, too far from the character above to talk to it', () => {
      renderPirates();
      // The wall is 210 px from the character on the platform: no ground spot reaches it at 640 × 360.
      walkway.playerX.set(790 - 0.5 + walkway.npcX(1) - 1000);

      expect(walkway.playerLevel()).toBe(0);
      expect(walkway.grounded()).toBe(true);
      expect(Math.abs(walkway.playerX() - walkway.npcX(1))).toBeGreaterThan(TALK_RANGE);
      expect(walkway.nearby()).toBeNull();
      walkway.interact();
      expect(walkway.openIndex()).toBeNull();
    });

    it('falls off an edge and lands below, without a penalty', () => {
      renderPirates();
      walkway.playerX.set(900 + walkway.npcX(1) - 1000);
      walkway.playerLevel.set(1);

      walkway.onKeyDown(key('ArrowLeft'));
      walkway.advance(0.3);
      walkway.onKeyUp(key('ArrowLeft', 'keyup'));
      expect(walkway.playerMode()).toBe('fall');

      walkway.advance(0.5);
      expect(walkway.playerMode()).toBe('walk');
      expect(walkway.playerLevel()).toBe(0);
      expect(walkway.playerX()).toBeCloseTo(774 + walkway.npcX(1) - 1000);
    });

    it('interacts with the chest only while grounded on the shore', () => {
      renderPirates();
      walkway.measure(640, 200);
      walkway.playerX.set(walkway.doorX() - 30);
      walkway.playerLevel.set(1);
      expect(walkway.nearby()).toBeNull();
      walkway.interact();
      expect(walkway.confirmingExit()).toBe(false);
      walkway.playerLevel.set(0);
      expect(walkway.grounded()).toBe(true);
      expect(walkway.nearby()).toBe('door');
      walkway.interact();
      expect(walkway.confirmingExit()).toBe(true);
    });

    it('goToNext puts the player at the height of the next character', () => {
      renderPirates();

      walkway.goToNext();
      walkway.closeDialog();
      walkway.goToNext();

      expect(walkway.openIndex()).toBe(1);
      expect(walkway.playerLevel()).toBe(1);
      expect(walkway.playerMode()).toBe('walk');
    });

    it('keeps the camera on the ground while the player is at the start', () => {
      renderPirates();

      expect(walkway.cameraY()).toBe(0);
    });

    /** Puts the player at `x`, standing on the floor there. */
    const standAt = (x: number): void => {
      walkway.playerX.set(x);
      walkway.playerLevel.set(levelAt(walkway.terrain(), x));
    };

    /** How far the camera drops with the lowest floor in view at `level`: that floor stays on screen. */
    const keeping = (level: number): number =>
      sceneArt('PIRATE_ISLAND').floor + level * walkway.levelStep() - 6;

    it('drops the camera with the player on a high floor, so that floor sits at the normal ground height', () => {
      renderPirates();
      // At 200 px wide the view, with its look-ahead, is 300 px: it fits on the level-2 floor (1210 to 1630).
      walkway.measure(200, 360);
      standAt(1410 + walkway.npcX(2) - 1420);

      expect(walkway.cameraY()).toBeCloseTo(2 * walkway.levelStep());
    });

    it('drops less when a lower floor is in view, so that floor stays on the bottom of the screen', () => {
      renderPirates();
      walkway.measure(200, 360);
      // The view runs from 983 to 1283: level 1 on the left (up to 1210), level 2 on the right.
      standAt(1250 + walkway.npcX(2) - 1420);

      expect(walkway.cameraY()).toBeCloseTo(keeping(1));
      expect(walkway.cameraY()).toBeGreaterThan(walkway.levelStep());
      expect(walkway.cameraY()).toBeLessThan(2 * walkway.levelStep());
    });

    it('starts to drop less before the lower floor is in view, because the camera looks past each edge', () => {
      renderPirates();
      walkway.measure(200, 360);
      // The screen shows only level 2 (from 1230), but its 50 px look-ahead reaches the level-1 floor.
      standAt(1230 + 200 / 3 + walkway.npcX(2) - 1420);

      expect(walkway.cameraY()).toBeCloseTo(keeping(1));
    });

    it('does not drop under the player: on the ground it stays at 0 with a high floor in view', () => {
      renderPirates();
      walkway.measure(200, 360);
      standAt(1000);
      walkway.playerLevel.set(0);

      expect(walkway.cameraY()).toBe(0);
    });

    it("keeps the camera down on the ship's deck, half a level up, so the sea stays in sight", () => {
      renderPirates();
      walkway.playerX.set(walkway.doorX());
      walkway.playerLevel.set(0.5);

      expect(walkway.cameraY()).toBe(0);
    });

    it('moves the world and its layers with the camera, through the style translate', () => {
      const host = render('FREE', {}, 'PIRATE_ISLAND');
      walkway.measure(200, 360);
      standAt(1410 + walkway.npcX(2) - 1420);
      fixture.detectChanges();

      const world = host.querySelector<HTMLElement>('.world');
      const layer = host.querySelector<HTMLElement>('.layer');
      const depth = sceneArt('PIRATE_ISLAND').layers[0].depth;
      expect(world?.style.translate).toBe(`0 ${walkway.cameraY()}cqh`);
      expect(layer?.style.translate).toBe(`0 ${walkway.cameraY() * depth}cqh`);
    });

    it('keeps the camera on the ground in the meadow, which has no terrain', () => {
      render();

      walkway.playerX.set(START_X);
      expect(walkway.cameraY()).toBe(0);
      walkway.playerX.set(walkway.doorX());
      expect(walkway.cameraY()).toBe(0);
    });
  });

  describe('the touch controls', () => {
    it('names each icon-only control with a translated aria-label (AGENTS rule 13)', () => {
      const host = render('FREE', {}, 'PIRATE_ISLAND');
      const icons = Array.from(
        host.querySelectorAll<HTMLButtonElement>('.touch-controls button'),
      ).filter(button => ['◀', '▶', '▲', '▼'].includes(button.textContent.trim()));

      expect(icons.length).toBe(4);
      for (const icon of icons) expect(icon.getAttribute('aria-label')).toBeTruthy();
    });
  });

  describe('drawing the heights, the ship and the seals', () => {
    it('draws the platforms, ladders and shore chest without the old ship helm or exit door', () => {
      const host = render('FREE', {}, 'PIRATE_ISLAND');

      expect(host.querySelectorAll('.platform').length).toBeGreaterThan(0);
      expect(host.querySelectorAll('.ladder').length).toBeGreaterThan(0);
      expect(host.querySelectorAll('app-arcade-pirate-finale .chest').length).toBe(1);
      expect(host.querySelectorAll('.helm').length).toBe(0);
      expect(host.querySelectorAll('.door:not(.choice-door)').length).toBe(0);
    });

    it('uses only lunar subsurface beneath the top of elevated space platforms', () => {
      const host = render('FREE', {}, 'SPACE');
      const platform = host.querySelector<HTMLElement>('.platform.lunar-platform');
      const top = platform?.querySelector<HTMLElement>('.platform-top');

      expect(platform?.style.backgroundImage).toContain('lunar-ground-fill.png');
      expect(platform?.style.backgroundSize).toBe('auto 100%');
      expect(top?.style.backgroundImage).toContain('lunar-ground-pixel.png');
    });

    it('draws no platform nor ladder, and the wooden exit door, in a scene without heights', () => {
      const host = render();

      expect(host.querySelectorAll('.platform').length).toBe(0);
      expect(host.querySelectorAll('.ladder').length).toBe(0);
      expect(host.querySelectorAll('.door:not(.choice-door)').length).toBe(1);
    });

    for (const world of ROADMAP_WORLDS) {
      it(`does not render floating answer flags or dots in ${world}`, () => {
        const host = render('FREE', { 7: 'a', 9: 'b' }, world);
        expect(host.querySelector('div.seals')).toBeNull();
        expect(host.querySelector('.seal')).toBeNull();
      });
    }

    it('climbs while the ▲ button is held, only in a scene with heights', () => {
      const host = render('FREE', {}, 'PIRATE_ISLAND');
      const buttons = Array.from(
        host.querySelectorAll<HTMLButtonElement>('.touch-controls button'),
      );
      const up = buttons.find(button => button.textContent?.trim() === '▲');

      up?.dispatchEvent(new Event('pointerdown'));
      expect(walkway.climb()).toBe(1);
      up?.dispatchEvent(new Event('pointerup'));
      expect(walkway.climb()).toBe(0);
    });

    it('has no ▲ or ▼ button in a scene without heights', () => {
      const host = render();

      expect(host.querySelectorAll('.touch-controls button').length).toBe(3);
    });
  });

  describe('with the pirate art on the mechanics', () => {
    const multipleChoice: StudentQuestion = {
      itemVersionId: 2,
      statement: '¿Qué puerto?',
      type: 'MULTIPLE_CHOICE',
      points: 0,
      payload: { options: ['80', '443', '21'] },
    };
    const ordering: StudentQuestion = {
      itemVersionId: 5,
      statement: 'Ordená los pasos',
      type: 'ORDERING',
      points: 0,
      payload: { items: ['push', 'add', 'commit', 'editar'] },
    };

    const renderIn = (
      question: StudentQuestion,
      world: RoadmapWorld | null,
      answers: Record<number, unknown> = {},
    ): HTMLElement => {
      fixture = TestBed.createComponent(ArcadeWalkwayComponent);
      fixture.componentRef.setInput('questions', [question]);
      fixture.componentRef.setInput('answers', answers);
      fixture.componentRef.setInput('world', world);
      fixture.componentRef.setInput('sceneOverride', world === null ? FLAT_SCENE : null);
      fixture.detectChanges();
      walkway = fixture.componentInstance;
      return fixture.nativeElement as HTMLElement;
    };

    for (const world of [
      'MEADOW',
      'PIRATE_ISLAND',
      'JAPAN',
      'LAVA',
      'SNOW',
      'CYBERPUNK',
      'DESERT',
      'CEMETERY',
      'ZOMBIE',
      'SPACE',
    ] as const) {
      it(`uses one checkpoint for a mixed CLOZE in autopilot on ${world}`, () => {
        vi.spyOn(HTMLMediaElement.prototype, 'play').mockResolvedValue(undefined);
        vi.spyOn(HTMLMediaElement.prototype, 'pause').mockReturnValue(undefined);
        const question: StudentQuestion = {
          itemVersionId: 42,
          statement: 'Complete',
          type: 'CLOZE',
          points: 10,
          payload: {
            text: '___ ___ ___',
            blanks: [
              { type: 'TRUE_FALSE', payload: {} },
              { type: 'NUMERIC', payload: {} },
              { type: 'SHORT_ANSWER', payload: {} },
            ],
          },
        };
        fixture = TestBed.createComponent(ArcadeWalkwayComponent);
        fixture.componentRef.setInput('questions', [question]);
        fixture.componentRef.setInput('world', world);
        fixture.componentRef.setInput('autopilot', true);
        fixture.detectChanges();
        walkway = fixture.componentInstance;
        const host = fixture.nativeElement as HTMLElement;
        expect(walkway.stations()[0]?.spots).toEqual([]);
        expect(
          host.querySelectorAll(
            '.choice-door, .japan-checkpoint, .lava-checkpoint, .snow-checkpoint, .cyberpunk-checkpoint',
          ).length,
        ).toBe(1);
        expect(host.querySelectorAll('.desk').length).toBe(0);
        fixture.componentRef.setInput('answers', {
          42: { blanks: [{ index: 0, response: { value: false } }] },
        });
        fixture.detectChanges();
        expect(walkway.isAnswered(42)).toBe(false);
        const checkpoint = host.querySelector(
          '.choice-door, .japan-checkpoint, .lava-checkpoint, .snow-checkpoint, .cyberpunk-checkpoint',
        )!;
        expect(checkpoint.matches('.chosen') || !!checkpoint.querySelector('.active')).toBe(true);
        const replay = walkway as unknown as {
          desertCheckpointX: (index: number) => number;
          answerStops: (index: number) => number[];
        };
        expect(replay.answerStops(0)).toContain(replay.desertCheckpointX(0));
      });
    }

    it('draws the single chest open once an option is chosen', () => {
      const host = renderIn(multipleChoice, 'PIRATE_ISLAND', { 2: { selectedIndex: 1 } });
      const doors = Array.from(host.querySelectorAll<HTMLElement>('.choice-door'));

      expect(doors.length).toBe(1);
      expect(doors[0].classList.contains('skinned')).toBe(true);
      expect(doors[0].style.backgroundImage).toContain('chest-open.png');
    });

    it('draws the single chest closed while nothing is answered', () => {
      const host = renderIn(multipleChoice, 'PIRATE_ISLAND');
      const doors = Array.from(host.querySelectorAll<HTMLElement>('.choice-door'));

      expect(doors.length).toBe(1);
      expect(doors[0].style.backgroundImage).toContain('chest-closed.png');
    });

    it('places a Japan shrine after choice and ordering mechanics without a chest', () => {
      for (const question of [multipleChoice, ordering]) {
        const host = renderIn(question, 'JAPAN');
        expect(host.querySelectorAll('.japan-checkpoint').length).toBe(1);
        expect(host.querySelector('.japan-checkpoint .active')).toBeNull();
        expect(host.querySelector('.choice-door')).toBeNull();
        const geometry = walkway as unknown as { desertCheckpointX: (index: number) => number };
        const last = walkway.stations()[0]!.spots.length - 1;
        expect(geometry.desertCheckpointX(0)).toBeGreaterThan(walkway.spotX(0, last));
      }
    });

    it('places a cyberpunk beacon after choice and ordering mechanics without a chest', () => {
      for (const question of [multipleChoice, ordering]) {
        const host = renderIn(question, 'CYBERPUNK');
        expect(host.querySelectorAll('.cyberpunk-checkpoint').length).toBe(1);
        expect(host.querySelector('.cyberpunk-checkpoint .active')).toBeNull();
        expect(host.querySelector('.choice-door')).toBeNull();
        const geometry = walkway as unknown as { desertCheckpointX: (index: number) => number };
        const last = walkway.stations()[0]!.spots.length - 1;
        expect(geometry.desertCheckpointX(0)).toBeGreaterThan(walkway.spotX(0, last));
      }
    });

    it('keeps an answered cyberpunk beacon active and visits it after replay', () => {
      const host = renderIn(multipleChoice, 'CYBERPUNK', { 2: { selectedIndex: 1 } });
      expect(host.querySelector('.cyberpunk-checkpoint .active')).not.toBeNull();
      const replay = walkway as unknown as {
        desertCheckpointX: (index: number) => number;
        answerStops: (index: number) => number[];
      };
      expect(replay.answerStops(0)).toContain(replay.desertCheckpointX(0));
    });

    for (const scene of ['JAPAN', 'CYBERPUNK', 'SNOW', 'LAVA'] as const) {
      it(`walks directly to the ${scene} checkpoint without stopping at the hidden choice`, () => {
        renderIn(multipleChoice, scene, { 2: { selectedIndex: 1 } });
        const replay = walkway as unknown as {
          desertCheckpointX: (index: number) => number;
          answerStops: (index: number) => number[];
        };
        expect(replay.answerStops(0)).toEqual([replay.desertCheckpointX(0)]);
      });
    }

    it('places a lava volcano after choice and ordering mechanics without a chest', () => {
      for (const question of [multipleChoice, ordering]) {
        const host = renderIn(question, 'LAVA');
        expect(host.querySelectorAll('.lava-checkpoint').length).toBe(1);
        expect(host.querySelector('.lava-checkpoint .active')).toBeNull();
        expect(host.querySelector('.choice-door')).toBeNull();
        const geometry = walkway as unknown as { desertCheckpointX: (index: number) => number };
        const last = walkway.stations()[0]!.spots.length - 1;
        expect(geometry.desertCheckpointX(0)).toBeGreaterThan(walkway.spotX(0, last));
      }
    });

    it('draws the lava base ground with rock while retaining the existing terrain', () => {
      const host = renderIn(multipleChoice, 'LAVA');
      fixture.componentRef.setInput('questions', [multipleChoice, ordering]);
      fixture.detectChanges();
      const ground = host.querySelector<HTMLElement>('.lava-ground');
      expect(ground).not.toBeNull();
      expect(ground?.style.width).toBe(`${walkway.doorX()}px`);
      expect(host.querySelector('.lava-floor-layer')).not.toBeNull();
      expect(host.querySelector<HTMLElement>('.lava-finale-sea')?.style.left).toBe(
        `${walkway.doorX()}px`,
      );
      expect(walkway.terrain().segments.some(segment => segment.level > 0)).toBe(true);
      expect(host.querySelector('.ladder')).not.toBeNull();
      expect(renderIn(multipleChoice, 'SNOW').querySelector('.lava-ground')).toBeNull();
    });

    it('restores a previously answered lava checkpoint without replaying its eruption', () => {
      const host = renderIn(multipleChoice, 'LAVA', { 2: { selectedIndex: 1 } });
      expect(host.querySelector('.lava-checkpoint .active')).not.toBeNull();
      expect(host.querySelector('.lava-checkpoint .activating')).toBeNull();
    });

    it('places a snow lantern after choice and ordering mechanics, without a chest', () => {
      for (const question of [multipleChoice, ordering]) {
        const host = renderIn(question, 'SNOW');
        expect(host.querySelectorAll('.snow-checkpoint').length).toBe(1);
        expect(host.querySelector('.snow-checkpoint .active')).toBeNull();
        expect(host.querySelector('.choice-door')).toBeNull();
        const geometry = walkway as unknown as { desertCheckpointX: (index: number) => number };
        const last = walkway.stations()[0]!.spots.length - 1;
        expect(geometry.desertCheckpointX(0)).toBeGreaterThan(walkway.spotX(0, last));
      }
    });

    it('keeps a previously answered snow lantern lit', () => {
      const host = renderIn(multipleChoice, 'SNOW', { 2: { selectedIndex: 1 } });
      expect(host.querySelector('.snow-checkpoint .active')).not.toBeNull();
      expect(host.querySelector('.snow-checkpoint .activating')).toBeNull();
    });

    it('keeps a previously answered Japan shrine active and visits it after replay', () => {
      const host = renderIn(multipleChoice, 'JAPAN', { 2: { selectedIndex: 1 } });
      expect(host.querySelector('.japan-checkpoint .active')).not.toBeNull();
      const replay = walkway as unknown as {
        desertCheckpointX: (index: number) => number;
        answerStops: (index: number) => number[];
      };
      expect(replay.answerStops(0)).toContain(replay.desertCheckpointX(0));
    });

    it('places Japan shrines in the gap between the buildings across viewport sizes', () => {
      renderIn(multipleChoice, 'JAPAN');
      const geometry = walkway as unknown as { desertCheckpointX: (index: number) => number };
      for (const height of [240, 360, 640]) {
        walkway.viewportHeight.set(height);
        const x = geometry.desertCheckpointX(0);
        expect(x % ((height * 353) / 180)).toBeCloseTo((height * 166) / 180);
        const last = walkway.stations()[0]!.spots.length - 1;
        expect(x).toBeGreaterThan(walkway.spotX(0, last));
      }
    });

    it('shows the meadow flower bud before answering and the bloom after answering', () => {
      const pending = renderIn(multipleChoice, 'MEADOW');
      expect(
        pending
          .querySelector<HTMLElement>('.choice-door')
          ?.style.getPropertyValue('--checkpoint-art'),
      ).toContain('flower-checkpoint-bud.png');

      const answered = renderIn(multipleChoice, 'MEADOW', { 2: { selectedIndex: 1 } });
      expect(
        answered
          .querySelector<HTMLElement>('.choice-door')
          ?.style.getPropertyValue('--checkpoint-art'),
      ).toContain('flower-checkpoint-bloom.png');
    });

    it('shows the desert obelisk before and after answering', () => {
      const pending = renderIn(multipleChoice, 'DESERT');
      expect(pending.querySelector<HTMLElement>('.choice-door')?.style.backgroundImage).toContain(
        'obelisk-pending.png',
      );
      const answered = renderIn(multipleChoice, 'DESERT', { 2: { selectedIndex: 1 } });
      expect(answered.querySelector<HTMLElement>('.choice-door')?.style.backgroundImage).toContain(
        'obelisk-answered.png',
      );
    });

    it('adds a pirate chest after bridge and matching mechanics without duplicating choice chests', () => {
      const bridge: StudentQuestion = {
        itemVersionId: 4,
        statement: 'Complete',
        type: 'MISSING_WORD',
        points: 0,
        payload: { text: 'Complete ___.', gaps: [{ options: ['A', 'B'] }] },
      };
      const matching: StudentQuestion = {
        itemVersionId: 6,
        statement: 'Match',
        type: 'MATCHING',
        points: 0,
        payload: { left: ['A', 'B'], right: ['1', '2'] },
      };
      for (const question of [bridge, matching]) {
        const host = renderIn(question, 'PIRATE_ISLAND');
        expect(host.querySelectorAll('.choice-door').length).toBe(1);
        expect(host.querySelector<HTMLElement>('.choice-door')?.style.backgroundImage).toContain(
          'chest-closed.png',
        );
        const geometry = walkway as unknown as { desertCheckpointX: (index: number) => number };
        const last = walkway.stations()[0]!.spots.length - 1;
        expect(geometry.desertCheckpointX(0)).toBeGreaterThan(walkway.spotX(0, last));
      }
      expect(
        renderIn(multipleChoice, 'PIRATE_ISLAND').querySelectorAll('.choice-door').length,
      ).toBe(1);
    });

    it('opens the pirate chest after replaying a bridge answer', () => {
      const bridge: StudentQuestion = {
        itemVersionId: 4,
        statement: 'Complete',
        type: 'MISSING_WORD',
        points: 0,
        payload: { text: 'Complete ___.', gaps: [{ options: ['A', 'B'] }] },
      };
      renderIn(bridge, 'PIRATE_ISLAND', { 4: { selectedIndexes: [0] } });
      const replay = walkway as unknown as {
        desertCheckpointX: (index: number) => number;
        answerStops: (index: number) => number[];
      };
      expect(replay.answerStops(0)).toContain(replay.desertCheckpointX(0));
    });

    it('reserves a landing for the desert checkpoint after the whole bridge', () => {
      const bridge: StudentQuestion = {
        itemVersionId: 4,
        statement: 'Complete',
        type: 'MISSING_WORD',
        points: 0,
        payload: { text: 'Complete ___.', gaps: [{ options: ['A', 'B'] }] },
      };
      renderIn(bridge, 'DESERT');
      const geometry = walkway as unknown as { desertCheckpointX: (index: number) => number };
      const checkpoint = geometry.desertCheckpointX(0);
      const hole = walkway.stations()[0]!.spots.findIndex(spot => spot.kind === 'hole');
      const bridgeEnd = walkway.spotX(0, hole) + walkway.bridgeWidth() / 2;
      expect(checkpoint).toBeGreaterThan(bridgeEnd + walkway.spotGap() / 2);
      const platform = walkway
        .terrain()
        .segments.find(segment => segment.from <= checkpoint && checkpoint < segment.to)!;
      expect(platform.to - checkpoint).toBeGreaterThan(walkway.ladderPx());
    });

    it('visits the new desert checkpoint after replaying an answered question', () => {
      const question: StudentQuestion = {
        itemVersionId: 77,
        statement: 'Explain',
        type: 'OPEN_ANSWER',
        points: 0,
        payload: {},
      };
      renderIn(question, 'DESERT', { 77: { answer: 'Text' } });
      const replay = walkway as unknown as {
        desertCheckpointX: (index: number) => number;
        answerStops: (index: number) => number[];
      };
      expect(replay.answerStops(0)).toContain(replay.desertCheckpointX(0));
    });

    it('lights a new desert checkpoint only when the replay reaches it', () => {
      const question: StudentQuestion = {
        itemVersionId: 77,
        statement: 'Explain',
        type: 'OPEN_ANSWER',
        points: 0,
        payload: {},
      };
      const host = renderIn(question, 'DESERT', { 77: { answer: 'Text' } });
      const replay = walkway as unknown as {
        setChestsUnopened: (index: number, unopened: boolean) => void;
        enactAnswer: (index: number, then: () => void) => void;
        autoWalkTo: (x: number, arrive: () => void) => void;
      };
      let arrive = vi.fn();
      vi.spyOn(replay, 'autoWalkTo').mockImplementation((_x, callback) => {
        arrive = vi.fn(callback);
      });
      replay.setChestsUnopened(0, true);
      replay.enactAnswer(0, vi.fn());
      fixture.detectChanges();
      expect(host.querySelector('.desert-checkpoint')?.classList.contains('chosen')).toBe(false);
      arrive();
      fixture.detectChanges();
      expect(host.querySelector('.desert-checkpoint')?.classList.contains('chosen')).toBe(true);
    });

    it('visits the desert obelisk after replaying an ordering answer', () => {
      renderIn(ordering, 'DESERT', { 5: { orderedIndexes: [0, 1, 2, 3] } });
      const replay = walkway as unknown as { answerStops: (index: number) => number[] };
      const altar = walkway.stations()[0]!.spots.findIndex(spot => spot.kind === 'altar');
      expect(replay.answerStops(0).at(-1)).toBe(walkway.spotX(0, altar));
    });

    it('uses soil for the cemetery platform body and scales down the pet', () => {
      const cemetery = sceneArt('CEMETERY');
      expect(cemetery.terrain?.platformFill).toContain('platform-soil.svg');
      expect(cemetery.terrain?.platformLeft).toContain('platform-soil.svg');
      expect(cemetery.terrain?.platformRight).toContain('platform-soil.svg');
      expect(cemetery.petSize).toBeLessThan(28);
    });

    for (const world of ROADMAP_WORLDS) {
      it(`allows toggling the selected answer without a clear button in ${world}`, () => {
        const host = renderIn(multipleChoice, world, { 2: { selectedIndex: 1 } });
        fixture.componentRef.setInput('autopilot', true);
        walkway.openIndex.set(0);
        fixture.detectChanges();
        const answer = host.querySelector('app-theory-question-answer');
        expect(answer?.textContent).not.toContain('Quitar respuesta');
        const selected = answer?.querySelector<HTMLInputElement>('input[type="radio"]:checked');
        expect(selected).not.toBeNull();
        selected?.dispatchEvent(
          new KeyboardEvent('keydown', { key: ' ', bubbles: true, cancelable: true }),
        );
        fixture.detectChanges();
        expect(answer?.textContent).not.toContain('Quitar respuesta');
      });
    }

    it('leaves 15% more space than the previous zombie checkpoint spacing', () => {
      renderIn(multipleChoice, 'CEMETERY');
      const doorDistance = walkway.spotX(0, 0) - walkway.npcX(0);
      renderIn(multipleChoice, 'ZOMBIE');
      expect(walkway.spotX(0, 0) - walkway.npcX(0)).toBeCloseTo(doorDistance * 1.15 * 1.15 * 1.15);

      const question: StudentQuestion = {
        itemVersionId: 77,
        statement: 'Explain',
        type: 'OPEN_ANSWER',
        points: 0,
        payload: {},
      };
      renderIn(question, 'CEMETERY');
      let geometry = walkway as unknown as { desertCheckpointX: (index: number) => number };
      const scenicDistance = geometry.desertCheckpointX(0) - walkway.npcX(0);
      renderIn(question, 'ZOMBIE');
      geometry = walkway as unknown as { desertCheckpointX: (index: number) => number };
      expect(geometry.desertCheckpointX(0) - walkway.npcX(0)).toBeCloseTo(
        scenicDistance * 1.15 * 1.15 * 1.15,
      );
    });

    it('shows a lunar flag for space questions and marks it when answered', () => {
      const pending = renderIn(multipleChoice, 'SPACE');
      const flag = pending.querySelector<HTMLElement>('.space-checkpoint');
      expect(flag?.style.getPropertyValue('--space-flag')).toContain('handshake-flag.png');
      expect(flag?.classList.contains('chosen')).toBe(false);
      const answered = renderIn(multipleChoice, 'SPACE', { 2: { selectedIndex: 1 } });
      expect(answered.querySelector('.space-checkpoint')?.classList.contains('chosen')).toBe(true);
    });

    it('places a lunar flag after an open answer', () => {
      const question: StudentQuestion = {
        itemVersionId: 77,
        statement: 'Explain',
        type: 'OPEN_ANSWER',
        points: 0,
        payload: {},
      };
      const host = renderIn(question, 'SPACE');
      expect(host.querySelector('.space-checkpoint')).not.toBeNull();
    });

    it('shows the zombie quarantine checkpoint in pending and answered states', () => {
      const pending = renderIn(multipleChoice, 'ZOMBIE');
      expect(
        pending.querySelector<HTMLElement>('.zombie-checkpoint')?.style.backgroundImage,
      ).toContain('quarantine-pending.png');
      const answered = renderIn(multipleChoice, 'ZOMBIE', { 2: { selectedIndex: 1 } });
      expect(
        answered.querySelector<HTMLElement>('.zombie-checkpoint')?.style.backgroundImage,
      ).toContain('quarantine-answered.png');
    });

    it('places a zombie checkpoint after an open answer', () => {
      const question: StudentQuestion = {
        itemVersionId: 77,
        statement: 'Explain',
        type: 'OPEN_ANSWER',
        points: 0,
        payload: {},
      };
      const host = renderIn(question, 'ZOMBIE', { 77: { answer: 'Text' } });
      const replay = walkway as unknown as {
        desertCheckpointX: (index: number) => number;
        answerStops: (index: number) => number[];
      };
      expect(host.querySelector('.zombie-checkpoint')).not.toBeNull();
      expect(replay.answerStops(0)).toContain(replay.desertCheckpointX(0));
    });
    it('shows the cemetery tombstone in pending and answered states', () => {
      const pending = renderIn(multipleChoice, 'CEMETERY');
      expect(
        pending.querySelector<HTMLElement>('.cemetery-checkpoint')?.style.backgroundImage,
      ).toContain('tombstone-pending.svg');
      const answered = renderIn(multipleChoice, 'CEMETERY', { 2: { selectedIndex: 1 } });
      expect(
        answered.querySelector<HTMLElement>('.cemetery-checkpoint')?.style.backgroundImage,
      ).toContain('tombstone-lit.svg');
    });

    it('visits the cemetery checkpoint after a question without an answer object', () => {
      const question: StudentQuestion = {
        itemVersionId: 77,
        statement: 'Explain',
        type: 'OPEN_ANSWER',
        points: 0,
        payload: {},
      };
      const host = renderIn(question, 'CEMETERY', { 77: { answer: 'Text' } });
      const replay = walkway as unknown as {
        desertCheckpointX: (index: number) => number;
        answerStops: (index: number) => number[];
      };
      expect(host.querySelector('.cemetery-checkpoint')).not.toBeNull();
      expect(replay.answerStops(0)).toContain(replay.desertCheckpointX(0));
    });

    it('replaces the cemetery ordering altar with the tombstone', () => {
      const host = renderIn(ordering, 'CEMETERY', { 5: { orderedIndexes: [0, 1, 2, 3] } });
      const replay = walkway as unknown as { answerStops: (index: number) => number[] };
      const altar = walkway.stations()[0]!.spots.findIndex(spot => spot.kind === 'altar');
      expect(host.querySelector('.altar')).toBeNull();
      expect(host.querySelector('.cemetery-checkpoint')).not.toBeNull();
      expect(replay.answerStops(0).at(-1)).toBe(walkway.spotX(0, altar));
    });

    it('uses an obelisk in place of the ordering altar', () => {
      const host = renderIn(ordering, 'DESERT');
      expect(host.querySelector('.altar')).toBeNull();
      expect(host.querySelector('.desert-checkpoint')).not.toBeNull();
    });

    it('shows a desert checkpoint for questions without an answer object', () => {
      const question: StudentQuestion = {
        itemVersionId: 77,
        statement: 'Explicá tu respuesta',
        type: 'OPEN_ANSWER',
        points: 0,
        payload: {},
      };
      const pending = renderIn(question, 'DESERT');
      expect(
        pending.querySelector<HTMLElement>('.desert-checkpoint')?.style.backgroundImage,
      ).toContain('obelisk-pending.png');
      const answered = renderIn(question, 'DESERT', { 77: { answer: 'Texto' } });
      expect(
        answered.querySelector<HTMLElement>('.desert-checkpoint')?.style.backgroundImage,
      ).toContain('obelisk-answered.png');
    });

    for (const [type, payload] of [
      ['SHORT_ANSWER', {}],
      ['NUMERIC', {}],
      ['MATCHING', { left: ['A', 'B'], right: ['1', '2'] }],
      ['MISSING_WORD', { text: 'Completa ___', gaps: [{ options: ['A', 'B'] }] }],
      ['CLOZE', { text: 'Completa ___', blanks: [{ type: 'NUMERIC', payload: {} }] }],
    ] as const) {
      it(`draws a desert checkpoint for ${type}`, () => {
        const host = renderIn(
          { itemVersionId: 78, statement: 'Pregunta', type, points: 0, payload },
          'DESERT',
        );
        expect(host.querySelector('.desert-checkpoint')).not.toBeNull();
      });
    }

    it('draws each scroll as a bottle and the altar as an anchor', () => {
      const host = renderIn(ordering, 'PIRATE_ISLAND');

      expect(host.querySelector<HTMLElement>('.scroll')?.style.backgroundImage).toContain(
        'bottle.png',
      );
      expect(host.querySelector<HTMLElement>('.altar')?.style.backgroundImage).toContain(
        'anchor.png',
      );
    });

    it('keeps the CSS drawing in a scene without art on the mechanics', () => {
      const host = renderIn(multipleChoice, null, { 2: { selectedIndex: 1 } });

      expect(host.querySelectorAll('.choice-door').length).toBe(1);
      expect(host.querySelectorAll('.skinned').length).toBe(0);
    });
  });

  describe('the grade and the tour back (HU74)', () => {
    const graded: Record<number, QuestionOutcome> = { 7: 'correct', 8: 'partial', 9: 'incorrect' };
    // Two right answers and a partial one: the sign counts only the right ones.
    const signed: Record<number, QuestionOutcome> = { 7: 'correct', 8: 'partial', 9: 'correct' };
    const originalMatchMedia = window.matchMedia;

    /** Shows the walkway submitted, with the outcome of each question. */
    const renderGraded = (
      outcomes: Record<number, QuestionOutcome> | null,
      world: RoadmapWorld | null = null,
    ): HTMLElement => {
      const host = render('FREE', {}, world);
      fixture.componentRef.setInput('submitted', true);
      fixture.componentRef.setInput('outcomes', outcomes);
      // The effect that starts the tour runs in the first pass; its signals show in the second.
      fixture.detectChanges();
      fixture.detectChanges();
      return host;
    };

    /** The text of every bubble, in order. */
    const bubbles = (host: HTMLElement): string[] =>
      Array.from(host.querySelectorAll('.bubble'), bubble => bubble.textContent?.trim() ?? '');

    /** Makes the browser report the reduced motion preference, or not. */
    const setReducedMotion = (reduced: boolean): void => {
      window.matchMedia = vi.fn().mockReturnValue({ matches: reduced });
    };

    /**
     * Replaces the animation frames with a queue that the test runs by hand. Angular
     * queues frames too, so cancelling takes them out by id, as the browser does.
     */
    const queueFrames = (): Map<number, FrameRequestCallback> => {
      const frames = new Map<number, FrameRequestCallback>();
      let lastId = 0;
      vi.stubGlobal('requestAnimationFrame', (callback: FrameRequestCallback) => {
        lastId += 1;
        frames.set(lastId, callback);
        return lastId;
      });
      vi.stubGlobal('cancelAnimationFrame', (id: number) => frames.delete(id));
      return frames;
    };

    /** Runs the oldest queued frame at `time`, in ms; false when the queue is empty. */
    const runFrame = (frames: Map<number, FrameRequestCallback>, time: number): boolean => {
      const oldest = frames.keys().next();
      if (oldest.done) {
        return false;
      }
      const callback = frames.get(oldest.value);
      frames.delete(oldest.value);
      callback?.(time);
      return true;
    };

    afterEach(() => {
      window.matchMedia = originalMatchMedia;
      vi.unstubAllGlobals();
    });

    for (const pendingIndex of [10, 11]) {
      it(`returns from submission to unanswered Japan question ${pendingIndex + 1} without a ladder loop`, () => {
        setReducedMotion(false);
        const frames = queueFrames();
        render('FREE', {}, 'JAPAN');
        const longRun = Array.from({ length: 16 }, (_, index) => ({
          ...questions[0],
          itemVersionId: 100 + index,
        }));
        fixture.componentRef.setInput('questions', longRun);
        fixture.componentRef.setInput(
          'answers',
          Object.fromEntries(
            longRun
              .slice(0, pendingIndex)
              .map(question => [question.itemVersionId, { selectedIndexes: [0] }]),
          ),
        );
        fixture.componentRef.setInput('interactive', false);
        fixture.detectChanges();
        walkway.measure(1000, 600);
        walkway.playerX.set(walkway.doorX());
        walkway.playerLevel.set(levelAt(walkway.terrain(), walkway.doorX()));
        fixture.componentRef.setInput('autopilot', true);
        walkway.confirmingExit.set(true);
        walkway.cancelExit();

        let now = performance.now();
        for (let frame = 0; walkway.openIndex() === null && frame < 2000; frame++) {
          now += 50;
          runFrame(frames, now);
        }
        expect(walkway.confirmingExit()).toBe(false);
        expect(walkway.openIndex()).toBe(pendingIndex);
        expect(walkway.playerMode()).toBe('walk');
        expect(walkway.grounded()).toBe(true);
      });
    }

    it('shows no outcome before the grade: no ✗ nor ½, every bubble a question mark', () => {
      const host = render();

      expect(bubbles(host)).toEqual(['?', '?', '?']);
      expect(host.querySelector('.bubble.incorrect, .bubble.partial')).toBeNull();
      expect(walkway.tourX()).toBeNull();
    });

    it('shows no outcome when submitted without outcomes, so no ✗ nor ½ either', () => {
      const host = renderGraded(null);

      expect(bubbles(host)).toEqual(['?', '?', '?']);
      expect(host.querySelector('.bubble.incorrect, .bubble.partial')).toBeNull();
    });

    it('reveals every outcome at once under reduced motion, each in its color and name', () => {
      setReducedMotion(true);
      const host = renderGraded(graded);

      expect(bubbles(host)).toEqual(['✓', '½', '✗']);
      expect(host.querySelector('.bubble.correct')).not.toBeNull();
      expect(host.querySelector('.bubble.partial')).not.toBeNull();
      expect(host.querySelector('.bubble.incorrect')).not.toBeNull();
      expect(host.querySelectorAll('.bubble')[1].getAttribute('aria-label')).toBe(
        'Pregunta 2: parcial',
      );
      expect(walkway.tourDone()).toBe(true);
      expect(walkway.busy()).toBe(false);
    });

    it('makes only the character of a right answer cheer, once its outcome shows', () => {
      setReducedMotion(true);
      const host = renderGraded(graded);
      const npcs = host.querySelectorAll('.npc');

      expect(npcs[0].classList.contains('cheer')).toBe(true);
      expect(npcs[1].classList.contains('cheer')).toBe(false);
      expect(npcs[2].classList.contains('cheer')).toBe(false);
    });

    it('makes the character of a wrong answer shake, and only that one', () => {
      setReducedMotion(true);
      const host = renderGraded(graded);
      const npcs = host.querySelectorAll('.npc');

      expect(npcs[0].classList.contains('shake')).toBe(false);
      expect(npcs[1].classList.contains('shake')).toBe(false);
      expect(npcs[2].classList.contains('shake')).toBe(true);
    });

    it('makes the player cheer when every graded answer is right, and shake when all are wrong', () => {
      setReducedMotion(true);
      const host = renderGraded({ 7: 'correct', 8: 'correct', 9: 'correct' });
      const player = host.querySelector('.player');

      expect(walkway.playerReaction()).toBe('cheer');
      expect(player?.classList.contains('cheer')).toBe(true);

      fixture.componentRef.setInput('outcomes', { 7: 'incorrect', 8: 'incorrect', 9: 'penalized' });
      fixture.detectChanges();

      expect(walkway.playerReaction()).toBe('shake');
      expect(player?.classList.contains('shake')).toBe(true);
    });

    it('leaves the player still with mixed or pending results: the characters say it one by one', () => {
      setReducedMotion(true);
      renderGraded(graded);

      expect(walkway.playerReaction()).toBeNull();

      fixture.componentRef.setInput('outcomes', { 7: 'pending', 8: 'pending', 9: 'pending' });
      fixture.detectChanges();

      expect(walkway.playerReaction()).toBeNull();
    });

    it('shows no mark of right or wrong, no score, no grade and no review when the professor hides the correction', () => {
      setReducedMotion(true);
      const host = renderGraded(graded);
      fixture.componentRef.setInput('gradeLabel', '66,67 / 100');
      fixture.componentRef.setInput('correctionVisible', false);
      walkway.tourDone.set(true);
      fixture.detectChanges();

      expect(walkway.outcomeOf(0)).toBeNull();
      expect(bubbles(host).join(' ')).not.toMatch(/[✗½−]/);
      expect(host.querySelector('.actor.cheer, .actor.shake')).toBeNull();
      expect(host.querySelector('.tour-status')?.textContent?.trim()).toBe(
        '¡Cuestionario completado!',
      );
      expect(host.querySelector('.finish-sign .finish-score')).toBeNull();
      expect(host.querySelector('.finish-sign .finish-grade')).toBeNull();
      expect(host.querySelector('.finish-sign .finish-detail')).toBeNull();
      expect(host.querySelector('.finish-sign .finish-back')).not.toBeNull();

      walkway.seeDetail();
      expect(walkway.reviewIndex()).toBeNull();

      fixture.componentRef.setInput('correctionVisible', true);
      fixture.detectChanges();
      expect(walkway.outcomeOf(0)).not.toBeNull();
      expect(host.querySelector('.tour-status')?.textContent).toContain('1 de 3 correctas');
      expect(host.querySelector('.finish-sign .finish-grade')?.textContent).toContain(
        'Nota 66,67 / 100',
      );
      expect(host.querySelector('.finish-sign .finish-detail')).not.toBeNull();
      walkway.seeDetail();
      expect(walkway.reviewIndex()).toBe(0);
    });

    it('lets a failed attempt read its answers with the grade, but no mark, score or key', () => {
      setReducedMotion(true);
      const host = renderGraded(graded);
      fixture.componentRef.setInput('gradeLabel', '33,33 / 100');
      fixture.componentRef.setInput('correctionVisible', false);
      fixture.componentRef.setInput('submittedAnswersVisible', true);
      walkway.tourDone.set(true);
      fixture.detectChanges();

      expect(walkway.outcomeOf(0)).toBeNull();
      expect(bubbles(host).join(' ')).not.toMatch(/[✗½−]/);
      expect(host.querySelector('.finish-sign .finish-score')).toBeNull();
      expect(host.querySelector('.finish-sign .finish-grade')?.textContent).toContain(
        'Nota 33,33 / 100',
      );
      expect(host.querySelector('.finish-sign .finish-detail')).not.toBeNull();

      walkway.seeDetail();
      expect(walkway.reviewIndex()).toBe(0);
      expect(walkway.reviewView()?.status).not.toMatch(/Correcta|Incorrecta|Parcial|Pendiente/);
      expect(walkway.keyOf(walkway.questions()[0])).toBeUndefined();
    });

    it('moves the camera back to the start, revealing each answer as its character reaches the middle of the screen', () => {
      const frames = queueFrames();
      const host = render('FREE', {}, 'PIRATE_ISLAND');
      walkway.measure(640, 360);
      walkway.playerX.set(walkway.doorX());
      fixture.detectChanges();
      const start = walkway.cameraX();

      fixture.componentRef.setInput('submitted', true);
      fixture.componentRef.setInput('outcomes', graded);
      fixture.detectChanges();
      fixture.detectChanges();

      expect(start).toBeGreaterThan(0);
      expect(walkway.tourX()).toBe(start);
      expect(walkway.busy()).toBe(true);
      expect(frames.size).toBeGreaterThan(0);
      expect(walkway.revealed(0)).toBe(false);
      expect(host.querySelector('.tour-status')?.textContent).toContain('Mirá cómo te fue');

      const revealedOrder: number[] = [];
      let now = performance.now();
      for (let frame = 0; !walkway.tourDone() && frame < 2000; frame++) {
        now += 50;
        runFrame(frames, now);
        for (const index of [2, 1, 0]) {
          if (walkway.revealed(index) && !revealedOrder.includes(index)) {
            revealedOrder.push(index);
          }
        }
      }

      expect(walkway.tourDone()).toBe(true);
      expect(revealedOrder).toEqual([2, 1, 0]);
      expect(walkway.tourX()).toBeNull();
      expect(walkway.busy()).toBe(false);
      fixture.detectChanges();
      expect(host.querySelector('.tour-status')?.textContent).toContain(
        '¡Cuestionario completado! 1 de 3 correctas.',
      );
    });

    it('keeps the travel within 5 seconds and the stops within 6 seconds, however long the walkway is', () => {
      const frames = queueFrames();
      render();
      const longRun: StudentQuestion[] = Array.from(
        { length: 40 },
        (_, index): StudentQuestion => ({
          itemVersionId: 100 + index,
          statement: `Pregunta ${index}`,
          type: 'OPEN_ANSWER',
          points: 0,
          payload: {},
        }),
      );
      fixture.componentRef.setInput('questions', longRun);
      walkway.measure(640, 360);
      walkway.playerX.set(walkway.doorX());
      fixture.detectChanges();
      const start = walkway.cameraX();
      // At the speed of a short walkway this tour would take far more than 5 seconds.
      expect(start).toBeGreaterThan(3000);

      fixture.componentRef.setInput('submitted', true);
      fixture.componentRef.setInput('outcomes', {});
      fixture.detectChanges();
      fixture.detectChanges();

      // Each frame comes 50 ms after the last one. A frame where the camera does not move is a stop.
      let elapsed = 0;
      let stopped = 0;
      let previous = walkway.tourX();
      for (let frame = 0; !walkway.tourDone() && frame < 2000; frame++) {
        elapsed += 50;
        runFrame(frames, performance.now() + elapsed);
        const camera = walkway.tourX();
        if (camera === previous) {
          stopped += 50;
        }
        previous = camera;
      }

      expect(walkway.tourDone()).toBe(true);
      expect(stopped).toBeGreaterThan(0);
      expect(stopped).toBeLessThanOrEqual(6000);
      expect(elapsed - stopped).toBeLessThanOrEqual(5050);
    });

    it('stops the camera 700 ms at each character it reveals, then goes on, and pops its bubble (HU74)', () => {
      const frames = queueFrames();
      const host = render();
      walkway.measure(640, 360);
      walkway.playerX.set(walkway.doorX());
      fixture.detectChanges();
      fixture.componentRef.setInput('submitted', true);
      fixture.componentRef.setInput('outcomes', graded);
      fixture.detectChanges();
      fixture.detectChanges();

      const samples: {
        time: number;
        camera: number | null;
        revealed: boolean;
        popping: boolean;
      }[] = [];
      let now = performance.now();
      for (let frame = 0; !walkway.tourDone() && frame < 2000; frame++) {
        now += 50;
        runFrame(frames, now);
        fixture.detectChanges();
        samples.push({
          time: now,
          camera: walkway.tourX(),
          revealed: walkway.questions().some((_, index) => walkway.revealed(index)),
          popping: host.querySelector('.bubble.pop') !== null,
        });
      }

      const firstReveal = samples.findIndex(sample => sample.revealed);
      expect(firstReveal).toBeGreaterThan(-1);
      const at = samples[firstReveal];
      expect(at.popping).toBe(true);

      const standing = samples.filter(
        sample => sample.time > at.time && sample.time < at.time + 700,
      );
      expect(standing.length).toBeGreaterThan(0);
      expect(standing.every(sample => sample.camera === at.camera)).toBe(true);

      const moved = samples.find(sample => sample.time >= at.time + 700);
      expect(moved?.camera).toBeLessThan(at.camera ?? 0);
      expect(samples[samples.length - 1].popping).toBe(false);
    });

    it('hangs the sign only after the stop at the last character it reveals (HU74)', () => {
      const frames = queueFrames();
      const host = render();
      walkway.measure(640, 360);
      walkway.playerX.set(walkway.doorX());
      fixture.detectChanges();
      fixture.componentRef.setInput('submitted', true);
      fixture.componentRef.setInput('outcomes', graded);
      fixture.detectChanges();
      fixture.detectChanges();

      const shown = (): number =>
        walkway.questions().filter((_, index) => walkway.revealed(index)).length;
      let now = performance.now();
      let lastReveal = now;
      let count = shown();
      for (let frame = 0; !walkway.tourDone() && frame < 2000; frame++) {
        now += 50;
        runFrame(frames, now);
        fixture.detectChanges();
        if (!walkway.tourDone() && shown() > count) {
          count = shown();
          lastReveal = now;
          expect(host.querySelector('.finish-sign')).toBeNull();
        }
      }

      expect(walkway.tourDone()).toBe(true);
      expect(now - lastReveal).toBeGreaterThanOrEqual(650);
    });

    it('hangs the sign with the score only once the tour ends, and not before (HU74)', () => {
      const frames = queueFrames();
      const host = render();
      fixture.componentRef.setInput('submitted', true);
      fixture.componentRef.setInput('outcomes', signed);
      fixture.detectChanges();
      fixture.detectChanges();

      expect(host.querySelector('.finish-sign')).toBeNull();

      for (let frame = 0; !walkway.tourDone() && frame < 2000; frame++) {
        runFrame(frames, performance.now() + 50 * (frame + 1));
      }
      fixture.detectChanges();

      const sign = host.querySelector('.finish-sign');
      expect(sign?.querySelector('.finish-title')?.textContent).toContain(
        '¡Cuestionario completado!',
      );
      // Two right answers count; the partial one does not.
      expect(sign?.querySelector('.finish-score')?.textContent).toContain('2 de 3 correctas');
      expect(host.querySelector('.tour-status')?.textContent).toContain(
        '¡Cuestionario completado! 2 de 3 correctas.',
      );
    });

    it('hangs the sign at once under reduced motion, with no frame to wait for (HU74)', () => {
      setReducedMotion(true);
      const host = renderGraded(signed);

      expect(host.querySelector('.finish-sign')).not.toBeNull();
    });

    it('shows the grade on the sign only when it is given (HU74)', () => {
      setReducedMotion(true);
      const host = render();
      fixture.componentRef.setInput('gradeLabel', '60,00 / 100');
      fixture.componentRef.setInput('submitted', true);
      fixture.componentRef.setInput('outcomes', signed);
      fixture.detectChanges();
      fixture.detectChanges();

      expect(host.querySelector('.finish-grade')?.textContent).toContain('Nota 60,00 / 100');

      fixture.componentRef.setInput('gradeLabel', null);
      fixture.detectChanges();

      expect(host.querySelector('.finish-grade')).toBeNull();
    });

    it('opens the review panel from the sign and keeps Enter off the scene', () => {
      setReducedMotion(true);
      const host = renderGraded(signed);
      const button = host.querySelector<HTMLButtonElement>('.finish-detail');
      const enter = new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true });

      button?.dispatchEvent(enter);
      button?.click();

      expect(enter.defaultPrevented).toBe(false);
      expect(walkway.reviewIndex()).toBe(0);
    });

    it('opens an in-game answer panel with pending status and keyboard navigation', () => {
      setReducedMotion(true);
      const host = renderGraded({ 7: 'correct', 8: 'pending', 9: 'partial' });
      fixture.componentRef.setInput('answers', {
        7: { selectedIndexes: [0] },
        8: { selectedIndexes: [1] },
      });
      fixture.detectChanges();

      host.querySelector<HTMLButtonElement>('.finish-detail')?.click();
      fixture.detectChanges();

      // The same board as when the question was asked, with its options off.
      const panel = host.querySelector('.question-dialog.review');
      expect(panel).not.toBeNull();
      expect(panel?.textContent).toContain('1. ');
      expect(panel?.querySelector('.review-status')?.textContent).toContain('Correcta');
      expect(panel?.querySelector('.review-previous')?.hasAttribute('disabled')).toBe(true);

      host.querySelector<HTMLButtonElement>('.review-next')?.click();
      fixture.detectChanges();
      const next = host.querySelector('.question-dialog.review');
      expect(next?.textContent).toContain('2. ');
      expect(next?.querySelector('.review-status')?.textContent).toContain(
        'Pendiente de corrección',
      );

      host.querySelector<HTMLButtonElement>('.review-close')?.click();
      fixture.detectChanges();
      expect(host.querySelector('.question-dialog')).toBeNull();
    });

    it('does not let the student change an answer from the review board', () => {
      setReducedMotion(true);
      const host = renderGraded({ 7: 'correct', 8: 'incorrect', 9: 'partial' });
      fixture.componentRef.setInput('answers', { 7: { selectedIndexes: [0] } });
      fixture.detectChanges();
      const answered = vi.fn();
      walkway.answer.subscribe(answered);

      host.querySelector<HTMLButtonElement>('.finish-detail')?.click();
      fixture.detectChanges();
      const board = host.querySelector('.question-dialog.review');
      board
        ?.querySelector<HTMLInputElement>('input[type="checkbox"], input[type="radio"]')
        ?.click();
      fixture.detectChanges();

      expect(answered).not.toHaveBeenCalled();
    });

    describe('an attempt under review, with open answers a professor grades', () => {
      const underReview: Record<number, QuestionOutcome> = {
        7: 'correct',
        8: 'pending',
        9: 'incorrect',
      };

      /** Shows the walkway submitted and waiting for the professor, under reduced motion. */
      const renderUnderReview = (hasCourse = false): HTMLElement => {
        setReducedMotion(true);
        const host = render();
        fixture.componentRef.setInput('awaitingReview', true);
        fixture.componentRef.setInput('hasCourse', hasCourse);
        fixture.componentRef.setInput('submitted', true);
        fixture.componentRef.setInput('outcomes', underReview);
        fixture.detectChanges();
        fixture.detectChanges();
        return host;
      };

      it('ends with the sign too: what was corrected, and what is left for the professor', () => {
        const host = renderUnderReview();
        const sign = host.querySelector('.finish-sign');

        expect(sign?.querySelector('.finish-title')?.textContent).toContain(
          '¡Cuestionario entregado!',
        );
        // The open answer is not counted: one right answer out of the two already graded.
        expect(sign?.querySelector('.finish-score')?.textContent).toContain('1 de 2 correctas');
        expect(sign?.querySelector('.finish-review')?.textContent).toContain(
          'Falta corregir 1 respuesta abierta',
        );
        expect(sign?.querySelector('.finish-grade:not(.finish-review)')).toBeNull();
        expect(bubbles(host)).toContain('…');
      });

      it('gives the status line the same count as the sign, not the total with the open answer (H-26)', () => {
        const host = renderUnderReview();

        expect(host.querySelector('.tour-status')?.textContent).toContain(
          '¡Cuestionario entregado! 1 de 2 correctas. Falta corregir 1 respuesta abierta',
        );
        expect(host.querySelector('.tour-status')?.textContent).not.toContain('1 de 3');
      });

      it('always offers the way out: the course when the attempt knows it, else the home', () => {
        const without = renderUnderReview(false);
        expect(without.querySelector('.finish-back')?.textContent).toContain('Ir al inicio');

        fixture.destroy();
        const host = renderUnderReview(true);
        const emitted = vi.fn();
        walkway.leave.subscribe(emitted);
        expect(host.querySelector('.finish-back')?.textContent).toContain('Volver al curso');

        host.querySelector<HTMLButtonElement>('.finish-back')?.click();

        expect(emitted).toHaveBeenCalledTimes(1);
      });

      it('keeps the sign visible for pending review until the student opens and closes the panel', () => {
        vi.useFakeTimers();
        const host = renderUnderReview();
        vi.advanceTimersByTime(7000);
        fixture.detectChanges();
        expect(walkway.reviewIndex()).toBeNull();
        expect(host.querySelector('.finish-sign')).not.toBeNull();

        host.querySelector<HTMLButtonElement>('.finish-detail')!.click();
        walkway.moveReview(1);
        fixture.detectChanges();
        expect(host.querySelector('.question-dialog.review .review-status')?.textContent).toContain(
          'Pendiente',
        );
        walkway.closeReview();
        fixture.detectChanges();
        expect(walkway.reviewIndex()).toBeNull();
        expect(host.querySelector('.finish-sign')).not.toBeNull();
        vi.useRealTimers();
      });
    });

    it('stops the tour when the walkway is destroyed', () => {
      const frames = queueFrames();
      render();
      fixture.componentRef.setInput('submitted', true);
      fixture.componentRef.setInput('outcomes', graded);
      fixture.detectChanges();
      fixture.detectChanges();
      const start = walkway.tourX();
      expect(start).not.toBeNull();

      fixture.destroy();
      // The tour's own frame was cancelled: running what is left must not move the camera.
      for (let frame = 0; frame < 200 && runFrame(frames, performance.now() + 50); frame++) {
        // Drain the queue.
      }

      expect(walkway.tourX()).toBe(start);
    });
  });

  describe('the speed of the player (HU74 spike)', () => {
    const SPEED_KEY = 'arcade-walkway-speed';

    /** The speed button of the HUD, if the walkway is interactive. */
    const speedButton = (host: HTMLElement): HTMLButtonElement | null =>
      host.querySelector<HTMLButtonElement>('.speed-toggle');

    /** Presses a key on an element, the way the browser sends it: it bubbles up to the scene. */
    const pressOn = (element: Element | null, name: string): void => {
      element?.dispatchEvent(
        new KeyboardEvent('keydown', { key: name, bubbles: true, cancelable: true }),
      );
    };

    beforeEach(() => {
      localStorage.clear();
    });

    afterEach(() => {
      vi.restoreAllMocks();
      localStorage.clear();
    });

    it('shows ×1 at first, with its name for screen readers and its tooltip', () => {
      const host = render();
      const button = speedButton(host);

      expect(button?.textContent?.trim()).toBe('×1');
      // The label is translated, not written in the template.
      expect(button?.getAttribute('aria-label')).toContain('Velocidad del personaje');
      expect(button?.getAttribute('title')).toBe('Cambiar la velocidad del personaje');
    });

    it('walks through ×1,25, ×1,5, ×1,75 and ×2, and after ×2 back to ×1, with each click', () => {
      const host = render();
      const labels: string[] = [];

      for (let click = 0; click < 5; click++) {
        speedButton(host)?.click();
        fixture.detectChanges();
        labels.push(speedButton(host)?.textContent?.trim() ?? '');
      }

      expect(labels).toEqual(['×1,25', '×1,5', '×1,75', '×2', '×1']);
    });

    it('moves the player twice as far in a second at ×2 as at ×1, and the jog keeps up', () => {
      render();
      walkway.direction.set(1);
      walkway.advance(1);
      const normal = walkway.playerX() - START_X;
      expect(walkway.jogFrameSeconds()).toBeCloseTo(0.07);

      walkway.playerX.set(START_X);
      for (let click = 0; click < 4; click++) {
        walkway.cycleSpeed();
      }
      walkway.advance(1);

      expect(walkway.playerX() - START_X).toBeCloseTo(2 * normal);
      expect(walkway.jogFrameSeconds()).toBeCloseTo(0.035);
    });

    it('keeps Enter and Space on the button away from the scene, so they do not talk to a character', () => {
      const host = render();
      standAt(0);

      pressOn(speedButton(host), 'Enter');
      pressOn(speedButton(host), ' ');

      expect(walkway.openIndex()).toBeNull();
    });

    it('talks to the character with Enter on the scene, as before the button', () => {
      const host = render();
      standAt(0);

      pressOn(host.querySelector('.scene'), 'Enter');

      expect(walkway.openIndex()).toBe(0);
    });

    it('lets the arrow keys reach the scene from the button, so the student keeps walking', () => {
      const host = render();

      pressOn(speedButton(host), 'ArrowRight');

      expect(walkway.direction()).toBe(1);
    });

    it('remembers the speed in localStorage and starts with it the next time', () => {
      const host = render();
      speedButton(host)?.click();
      speedButton(host)?.click();
      fixture.detectChanges();

      expect(localStorage.getItem(SPEED_KEY)).toBe('1.5');

      fixture.destroy();
      const again = render();

      expect(walkway.speedFactor()).toBe(1.5);
      expect(speedButton(again)?.textContent?.trim()).toBe('×1,5');
    });

    it('starts at ×1 when the saved speed is not a step', () => {
      localStorage.setItem(SPEED_KEY, '3');
      render();

      expect(walkway.speedFactor()).toBe(1);
    });

    it('keeps working when the storage throws: it reads ×1 and the choice still applies', () => {
      vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
        throw new Error('storage denied');
      });
      vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
        throw new Error('storage denied');
      });
      const host = render();

      expect(walkway.speedFactor()).toBe(1);
      expect(() => speedButton(host)?.click()).not.toThrow();
      fixture.detectChanges();
      expect(speedButton(host)?.textContent?.trim()).toBe('×1,25');
    });

    it('disables the speed button while the walkway is disabled', () => {
      const host = render();
      fixture.componentRef.setInput('disabled', true);
      fixture.detectChanges();

      expect(speedButton(host)?.disabled).toBe(true);
    });
  });
  describe('switching views keeps the place (HU97)', () => {
    it('takes the keys as soon as it shows, without a click on the scene', () => {
      const host = render();

      expect(document.activeElement).toBe(host.querySelector('.scene'));
    });

    it('opens in front of the character of the question it is told to start at', () => {
      fixture = TestBed.createComponent(ArcadeWalkwayComponent);
      fixture.componentRef.setInput('questions', questions);
      fixture.componentRef.setInput('sceneOverride', FLAT_SCENE);
      fixture.componentRef.setInput('startIndex', 2);
      fixture.detectChanges();
      walkway = fixture.componentInstance;

      expect(walkway.playerX()).toBe(walkway.npcX(2) - walkway.talkDistance());
    });

    it('tells the page the last character the player walked up to', () => {
      render();
      const reached: number[] = [];
      walkway.current.subscribe(index => reached.push(index));

      standAt(1);
      TestBed.tick();
      standAt(2);
      TestBed.tick();

      expect(reached).toEqual([1, 2]);
    });

    it('plays the keys when nothing has the focus, so the first one needs no click', () => {
      render();
      (document.activeElement as HTMLElement | null)?.blur();
      expect(document.activeElement).toBe(document.body);

      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', cancelable: true }));

      expect(walkway.direction()).toBe(1);
      expect(document.activeElement).toBe(
        (fixture.nativeElement as HTMLElement).querySelector('.scene'),
      );
    });

    it('keeps the Enter that sends a machine answer from reaching the scene', () => {
      const open: StudentQuestion = {
        itemVersionId: 40,
        statement: 'Explicá TCP',
        type: 'OPEN_ANSWER',
        points: 0,
        payload: {},
      };
      const host = render();
      fixture.componentRef.setInput('questions', [open]);
      fixture.detectChanges();
      standAt(0);
      walkway.machineIndex.set(0);
      walkway.machineSpot.set(0);
      fixture.detectChanges();
      const reached = vi.fn();
      host.querySelector('.scene')!.addEventListener('keydown', reached);

      host
        .querySelector('.machine-dialog')!
        .dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));

      expect(reached).not.toHaveBeenCalled();
    });

    it('ignores the keys that come from the control over the scene', () => {
      const host = render();
      const corner = host.querySelector('.scene-corner')!;
      const button = document.createElement('button');
      corner.appendChild(button);

      const event = new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true });
      button.dispatchEvent(event);

      expect(walkway.direction()).toBe(0);
    });
  });

  it('keeps the player still once the attempt is submitted, with keys and touch controls', () => {
    render();
    fixture.componentRef.setInput('submitted', true);
    fixture.detectChanges();
    const still = walkway.playerX();
    const frames = vi.spyOn(globalThis, 'requestAnimationFrame');

    walkway.onKeyDown(key('ArrowRight'));
    walkway.onKeyDown(key('ArrowUp'));
    walkway.setTouchDirection(1);
    walkway.setTouchClimb(1);
    walkway.startWalking();

    expect(walkway.direction()).toBe(0);
    expect(walkway.climb()).toBe(0);
    expect(frames).not.toHaveBeenCalled();
    expect(walkway.playerX()).toBe(still);
    frames.mockRestore();
  });

  it('shows the sign of a character that stands after a question answered on a machine', () => {
    const open: StudentQuestion = {
      itemVersionId: 40,
      statement: 'Explicá TCP',
      type: 'OPEN_ANSWER',
      points: 0,
      payload: {},
    };
    const doors: StudentQuestion = {
      itemVersionId: 41,
      statement: '¿Qué puerto?',
      type: 'MULTIPLE_CHOICE',
      points: 0,
      payload: { options: ['80', '443'] },
    };
    render('FREE');
    fixture.componentRef.setInput('questions', [open, doors]);
    fixture.detectChanges();
    standAt(1);

    // The machine of the first question has no spots: the reach of its station must not read one.
    expect(() => {
      walkway.interact();
      fixture.detectChanges();
    }).not.toThrow();

    expect(walkway.signIndex()).toBe(1);
    expect(walkway.sign()?.index).toBe(1);
  });

  it('puts the question sign away when an answer leaves a machine (HU74)', () => {
    const open: StudentQuestion = {
      itemVersionId: 40,
      statement: 'Explicá TCP',
      type: 'OPEN_ANSWER',
      points: 0,
      payload: {},
    };
    render();
    fixture.componentRef.setInput('questions', [open]);
    fixture.detectChanges();
    standAt(0);
    walkway.signIndex.set(0);
    walkway.machineIndex.set(0);
    walkway.machineSpot.set(0);

    vi.useFakeTimers();
    walkway.confirmParchment('Es confiable');
    expect(walkway.machineIndex()).toBe(0);
    vi.advanceTimersByTime(MACHINE_CLOSE_MS);
    vi.useRealTimers();

    expect(walkway.machineIndex()).toBeNull();
    expect(walkway.signIndex()).toBeNull();
  });

  describe('after an open answer is sealed on the lectern', () => {
    const open: StudentQuestion = {
      itemVersionId: 40,
      statement: 'Explicá TCP',
      type: 'OPEN_ANSWER',
      points: 0,
      payload: {},
    };
    const next: StudentQuestion = {
      itemVersionId: 41,
      statement: 'Otra',
      type: 'MULTIPLE_CHOICE',
      points: 0,
      payload: { multipleAnswers: true, options: ['a', 'b'] },
    };

    it('hands the keys back to the scene after sealing with Ctrl+Enter on the real textarea', () => {
      const host = render('FREE');
      fixture.componentRef.setInput('questions', [open, next]);
      fixture.detectChanges();
      const scene = host.querySelector<HTMLElement>('.scene')!;
      standAt(0);
      walkway.interact();
      fixture.detectChanges();
      const field = host.querySelector<HTMLTextAreaElement>('textarea')!;
      field.focus();
      field.value = 'Es confiable';
      field.dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();

      vi.useFakeTimers();
      field.dispatchEvent(
        new KeyboardEvent('keydown', {
          key: 'Enter',
          ctrlKey: true,
          bubbles: true,
          cancelable: true,
        }),
      );
      fixture.componentRef.setInput('answers', { 40: { answer: 'Es confiable' } });
      fixture.detectChanges();
      vi.advanceTimersByTime(MACHINE_CLOSE_MS);
      vi.useRealTimers();
      fixture.detectChanges();

      expect(host.querySelector('.machine-dialog')).toBeNull();
      expect(document.activeElement).toBe(scene);
      // The keys walk again, and the next character can be reached and talked to.
      scene.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
      expect(walkway.direction()).toBe(1);
      scene.dispatchEvent(new KeyboardEvent('keyup', { key: 'ArrowRight', bubbles: true }));
      expect(walkway.direction()).toBe(0);
      standAt(1);
      scene.dispatchEvent(new KeyboardEvent('keydown', { key: 'e', bubbles: true }));
      fixture.detectChanges();
      expect(walkway.openIndex()).toBe(1);
      expect(host.querySelector('.dialog')).not.toBeNull();
    });

    for (const navigation of ['FREE', 'FORWARD_ONLY'] as const) {
      it(`lets the student walk to another character and open its question (${navigation})`, () => {
        render(navigation);
        fixture.componentRef.setInput('questions', [open, next]);
        fixture.detectChanges();
        standAt(0);
        walkway.interact();
        expect(walkway.machineIndex()).toBe(0);

        vi.useFakeTimers();
        walkway.confirmParchment('Es confiable');
        // The page saves the answer and gives it back.
        fixture.componentRef.setInput('answers', { 40: { answer: 'Es confiable' } });
        fixture.detectChanges();
        vi.advanceTimersByTime(MACHINE_CLOSE_MS);
        vi.useRealTimers();
        fixture.detectChanges();

        expect(walkway.machineIndex()).toBeNull();
        expect(walkway.busy()).toBe(false);

        standAt(1);
        walkway.interact();
        fixture.detectChanges();

        expect(walkway.openIndex()).toBe(1);
      });
    }
  });
});

describe('ArcadeWalkwayComponent: answered questions (H2)', () => {
  const cloze: StudentQuestion = {
    itemVersionId: 31,
    statement: 'Completar',
    type: 'CLOZE',
    points: 0,
    payload: {
      text: 'a ___ b ___',
      blanks: [
        { type: 'MULTIPLE_CHOICE', payload: { options: ['x', 'y'] } },
        { type: 'SHORT_ANSWER', payload: {} },
      ],
    },
  };

  const renderCloze = (answers: Record<number, unknown>): ArcadeWalkwayComponent => {
    const fixture = TestBed.createComponent(ArcadeWalkwayComponent);
    fixture.componentRef.setInput('sceneOverride', FLAT_SCENE);
    fixture.componentRef.setInput('questions', [cloze]);
    fixture.componentRef.setInput('answers', answers);
    fixture.detectChanges();
    return fixture.componentInstance;
  };

  it('does not count a cloze with only its first blank answered', () => {
    const walkway = renderCloze({ 31: { blanks: [{ index: 0, response: { selectedIndex: 1 } }] } });

    expect(walkway.isAnswered(31)).toBe(false);
    expect(walkway.answeredCount()).toBe(0);
    expect(walkway.pendingCount()).toBe(1);
  });

  it('lists on the sign what each door of the blank in reach answers, and nothing at a machine', () => {
    const fixture = TestBed.createComponent(ArcadeWalkwayComponent);
    fixture.componentRef.setInput('sceneOverride', FLAT_SCENE);
    fixture.componentRef.setInput('questions', [cloze]);
    fixture.detectChanges();
    const walkway = fixture.componentInstance;
    const host = fixture.nativeElement as HTMLElement;
    const choices = (): (string | undefined)[] =>
      Array.from(host.querySelectorAll('.question-sign .sign-choices li'), li =>
        li.textContent?.replace(/\s+/g, ' ').trim(),
      );

    walkway.playerX.set(walkway.npcX(0));
    walkway.interact();
    fixture.detectChanges();
    walkway.playerX.set(walkway.spotX(0, 1));
    fixture.detectChanges();

    expect(choices()).toEqual(['A x', 'B y']);

    // The second blank is answered at a typewriter: no doors to list.
    walkway.playerX.set(walkway.spotX(0, 2));
    fixture.detectChanges();

    expect(choices()).toEqual([]);
  });

  it('counts a cloze once every blank has its answer', () => {
    const walkway = renderCloze({
      31: {
        blanks: [
          { index: 0, response: { selectedIndex: 1 } },
          { index: 1, response: { answer: 'Gosling' } },
        ],
      },
    });

    expect(walkway.isAnswered(31)).toBe(true);
    expect(walkway.answeredCount()).toBe(1);
  });
});

describe('ArcadeWalkwayComponent: the coins rain, only for a pass', () => {
  const questions: StudentQuestion[] = [7, 8].map(itemVersionId => ({
    itemVersionId,
    statement: `Pregunta ${itemVersionId}`,
    type: 'MULTIPLE_CHOICE',
    points: 0,
    payload: { multipleAnswers: true, options: ['a', 'b'] },
  }));

  /** What the settlement also tells for the summary card; the walkway does not read it. */
  const details: AttemptSettlementDetails = {
    facts: { attemptNumber: 1, submittedAt: null, durationSeconds: null, courseId: null },
    lifeOutcome: 'unchanged',
    livesNow: 3,
    maxLives: 3,
  };

  /** Renders the walkway with the reward and the tour already done, so the rain may show. */
  const renderWithReward = (reward: AttemptSettlementStep): HTMLElement => {
    const fixture = TestBed.createComponent(ArcadeWalkwayComponent);
    fixture.componentRef.setInput('questions', questions);
    fixture.componentRef.setInput('answers', {});
    fixture.componentRef.setInput('navigation', 'FREE');
    fixture.componentRef.setInput('sceneOverride', FLAT_SCENE);
    fixture.componentRef.setInput('reward', reward);
    fixture.detectChanges();
    fixture.componentInstance.tourDone.set(true);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  it('keeps the reward on the sign with the correction hidden, and no grade there', () => {
    const fixture2 = TestBed.createComponent(ArcadeWalkwayComponent);
    fixture2.componentRef.setInput('questions', questions);
    fixture2.componentRef.setInput('answers', {});
    fixture2.componentRef.setInput('navigation', 'FREE');
    fixture2.componentRef.setInput('sceneOverride', FLAT_SCENE);
    fixture2.componentRef.setInput('gradeLabel', '66,67 / 100');
    fixture2.componentRef.setInput('correctionVisible', false);
    fixture2.componentRef.setInput('reward', {
      kind: 'settled',
      coins: 50,
      xp: 10,
      lives: 0,
      adjusted: false,
      passed: true,
      verdict: 'passed',
      ...details,
    });
    fixture2.detectChanges();
    fixture2.componentInstance.tourDone.set(true);
    fixture2.detectChanges();
    const host = fixture2.nativeElement as HTMLElement;

    expect(host.querySelector('.finish-sign .finish-grade')).toBeNull();
    expect(host.querySelector('.finish-sign .finish-score')).toBeNull();
    expect(host.querySelector('.tour-status')?.textContent).not.toMatch(/66|Nota/);
    expect(host.querySelector('.finish-sign .finish-reward')).not.toBeNull();
    expect(host.querySelectorAll('.finish-sign .reward-chip').length).toBe(2);
  });

  it('rains the coins of a passed attempt once the tour is done', () => {
    const host = renderWithReward({
      kind: 'settled',
      coins: 50,
      lives: 0,
      adjusted: false,
      passed: true,
      verdict: 'passed',
      ...details,
    });

    expect(host.querySelector('app-arcade-coin-rain')).not.toBeNull();
  });

  it('rains nothing when the attempt did not pass', () => {
    const host = renderWithReward({
      kind: 'settled',
      coins: 50,
      lives: -1,
      adjusted: false,
      passed: false,
      verdict: 'failed',
      ...details,
    });

    expect(host.querySelector('app-arcade-coin-rain')).toBeNull();
  });

  it('rains nothing when coins are unknown or null on a passed attempt', () => {
    const host = renderWithReward({
      kind: 'settled',
      coins: null,
      lives: 0,
      coinsStatus: 'UNKNOWN',
      adjusted: false,
      passed: true,
      verdict: 'passed',
      ...details,
    });

    expect(host.querySelector('app-arcade-coin-rain')).toBeNull();
  });
});
