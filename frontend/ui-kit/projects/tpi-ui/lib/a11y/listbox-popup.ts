import { afterRenderEffect, effect, ElementRef, inject, Renderer2, Signal } from '@angular/core';

/** Internal shared popup lifecycle; callers retain their own selection and keyboard policy. */
export function connectListboxPopup(
  open: Signal<boolean>,
  activeId: Signal<string | null>,
  close: () => void,
  dismissEvent: 'pointerdown' | 'click' = 'pointerdown',
): (event: FocusEvent) => void {
  const host = inject<ElementRef<HTMLElement>>(ElementRef);
  const renderer = inject(Renderer2);
  effect(onCleanup => {
    if (!open()) return;
    const dismiss = (event: Event) => {
      if (!host.nativeElement.contains(event.target as Node)) close();
    };
    const stop = renderer.listen('document', dismissEvent, dismiss);
    onCleanup(stop);
  });
  afterRenderEffect(() => {
    const id = open() ? activeId() : null;
    if (id)
      host.nativeElement.ownerDocument.getElementById(id)?.scrollIntoView?.({ block: 'nearest' });
  });
  return event => {
    if (!host.nativeElement.contains(event.relatedTarget as Node | null)) close();
  };
}
