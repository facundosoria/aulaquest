import { stickyInsetOf } from './sticky-inset';

describe('stickyInsetOf', () => {
  function stickyNav(top: string, height: number): HTMLElement {
    const nav = document.createElement('nav');
    nav.style.position = 'sticky';
    nav.style.top = top;
    Object.defineProperty(nav, 'offsetHeight', { value: height });
    return nav;
  }

  it('is the sticky offset of the nav plus its height', () => {
    expect(stickyInsetOf(stickyNav('56px', 48))).toBe(104);
  });

  it('is zero without a nav', () => {
    expect(stickyInsetOf(null)).toBe(0);
  });

  it('is zero when the nav does not stick', () => {
    const nav = document.createElement('nav');
    Object.defineProperty(nav, 'offsetHeight', { value: 48 });
    expect(stickyInsetOf(nav)).toBe(0);
  });
});
