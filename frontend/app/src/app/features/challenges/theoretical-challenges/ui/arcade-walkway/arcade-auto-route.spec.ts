import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { devContent } from '../../data-access/dev-attempts.data';
import { ArcadeWalkwayComponent } from './arcade-walkway.component';
import { levelAt } from './walkway-terrain';

/** Run the real walk and terrain frame by frame; never replace autoWalkTo or autoStep. */
describe('Arcade automatic routes on Cyberpunk terrain', () => {
  let fixture: ComponentFixture<ArcadeWalkwayComponent>;
  let walkway: ArcadeWalkwayComponent;
  let frames: Map<number, FrameRequestCallback>;
  let frameId: number;
  let now: number;

  const tick = async (): Promise<void> => {
    now += 16;
    const pending = [...frames.values()];
    frames.clear();
    pending.forEach(callback => callback(now));
    await vi.advanceTimersByTimeAsync(16);
    fixture.detectChanges();
  };

  const walkUntil = async (arrived: () => boolean): Promise<void> => {
    for (let frame = 0; !arrived() && frame < 2000; frame++) await tick();
    expect(arrived()).toBe(true);
  };

  beforeEach(() => {
    vi.useFakeTimers();
    frames = new Map();
    frameId = 0;
    now = performance.now();
    vi.stubGlobal('requestAnimationFrame', (callback: FrameRequestCallback): number => {
      frames.set(++frameId, callback);
      return frameId;
    });
    vi.stubGlobal('cancelAnimationFrame', (id: number): void => {
      frames.delete(id);
    });
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(ArcadeWalkwayComponent);
    fixture.componentRef.setInput('questions', devContent('dev-arcade-cyberpunk').questions);
    fixture.componentRef.setInput('world', 'CYBERPUNK');
    fixture.componentRef.setInput('pet', { kind: 'DRONE' });
    fixture.detectChanges();
    walkway = fixture.componentInstance;
    walkway.measure(948, 774);
  });

  afterEach(() => {
    fixture.destroy();
    vi.unstubAllGlobals();
    vi.useRealTimers();
  });

  it.each([640, 948, 1180])(
    'reaches the second character on the same platform at width %s',
    async width => {
      walkway.measure(width, 774);
      walkway.goToQuestion(1);
      await walkUntil(() => walkway.openIndex() === 1);
      expect(walkway.playerMode()).toBe('walk');
      expect(walkway.playerLevel()).toBe(levelAt(walkway.terrain(), walkway.npcX(1)));
    },
  );

  it('still reaches the character after a resize in the middle of the walk', async () => {
    walkway.measure(1180, 774);
    walkway.goToQuestion(1);
    for (let frame = 0; frame < 10; frame++) await tick();
    walkway.measure(640, 774);
    await walkUntil(() => walkway.openIndex() === 1);
    expect(walkway.playerLevel()).toBe(levelAt(walkway.terrain(), walkway.npcX(1)));
    expect(Math.abs(walkway.npcX(1) - walkway.playerX())).toBeLessThanOrEqual(walkway.talkReach());
  });

  it('stays beside the character when resizing with the conversation already open', async () => {
    walkway.measure(1180, 774);
    walkway.goToQuestion(1);
    await walkUntil(() => walkway.openIndex() === 1);
    walkway.measure(640, 774);
    expect(walkway.playerLevel()).toBe(levelAt(walkway.terrain(), walkway.npcX(1)));
    expect(Math.abs(walkway.playerX() - walkway.npcX(1))).toBeLessThanOrEqual(walkway.talkReach());
  });

  it('opens the first chest on arrival even when resizing during the walk to it', async () => {
    const first = walkway.questions()[0];
    fixture.componentRef.setInput('answers', { [first.itemVersionId]: { selectedIndex: 1 } });
    fixture.detectChanges();
    walkway.measure(1180, 774);
    walkway.playerX.set(walkway.npcX(0) - walkway.talkDistance());
    const dialog = walkway as unknown as {
      answerFromDialog: (index: number, response: unknown) => void;
    };
    dialog.answerFromDialog(0, { selectedIndex: 1 });
    walkway.openIndex.set(0);
    walkway.closeDialog();
    for (let frame = 0; frame < 5; frame++) await tick();
    walkway.measure(640, 774);
    await walkUntil(() => frames.size === 0);
    const chest = walkway.stations()[0]?.spots[0];
    expect(chest?.kind).toBe('door');
    if (chest?.kind !== 'door') throw new Error('Expected the first chest');
    expect(walkway.chestOpen(0, 0, chest)).toBe(true);
    expect(walkway.goldPlaying().has(0)).toBe(false);
    const checkpointX = (
      walkway as unknown as { desertCheckpointX: (i: number) => number }
    ).desertCheckpointX(0);
    expect(walkway.playerX()).toBeCloseTo(checkpointX);
  });
});
