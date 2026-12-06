import { describe, expect, it } from 'vitest';

import { scrollContainerOf, scrollMetrics, scrollPageToTop } from './scroll-to-top';

describe('scrollPageToTop', () => {
  it('puts the scrolling ancestor of the page back at its top', () => {
    const shell = document.createElement('main');
    shell.style.overflowY = 'auto';
    const page = document.createElement('section');
    shell.appendChild(page);
    document.body.appendChild(shell);
    shell.scrollTop = 120;
    // jsdom has no layout: it keeps the value we assign, which is what the helper resets.
    Object.defineProperty(shell, 'scrollTop', { value: 120, writable: true, configurable: true });

    try {
      scrollPageToTop(page);

      expect(shell.scrollTop).toBe(0);
    } finally {
      // Also when it fails: the shell must not stay in the document the next spec inherits.
      shell.remove();
    }
  });

  it('leaves a page that is already at its top alone', () => {
    const page = document.createElement('section');
    document.body.appendChild(page);

    expect(() => scrollPageToTop(page)).not.toThrow();
    page.remove();
  });
});

describe('scrollContainerOf', () => {
  it('finds the shell panel that scrolls inside, and reads its offset', () => {
    const panel = document.createElement('div');
    panel.style.overflowY = 'auto';
    const page = document.createElement('section');
    panel.appendChild(page);
    document.body.appendChild(panel);
    panel.scrollTop = 80;

    const target = scrollContainerOf(page);

    expect(target).toBe(panel);
    expect(scrollMetrics(target).top).toBe(panel.scrollTop);
    panel.remove();
  });

  it('falls back to the window outside a shell', () => {
    const page = document.createElement('section');
    document.body.appendChild(page);

    expect(scrollContainerOf(page)).toBe(window);
    page.remove();
  });
});
