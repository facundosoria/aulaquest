import { DOCUMENT } from '@angular/common';
import { DestroyRef, inject, Injectable } from '@angular/core';

interface ScrollTarget {
  readonly element: HTMLElement;
  readonly restore: () => void;
  position: number;
}

const EDGE_DISTANCE_PX = 600;
const MAX_SPEED_PX_PER_SECOND = 220;
const RESPONSE_SECONDS = 0.08;
const MAX_FRAME_SECONDS = 0.032;

/** Scrolls the list gradually while a node is dragged near a scroll area's edge. */
@Injectable()
export class DragAutoScrollService {
  private readonly document = inject(DOCUMENT);
  private readonly destroyRef = inject(DestroyRef);
  private readonly view = this.document.defaultView;
  private listening = false;
  private dragged: HTMLElement | null = null;
  private pointer: { x: number; y: number } | null = null;
  private targets: ScrollTarget[] = [];
  private activeTarget: ScrollTarget | null = null;
  private frame: number | null = null;
  private lastTimestamp: number | null = null;
  private velocity = 0;

  /** Installs for this editor instance; only drags from its node list are handled. */
  listen(host: HTMLElement): void {
    if (!this.view || this.listening) return;
    this.listening = true;
    const subscription = new AbortController();
    const capture = { capture: true, signal: subscription.signal };
    host.addEventListener('dragstart', this.begin, { signal: subscription.signal });
    this.document.addEventListener('dragover', this.move, capture);
    this.document.addEventListener('drag', this.move, capture);
    this.document.addEventListener('drop', this.stop, { signal: subscription.signal });
    this.document.addEventListener('dragend', this.stop, { signal: subscription.signal });
    this.document.addEventListener('keydown', this.onKeydown, capture);
    this.document.addEventListener('visibilitychange', this.onVisibilityChange, capture);
    this.destroyRef.onDestroy(() => {
      subscription.abort();
      this.stop();
    });
  }

  private readonly begin = (event: DragEvent): void => {
    if (!this.view || event.defaultPrevented || !(event.target instanceof Element)) return;
    const dragged = event.target.closest<HTMLElement>('.node-list > ul > li[draggable="true"]');
    // The drag itself remains available; reduced-motion users retain the move menu.
    if (!dragged || this.view.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return;
    this.stop();
    const elements: HTMLElement[] = [];
    for (let element = dragged.parentElement; element; element = element.parentElement) {
      const overflow = this.view.getComputedStyle(element).overflowY;
      if (
        element.scrollHeight > element.clientHeight &&
        (element === this.document.scrollingElement || /auto|scroll/.test(overflow))
      ) {
        elements.push(element);
      }
    }
    if (!elements.length) return;
    this.targets = elements.map(element => ({
      element,
      position: element.scrollTop,
      restore: this.controlScroll(element),
    }));
    this.dragged = dragged;
    this.frame = this.view.requestAnimationFrame(this.tick);
  };

  private readonly move = (event: DragEvent): void => {
    if (!this.dragged) return;
    this.pointer = { x: event.clientX, y: event.clientY };
  };

  private readonly onKeydown = (event: KeyboardEvent): void => {
    if (event.key === 'Escape') this.stop();
  };

  private readonly onVisibilityChange = (): void => {
    if (this.document.hidden) this.stop();
  };

  private readonly tick = (timestamp: number): void => {
    if (!this.view || !this.dragged?.isConnected) {
      this.stop();
      return;
    }
    const seconds =
      this.lastTimestamp === null
        ? 0
        : Math.min((timestamp - this.lastTimestamp) / 1000, MAX_FRAME_SECONDS);
    this.lastTimestamp = timestamp;
    this.advance(seconds);
    this.frame = this.view.requestAnimationFrame(this.tick);
  };

  private advance(seconds: number): void {
    for (const target of this.targets) {
      const wanted = this.speedAtPointer(target.element);
      const maximum = Math.max(0, target.element.scrollHeight - target.element.clientHeight);
      if (!wanted || (wanted < 0 ? target.position <= 0 : target.position >= maximum)) continue;
      if (target !== this.activeTarget || Math.sign(wanted) !== Math.sign(this.velocity)) {
        this.velocity = 0;
      }
      this.activeTarget = target;
      const response = 1 - Math.exp(-seconds / RESPONSE_SECONDS);
      this.velocity += (wanted - this.velocity) * response;
      target.position = Math.max(0, Math.min(maximum, target.position + this.velocity * seconds));
      target.element.scrollTop = target.position;
      return;
    }
    this.velocity = 0;
    this.activeTarget = null;
  }

  private speedAtPointer(element: HTMLElement): number {
    const view = this.view;
    const pointer = this.pointer;
    if (!view || !pointer) return 0;
    const isViewport = element === this.document.scrollingElement;
    const rect = element.getBoundingClientRect();
    const top = isViewport ? 0 : Math.max(0, rect.top + element.clientTop);
    const bottom = isViewport
      ? view.innerHeight
      : Math.min(view.innerHeight, rect.top + element.clientTop + element.clientHeight);
    // Drag events can stop firing once the pointer leaves the viewport. Keep scrolling from the
    // last edge coordinate, while still using the latest dragover coordinates whenever available.
    const y = Math.min(bottom, Math.max(top, pointer.y));
    // Keep the upper and lower activation zones apart on short scroll areas.
    const edge = Math.min(EDGE_DISTANCE_PX, (bottom - top) * 0.45);
    if (edge <= 0) return 0;
    let proximity = 0;
    if (y < top + edge) proximity = -(top + edge - y) / edge;
    else if (y > bottom - edge) proximity = (y - bottom + edge) / edge;
    const maximum = MAX_SPEED_PX_PER_SECOND;
    return Math.sign(proximity) * Math.abs(proximity) ** 0.4 * maximum;
  }

  /** Suspend native acceleration while retaining programmatic scrolling and scrollbar space. */
  private controlScroll(element: HTMLElement): () => void {
    const style = element.style;
    const properties = ['scrollbar-gutter', 'scroll-behavior', 'overflow-y'] as const;
    const previous = properties.map(name => ({
      name,
      value: style.getPropertyValue(name),
      priority: style.getPropertyPriority(name),
    }));
    const computed = this.view?.getComputedStyle(element);
    const gutter =
      element === this.document.scrollingElement
        ? (this.view?.innerWidth ?? element.clientWidth) - element.clientWidth
        : element.offsetWidth -
          element.clientWidth -
          (parseFloat(computed?.borderLeftWidth ?? '0') || 0) -
          (parseFloat(computed?.borderRightWidth ?? '0') || 0);
    if (gutter > 0) {
      const existing = computed?.getPropertyValue('scrollbar-gutter') ?? '';
      style.setProperty(
        'scrollbar-gutter',
        existing.includes('stable') ? existing : 'stable',
        'important',
      );
    }
    style.setProperty('scroll-behavior', 'auto', 'important');
    style.setProperty('overflow-y', 'hidden', 'important');
    return (): void => {
      for (const { name, value, priority } of previous) {
        if (value) style.setProperty(name, value, priority);
        else style.removeProperty(name);
      }
    };
  }

  private readonly stop = (): void => {
    if (this.frame !== null) this.view?.cancelAnimationFrame(this.frame);
    this.frame = null;
    this.lastTimestamp = null;
    this.dragged = null;
    this.pointer = null;
    this.velocity = 0;
    this.activeTarget = null;
    for (const target of this.targets) target.restore();
    this.targets = [];
  };
}
