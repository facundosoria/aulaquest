/**
 * Distance from the top of the scrollport to the bottom of a sticky bar above the community
 * (its own `top` plus its height). Zero when there is no bar or it does not stick.
 */
export function stickyInsetOf(bar: HTMLElement | null): number {
  if (!bar) return 0;
  const style = getComputedStyle(bar);
  if (style.position !== 'sticky') return 0;
  return (parseFloat(style.top) || 0) + bar.offsetHeight;
}
