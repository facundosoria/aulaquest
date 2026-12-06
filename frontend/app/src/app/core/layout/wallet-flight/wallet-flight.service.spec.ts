import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { WalletFlightService } from './wallet-flight.service';

describe('WalletFlightService', () => {
  afterEach(() => {
    document.body.replaceChildren();
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  function setUp(
    width: number,
    reduceMotion = false,
  ): {
    animate: ReturnType<typeof vi.fn>;
    flight: Animation;
  } {
    vi.stubGlobal('matchMedia', () => ({ matches: reduceMotion }));
    const flight = {} as Animation;
    const animate = vi.fn(() => flight);
    Element.prototype.animate = animate;
    document.body.innerHTML = '<nav class="cohort-nav"><a href="/courses/c-1/inventory"></a></nav>';
    const wallet = document.querySelector('a') as HTMLElement;
    vi.spyOn(wallet, 'getBoundingClientRect').mockReturnValue({
      left: 10,
      top: 20,
      width,
      height: width,
    } as DOMRect);
    return { animate, flight };
  }

  const token = (): Element | null => document.querySelector('.wallet-flight');
  const fly = (): void => TestBed.inject(WalletFlightService).fly({ kind: 'shield', tier: 2 });

  it('flies the icon of the item, removes it on landing and pulses the wallet', () => {
    const { animate, flight } = setUp(40);

    fly();
    expect(token()?.tagName.toLowerCase()).toBe('generic-item-icon');
    expect(token()?.querySelector('svg')).not.toBeNull();
    expect(token()?.getAttribute('aria-hidden')).toBe('true');
    expect(animate).toHaveBeenCalledTimes(1);

    flight.onfinish?.call(flight, {} as AnimationPlaybackEvent);
    expect(token()).toBeNull();
    expect(animate).toHaveBeenCalledTimes(2);
  });

  it('lands on the account chip when there is no inventory tab, as for a student', () => {
    const { animate } = setUp(0);
    const chip = document.createElement('button');
    chip.setAttribute('data-wallet-target', '');
    document.body.append(chip);
    vi.spyOn(chip, 'getBoundingClientRect').mockReturnValue({
      left: 300,
      top: 8,
      width: 40,
      height: 40,
    } as DOMRect);

    fly();

    expect(token()).not.toBeNull();
    const frames = animate.mock.calls[0]?.[0] as unknown as Keyframe[];
    expect(frames.at(-1)?.['transform']).toContain('translate(292px, 0px)');
  });

  it('takes off from the given card when it is on screen, and from the centre when it is not', () => {
    const { animate } = setUp(40);
    const card = document.createElement('div');
    const rect = vi.spyOn(card, 'getBoundingClientRect');
    const firstFrame = (call: number): string =>
      String((animate.mock.calls[call]?.[0] as unknown as Keyframe[])[0]?.['transform']);

    rect.mockReturnValue({
      left: 100,
      top: 200,
      right: 160,
      bottom: 260,
      width: 60,
      height: 60,
    } as DOMRect);
    TestBed.inject(WalletFlightService).fly({ kind: 'shield' }, card);
    expect(firstFrame(0)).toContain('translate(102px, 202px)');

    rect.mockReturnValue({
      left: 100,
      top: -500,
      right: 160,
      bottom: -440,
      width: 60,
      height: 60,
    } as DOMRect);
    TestBed.inject(WalletFlightService).fly({ kind: 'shield' }, card);
    expect(firstFrame(1)).toContain(
      `translate(${innerWidth / 2 - 28}px, ${innerHeight / 2 - 28}px)`,
    );
  });

  it('does nothing when the wallet link is hidden', () => {
    const { animate } = setUp(0);

    fly();

    expect(token()).toBeNull();
    expect(animate).not.toHaveBeenCalled();
  });

  it('does nothing under reduced motion', () => {
    const { animate } = setUp(40, true);

    fly();

    expect(token()).toBeNull();
    expect(animate).not.toHaveBeenCalled();
  });
});
