import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AUTH_STAGE_SPIN_MS, AuthStageController } from './auth-stage.controller';

describe('AuthStageController', () => {
  let controller: AuthStageController;

  function mockReducedMotion(reduce: boolean): void {
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: reduce, media: query }));
  }

  function create(): AuthStageController {
    TestBed.configureTestingModule({ providers: [AuthStageController] });
    return TestBed.inject(AuthStageController);
  }

  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
    TestBed.resetTestingModule();
  });

  it('shows a reaction for the given time only', () => {
    mockReducedMotion(false);
    controller = create();

    controller.react('oops', 700);
    expect(controller.reaction()).toBe('oops');

    vi.advanceTimersByTime(700);
    expect(controller.reaction()).toBe('none');
  });

  it('spins the card and swaps the step while the card is edge-on', () => {
    mockReducedMotion(false);
    controller = create();
    const swap = vi.fn();

    controller.turn(swap);
    expect(controller.spinning()).toBe(true);
    expect(swap).not.toHaveBeenCalled();

    vi.advanceTimersByTime(AUTH_STAGE_SPIN_MS / 2);
    expect(swap).toHaveBeenCalledTimes(1);

    vi.advanceTimersByTime(AUTH_STAGE_SPIN_MS);
    expect(controller.spinning()).toBe(false);
  });

  it('ignores a second turn while spinning', () => {
    mockReducedMotion(false);
    controller = create();
    const swap = vi.fn();

    controller.turn(swap);
    controller.turn(swap);
    vi.advanceTimersByTime(AUTH_STAGE_SPIN_MS * 2);

    expect(swap).toHaveBeenCalledTimes(1);
  });

  it('swaps right away, without spinning, when the user prefers reduced motion', () => {
    mockReducedMotion(true);
    controller = create();
    const swap = vi.fn();

    controller.turn(swap);

    expect(swap).toHaveBeenCalledTimes(1);
    expect(controller.spinning()).toBe(false);
  });
});
