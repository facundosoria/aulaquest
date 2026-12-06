import { afterEach, describe, expect, it } from 'vitest';

import { tooltipOf } from './tooltip.testing';

describe('tooltipOf', () => {
  afterEach(() => {
    document.body.replaceChildren();
  });

  const mount = (html: string): HTMLElement => {
    const root = document.createElement('div');
    root.innerHTML = html;
    document.body.append(root);
    return root;
  };

  it('resolves the bubble that the control points to, wherever it is in the document', () => {
    const root = mount(`
      <generic-tooltip><button id="a" aria-describedby="tip-a">A</button></generic-tooltip>
      <span id="tip-b" role="tooltip">other</span>
      <span id="tip-a" role="tooltip">mine</span>`);

    expect(tooltipOf(root.querySelector('#a'))?.textContent).toBe('mine');
  });

  it('accepts an ancestor of the control, such as the tooltip host', () => {
    const root = mount(`
      <generic-tooltip><button aria-describedby="tip-a">A</button></generic-tooltip>
      <span id="tip-a" role="tooltip">mine</span>`);

    expect(tooltipOf(root.querySelector('generic-tooltip'))?.textContent).toBe('mine');
  });

  it('is null while the tooltip is closed, even when another one is open', () => {
    const root = mount(`
      <button id="a">A</button>
      <span id="tip-b" role="tooltip">other</span>`);

    expect(tooltipOf(root.querySelector('#a'))).toBeNull();
    expect(tooltipOf(null)).toBeNull();
  });

  it('ignores a description that is not a tooltip', () => {
    const root = mount(`
      <button id="a" aria-describedby="hint">A</button>
      <p id="hint">just a hint</p>`);

    expect(tooltipOf(root.querySelector('#a'))).toBeNull();
  });
});
