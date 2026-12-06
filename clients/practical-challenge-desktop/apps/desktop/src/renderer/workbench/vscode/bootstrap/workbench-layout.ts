export type WorkbenchLayout = () => void;

/**
 * Keeps the embedded workbench synchronized with its host element.
 * The workbench can be initialized while its screen is hidden, so the first
 * layout pass must be followed by layout passes for every size change.
 */
export function observeWorkbenchLayout(
  container: HTMLElement,
  layout: WorkbenchLayout,
): () => void {
  layout();

  if (typeof ResizeObserver !== 'undefined') {
    const observer = new ResizeObserver(() => {
      layout();
    });
    observer.observe(container);
    return () => {
      observer.disconnect();
    };
  }

  window.addEventListener('resize', layout);
  return () => {
    window.removeEventListener('resize', layout);
  };
}
