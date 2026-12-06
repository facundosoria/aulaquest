/**
 * Test helpers for the kit's `generic-disclosure` (since @2026-p4-fe/ui 0.11).
 *
 * It no longer renders a native `<details>`/`<summary>`: the title is a `<button class="toggle">`
 * inside an `<h2>`, it reports its state with `aria-expanded`, and the content stays in the DOM
 * (hidden) while it is folded. Specs read and drive it through these helpers, so a new change of
 * the kit's markup only touches this file.
 */

/** Title button of a disclosure: the one control that folds and unfolds it. */
export function disclosureToggle(root: ParentNode | null | undefined): HTMLButtonElement | null {
  return root?.querySelector<HTMLButtonElement>('button.toggle') ?? null;
}

/** Whether the disclosure inside `root` is unfolded. */
export function isDisclosureOpen(root: ParentNode | null | undefined): boolean {
  return disclosureToggle(root)?.getAttribute('aria-expanded') === 'true';
}

/** Open state of every `generic-disclosure` inside `root`, in document order. */
export function disclosureStates(root: ParentNode): boolean[] {
  return Array.from(root.querySelectorAll('generic-disclosure')).map(isDisclosureOpen);
}
