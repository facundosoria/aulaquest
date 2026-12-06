import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { flyBadges } from './badge-fly';

interface FakeAnimation {
  onfinish: (() => void) | null;
}

describe('flyBadges', () => {
  let animations: FakeAnimation[];
  let target: HTMLElement;
  let card: HTMLElement;

  beforeEach(() => {
    animations = [];
    Element.prototype.animate = vi.fn(() => {
      const animation: FakeAnimation = { onfinish: null };
      animations.push(animation);
      return animation as unknown as Animation;
    });
    card = document.createElement('li');
    card.className = 'tpi-badge-tile';
    target = document.createElement('img');
    target.className = 'art';
    card.appendChild(target);
    document.body.appendChild(card);
  });

  afterEach(() => {
    document.body.innerHTML = '';
  });

  it('hides the card art until its badge lands, then shows it and lights the card', () => {
    flyBadges(document, [{ imageUrl: 'a.png', target }]);

    expect(document.body.querySelectorAll('img[aria-hidden="true"]').length).toBe(1);
    expect(target.style.opacity).toBe('0');

    animations[0].onfinish?.();

    expect(document.body.querySelectorAll('img[aria-hidden="true"]').length).toBe(0);
    expect(target.style.opacity).toBe('');
  });

  it('lands everything at once when it is skipped', () => {
    const flight = flyBadges(document, [{ imageUrl: 'a.png', target }]);

    flight.cancel();

    expect(document.body.querySelectorAll('img[aria-hidden="true"]').length).toBe(0);
    expect(target.style.opacity).toBe('');
  });

  it('is skipped by a key press', () => {
    flyBadges(document, [{ imageUrl: 'a.png', target }]);

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));

    expect(target.style.opacity).toBe('');
  });
});
