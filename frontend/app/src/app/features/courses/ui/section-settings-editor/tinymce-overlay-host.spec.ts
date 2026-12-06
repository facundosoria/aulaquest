import { describe, expect, it } from 'vitest';

import { findTinyMceOverlayHost } from './tinymce-overlay-host';

function nest(...tags: string[]): HTMLElement[] {
  const elements = tags.map(tag => document.createElement(tag));
  elements.forEach((element, index) => elements[index - 1]?.appendChild(element));
  return elements;
}

describe('findTinyMceOverlayHost', () => {
  it('finds the overlay panel first', () => {
    const [drawer, overlay, editor] = nest('generic-drawer', 'div', 'textarea');
    overlay.className = 'overlay';

    expect(findTinyMceOverlayHost(editor)).toBe(overlay);
    expect(findTinyMceOverlayHost(editor)).not.toBe(drawer);
  });

  it.each(['generic-drawer', 'generic-modal', 'dialog'])('finds a %s host', tag => {
    const [host, editor] = nest(tag, 'textarea');

    expect(findTinyMceOverlayHost(editor)).toBe(host);
  });

  it('finds an element with the dialog role', () => {
    const [host, editor] = nest('div', 'textarea');
    host.setAttribute('role', 'dialog');

    expect(findTinyMceOverlayHost(editor)).toBe(host);
  });

  it('prefers the kit overlay over the dialog inside it', () => {
    const [modal, , editor] = nest('generic-modal', 'dialog', 'textarea');

    expect(findTinyMceOverlayHost(editor)).toBe(modal);
  });

  it('returns null outside any overlay', () => {
    const [, editor] = nest('div', 'textarea');

    expect(findTinyMceOverlayHost(editor)).toBeNull();
  });
});
