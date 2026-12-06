import { driver, type Driver } from 'driver.js';
import { afterEach, describe, expect, it, vi } from 'vitest';

describe('Student tour driver integration', () => {
  let tour: Driver | undefined;

  afterEach(() => {
    tour?.destroy();
    tour = undefined;
    document.body.replaceChildren();
  });

  it('keeps a close button visible while a page target is still loading', async () => {
    tour = driver({
      animate: false,
      waitForElement: 100,
      steps: [{ element: '#late-target', popover: { title: 'Loading target' } }],
    });

    tour.drive();

    await vi.waitFor(() => {
      expect(document.querySelector('.driver-overlay')).not.toBeNull();
      expect(document.querySelector('.driver-popover-close-btn')).not.toBeNull();
    });
  });

  it('removes the overlay after an unreachable page target times out', async () => {
    document.body.innerHTML = '<div id="present"></div>';
    tour = driver({
      animate: false,
      waitForElement: 20,
      overlayClickBehavior: 'none',
      onElementMissing: (_element, _step, { cause, driver: activeTour }) => {
        if (cause === 'timeout') activeTour.destroy();
      },
      steps: [
        { element: '#present', popover: { title: 'First target' } },
        { element: '#never-renders', popover: { title: 'Missing target' } },
      ],
    });

    tour.drive();

    await vi.waitFor(() => expect(document.querySelector('.driver-overlay')).not.toBeNull());
    tour.moveNext();
    await vi.waitFor(() => expect(document.querySelector('.driver-overlay')).toBeNull());
    expect(tour.isActive()).toBe(false);
  });

  it('lets an extra footer button move forward without driver.js also going back', async () => {
    document.body.innerHTML = '<div id="a"></div><div id="b"></div><div id="c"></div>';
    tour = driver({
      animate: false,
      steps: ['#a', '#b', '#c'].map(element => ({ element, popover: { title: element } })),
      onPopoverRender: (popover, { driver: activeTour }) => {
        const skip = document.createElement('button');
        // The classes the tour gives its «Saltar» button.
        skip.className = 'driver-popover-footer-btn student-tour-skip';
        skip.addEventListener('click', () => activeTour.moveNext());
        popover.footerButtons.append(skip);
      },
    });

    tour.drive(1);
    await vi.waitFor(() => expect(document.querySelector('.student-tour-skip')).not.toBeNull());
    document.querySelector<HTMLElement>('.student-tour-skip')?.click();

    await vi.waitFor(() => expect(tour?.getActiveIndex()).toBe(2));
  });
});
