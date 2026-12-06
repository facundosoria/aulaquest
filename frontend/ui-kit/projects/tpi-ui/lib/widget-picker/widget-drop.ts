import { GENERIC_WIDGET_DRAG_MIME, GenericWidgetPickerSelection } from './widget-picker';

/**
 * Handles `dragover` on a widget grid container. Returns `true` (and enables copy drop effect)
 * when the drag payload originates from {@link GenericWidgetPicker}.
 */
export function handleWidgetDragOver(event: DragEvent): boolean {
  const types = event.dataTransfer?.types;
  if (!types || !Array.from(types).includes(GENERIC_WIDGET_DRAG_MIME)) return false;
  event.preventDefault();
  if (event.dataTransfer) event.dataTransfer.dropEffect = 'copy';
  return true;
}

/** Returns `true` when `dragleave` actually exits `event.currentTarget` (not just a child). */
export function isLeavingDropTarget(event: DragEvent): boolean {
  const current = event.currentTarget as HTMLElement | null;
  const next = event.relatedTarget as Node | null;
  return !(current && next && current.contains(next));
}

/** Parses a widget drop payload written by {@link GenericWidgetPicker}, or returns `null`. */
export function parseWidgetDrop(event: DragEvent): GenericWidgetPickerSelection | null {
  const raw = event.dataTransfer?.getData(GENERIC_WIDGET_DRAG_MIME);
  if (!raw) return null;
  event.preventDefault();
  try {
    const parsed = JSON.parse(raw) as Partial<GenericWidgetPickerSelection>;
    if (parsed.id && parsed.size) {
      return { id: parsed.id, size: parsed.size };
    }
  } catch {
    // Ignore malformed external drag payloads.
  }
  return null;
}
