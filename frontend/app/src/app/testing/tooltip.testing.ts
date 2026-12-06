/**
 * Test helper: the open `generic-tooltip` bubble that describes a control.
 *
 * Since @2026-p4-fe/ui 0.13 the bubble is rendered in the CDK overlay, outside the tooltip host and
 * the component under test, so it cannot be found with a descendant selector. The kit links the open
 * bubble to its control through `aria-describedby`, which is also what a screen reader follows, so
 * resolving it from the control proves that this control, and not another open tooltip, owns it.
 *
 * `trigger` is the control itself or an ancestor of it (such as the `generic-tooltip` host). Returns
 * `null` while the tooltip is closed.
 */
export function tooltipOf(trigger: Element | null | undefined): HTMLElement | null {
  if (!trigger) {
    return null;
  }
  const owner = trigger.matches('[aria-describedby]')
    ? trigger
    : trigger.querySelector('[aria-describedby]');
  const ids = owner?.getAttribute('aria-describedby')?.split(/\s+/) ?? [];
  for (const id of ids) {
    const bubble = id ? document.getElementById(id) : null;
    if (bubble?.getAttribute('role') === 'tooltip') {
      return bubble;
    }
  }
  return null;
}
