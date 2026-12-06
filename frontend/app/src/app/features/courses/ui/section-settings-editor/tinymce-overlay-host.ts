/**
 * The overlay an editor is rendered in, if any. TinyMCE dialogs and menus have to live inside it:
 * a modal dialog makes everything outside its top layer inert.
 */
export function findTinyMceOverlayHost(element: HTMLElement): HTMLElement | null {
  return (
    element.closest<HTMLElement>('.overlay') ??
    element.closest<HTMLElement>('generic-drawer, generic-modal') ??
    element.closest<HTMLElement>('dialog, [role="dialog"]')
  );
}
