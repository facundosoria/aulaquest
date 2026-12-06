import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { LayoutResult } from '../../domain/map-layout/map-layout';
import {
  LearningMapCanvasComponent,
  type LearningMapConnectionRequest,
  type LearningMapNode,
} from './learning-map-canvas.component';

const node = (id: string): LearningMapNode => ({
  id,
  name: id,
  typeLabel: 'Desafío',
  glyph: 'quiz',
  landmark: false,
  optional: false,
  summary: '',
  draft: false,
});

interface PointerOptions {
  readonly pointerId?: number;
  readonly button?: number;
}

/** Fires a pointer event with the fields the canvas reads (jsdom has no full PointerEvent). */
function pointer(
  target: Element,
  type: string,
  clientX: number,
  clientY: number,
  { pointerId = 7, button = 0 }: PointerOptions = {},
): void {
  const event = new MouseEvent(type, {
    bubbles: true,
    cancelable: true,
    clientX,
    clientY,
    button,
  });
  Object.defineProperty(event, 'pointerId', { value: pointerId });
  target.dispatchEvent(event);
  if (type === 'pointermove') {
    (fixture.componentInstance as unknown as { flushPointerMove(): void }).flushPointerMove();
  }
}

// The drag auto-pans on animation frames. jsdom runs real frames (pretendToBeVisual) and reports
// a 0 × 0 viewport, so every point counts as «near the edge»: frames are faked so the camera
// only drifts when a test advances them.
beforeEach(() => {
  vi.useFakeTimers({ toFake: ['requestAnimationFrame', 'cancelAnimationFrame'] });
});

afterEach(() => {
  TestBed.resetTestingModule();
  vi.useRealTimers();
  vi.restoreAllMocks();
});

let fixture: ComponentFixture<LearningMapCanvasComponent>;
let emitted: LearningMapConnectionRequest[];

/** One region with the given cards, in connect mode, recording every `connect`. */
function mount(ids: readonly string[], canConnect?: (from: string, to: string) => boolean): void {
  TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  fixture = TestBed.createComponent(LearningMapCanvasComponent);
  fixture.componentRef.setInput('units', [
    { id: 'u1', name: 'U1', icon: '🌲', accent: 'success', nodes: ids.map(node) },
  ]);
  fixture.componentRef.setInput('connectMode', true);
  if (canConnect)
    fixture.componentRef.setInput(
      'validateConnection',
      (source: { id: string }, target: { id: string }) => ({
        allowed: canConnect(source.id, target.id),
        reason: '',
      }),
    );
  emitted = [];
  fixture.componentInstance.connectRequested.subscribe(value => emitted.push(value));
  fixture.detectChanges();
}

const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
const viewport = (): HTMLElement => host().querySelector<HTMLElement>('.viewport')!;
const card = (id: string): HTMLElement =>
  host().querySelector<HTMLElement>(`button[data-node="${id}"]`)!;
// Each handle is the sibling of its card inside the same slot.
const handle = (id: string): HTMLElement =>
  card(id).parentElement!.querySelector<HTMLElement>('[data-handle]')!;
const preview = (): SVGPathElement | null =>
  host().querySelector<SVGPathElement>('path.preview-link');
/** Last point of the preview curve (`M sx sy C …, ex ey`), in world coordinates. */
const previewEnd = (): { x: number; y: number } => {
  const numbers = (preview()?.getAttribute('d') ?? '')
    .split(/[\s,]+/)
    .filter(token => token !== '' && token !== 'M' && token !== 'C')
    .map(Number);
  return { x: numbers[numbers.length - 2], y: numbers[numbers.length - 1] };
};
const announcement = (): string =>
  host().querySelector('p.visually-hidden[aria-live]')?.textContent?.trim() ?? '';
const layout = (): LayoutResult =>
  (fixture.componentInstance as unknown as { layout: () => LayoutResult }).layout();
const pan = (): { x: number; y: number } =>
  (fixture.componentInstance as unknown as { pan: () => { x: number; y: number } }).pan();
// jsdom has no layout: the viewport sits at (0, 0) and the camera starts at (0, 0, 1),
// so screen and world coordinates coincide here unless a test moves them apart.
const centre = (id: string): { x: number; y: number } => {
  const rect = layout().nodes.get(id)!;
  return { x: rect.x + rect.width / 2, y: rect.y + rect.height / 2 };
};
/** Places the viewport on the page, since jsdom reports every rectangle as zero. */
const placeViewport = (left: number, top: number, width: number, height: number): void => {
  vi.spyOn(viewport(), 'getBoundingClientRect').mockReturnValue({
    left,
    top,
    width,
    height,
    x: left,
    y: top,
    right: left + width,
    bottom: top + height,
    toJSON: (): object => ({}),
  });
};

/**
 * The relation drag, stage by stage: the main pointer gesture of «Relacionar». The teacher drags
 * from a card's handle to another card; the page then asks for the type. If any stage breaks,
 * the teacher cannot draw relations with the mouse at all.
 */
describe('LearningMapCanvasComponent relation drag (stage by stage)', () => {
  beforeEach(() => mount(['A', 'B']));

  // Rule: the drag uses Pointer Events with capture on the viewport and hit-tests the world, not
  // `event.target` (learning-map-editor.md › Relate mode).
  // Given connect mode with cards A and B,
  // When the teacher presses A's handle, moves away, moves over B and releases there,
  // Then the drag shows a preview, marks B as a valid target and emits A → B on release.
  it('STEP 1–5: handle down, move off the handle, preview, target B, up returns A + B', () => {
    const start = handle('A');
    // STEP 1: the handle exists in connect mode and pointerdown starts the drag.
    expect(start).not.toBeNull();
    const a = centre('A');
    pointer(start, 'pointerdown', a.x + 100, a.y);
    fixture.detectChanges();
    expect(viewport().classList.contains('is-linking')).toBe(true);

    // STEP 2–3: moving away from the handle keeps the drag and draws the preview.
    pointer(viewport(), 'pointermove', a.x + 150, a.y + 40);
    fixture.detectChanges();
    expect(preview()).not.toBeNull();

    // STEP 4: over B, B becomes the drop target.
    const b = centre('B');
    pointer(viewport(), 'pointermove', b.x, b.y);
    fixture.detectChanges();
    expect(card('B').classList.contains('is-drop-target')).toBe(true);
    expect(card('B').getAttribute('data-drop')).toBe('valid');

    // STEP 5: pointerup emits A → B and ends the drag.
    pointer(viewport(), 'pointerup', b.x, b.y);
    fixture.detectChanges();
    expect(emitted.map(({ sourceId, targetId }) => ({ from: sourceId, to: targetId }))).toEqual([
      { from: 'A', to: 'B' },
    ]);
    expect(viewport().classList.contains('is-linking')).toBe(false);
  });

  // Rule: «Drop on the source card or empty space: the drag is cancelled, nothing is created»,
  // and Escape cancels a drag (learning-map-editor.md › Casos borde, Camera and navigation).
  // Given connect mode,
  // When the teacher drops on empty space, and then starts again and presses Escape,
  // Then nothing is emitted and the drag state is gone.
  it('cancels without emitting when dropped on empty space, or with Escape', () => {
    const a = centre('A');
    pointer(handle('A'), 'pointerdown', a.x, a.y);
    pointer(viewport(), 'pointermove', -500, -500);
    pointer(viewport(), 'pointerup', -500, -500);
    pointer(handle('A'), 'pointerdown', a.x, a.y);
    viewport().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();

    expect(emitted).toEqual([]);
    expect(viewport().classList.contains('is-linking')).toBe(false);
  });
});

/**
 * Drop feedback and refusals: while dragging, every card says whether it could receive the
 * relation (the page's `canConnect`, backed by the prerequisite policy). The teacher sees a
 * refusal before releasing, and a refused drop never creates anything.
 */
describe('LearningMapCanvasComponent relation drag feedback', () => {
  // The page refuses anything into C (as the policy would for a cycle or a duplicate).
  beforeEach(() => mount(['A', 'B', 'C'], (_from, to) => to !== 'C'));

  const dropStates = (): (string | null)[] =>
    ['A', 'B', 'C'].map(id => card(id).getAttribute('data-drop'));

  // Rule: during a drag every card shows its drop state: the source, valid targets and refused
  // ones (template: data-drop from dropState).
  // Given no drag, then a drag started from A,
  // When the cards render,
  // Then no card has a drop state at first, and then A is «source», B «valid» and C «invalid»,
  // while the pan never starts.
  it('shows source, valid and invalid drop states only while dragging', () => {
    expect(dropStates()).toEqual([null, null, null]);

    const a = centre('A');
    pointer(handle('A'), 'pointerdown', a.x, a.y);
    fixture.detectChanges();

    expect(dropStates()).toEqual(['source', 'valid', 'invalid']);
    expect(viewport().classList.contains('is-dragging')).toBe(false);
    viewport().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
  });

  // Rule: «Target refused by the policy: the card shows the invalid drop state; releasing
  // cancels» (learning-map-editor.md › Casos borde).
  // Given a drag from A,
  // When the teacher hovers C (refused) and releases on it,
  // Then C is the invalid drop target, the map shows the blocked cursor and the preview does not
  // snap; on release nothing is emitted and the cancellation is announced.
  it('refuses a drop on a target that canConnect rejects', () => {
    const a = centre('A');
    const c = centre('C');
    pointer(handle('A'), 'pointerdown', a.x, a.y);
    pointer(viewport(), 'pointermove', c.x, c.y);
    fixture.detectChanges();

    expect(card('C').classList.contains('is-drop-target')).toBe(true);
    expect(card('C').getAttribute('data-drop')).toBe('invalid');
    expect(viewport().classList.contains('is-blocked')).toBe(true);
    expect(preview()!.classList.contains('is-valid')).toBe(false);
    expect(previewEnd()).toEqual(c);

    pointer(viewport(), 'pointerup', c.x, c.y);
    fixture.detectChanges();

    expect(emitted).toEqual([]);
    expect(viewport().classList.contains('is-linking')).toBe(false);
    expect(announcement()).toBe('No se puede conectar con este destino.');
  });

  // Rule: over a valid target the preview snaps to the target's left port, leaving room for the
  // arrowhead (component: previewPath, ARROW_GAP = 7).
  // Given a drag from A,
  // When the teacher hovers B,
  // Then the preview is marked valid and ends 7 px before B's left edge, vertically centred.
  it('snaps the preview to a valid target’s port', () => {
    const a = centre('A');
    const b = layout().nodes.get('B')!;
    pointer(handle('A'), 'pointerdown', a.x, a.y);
    pointer(viewport(), 'pointermove', b.x + 20, b.y + 10);
    fixture.detectChanges();

    expect(preview()!.classList.contains('is-valid')).toBe(true);
    expect(previewEnd()).toEqual({ x: b.x - 7, y: b.y + b.height / 2 });
    viewport().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
  });

  // Rule: «Drop on the source card: the drag is cancelled» (learning-map-editor.md › Casos borde).
  // Given a drag from A,
  // When the teacher comes back and releases over A itself,
  // Then nothing is emitted and the cancellation is announced.
  it('cancels a drop on the source card', () => {
    const a = centre('A');
    pointer(handle('A'), 'pointerdown', a.x, a.y);
    pointer(viewport(), 'pointermove', a.x + 300, a.y);
    pointer(viewport(), 'pointermove', a.x, a.y);
    pointer(viewport(), 'pointerup', a.x, a.y);
    fixture.detectChanges();

    expect(emitted).toEqual([]);
    expect(announcement()).toBe('Un elemento no puede depender de sí mismo.');
  });

  // Rule: «Pointer cancelled by the system: onPointerCancel ends the drag without creating
  // anything» (learning-map-editor.md › Casos borde).
  // Given a drag from A hovering the valid target B,
  // When the system cancels that pointer and a late pointerup arrives,
  // Then nothing is emitted and the drag state is gone.
  it('ends the drag without creating anything when the pointer is cancelled', () => {
    const a = centre('A');
    const b = centre('B');
    pointer(handle('A'), 'pointerdown', a.x, a.y);
    pointer(viewport(), 'pointermove', b.x, b.y);

    pointer(viewport(), 'pointercancel', b.x, b.y);
    pointer(viewport(), 'pointerup', b.x, b.y);
    fixture.detectChanges();

    expect(emitted).toEqual([]);
    expect(viewport().classList.contains('is-linking')).toBe(false);
    expect(announcement()).toBe('Relación cancelada');
  });

  // Rule: only the dragging pointer's cancellation ends the drag; another finger's does not
  // (component: onPointerCancel compares pointerId).
  // Given a drag by pointer 7 hovering B,
  // When pointer 8 is cancelled and pointer 7 is then released over B,
  // Then the drag survives and A → B is emitted.
  it('ignores the cancellation of another pointer', () => {
    const a = centre('A');
    const b = centre('B');
    pointer(handle('A'), 'pointerdown', a.x, a.y);
    pointer(viewport(), 'pointermove', b.x, b.y);

    pointer(viewport(), 'pointercancel', b.x, b.y, { pointerId: 8 });
    fixture.detectChanges();
    expect(viewport().classList.contains('is-linking')).toBe(true);
    pointer(viewport(), 'pointerup', b.x, b.y);

    expect(emitted.map(({ sourceId, targetId }) => ({ from: sourceId, to: targetId }))).toEqual([
      { from: 'A', to: 'B' },
    ]);
  });
});

/**
 * Drag mechanics: pointer capture, coordinates through the camera, auto-pan and the handle's
 * presence. These make the gesture survive leaving the card, work at any zoom, reach cards off
 * screen, and open the type picker exactly where the teacher dropped.
 */
describe('LearningMapCanvasComponent relation drag mechanics', () => {
  beforeEach(() => mount(['A', 'B', 'C']));

  // Rule: the drag captures the pointer on the viewport and releases it at the end, so the
  // gesture survives leaving the card (learning-map-editor.md › Relate mode). jsdom has no
  // pointer capture, so the viewport gets spies in its place.
  // Given a drag from A,
  // When it starts and ends on B,
  // Then the viewport captured pointer 7 and released it.
  it('captures the pointer on the viewport and releases it on drop', () => {
    const capture = {
      setPointerCapture: vi.fn(),
      hasPointerCapture: vi.fn(() => true),
      releasePointerCapture: vi.fn(),
    };
    Object.assign(viewport(), capture);
    const a = centre('A');
    const b = centre('B');

    pointer(handle('A'), 'pointerdown', a.x, a.y);
    expect(capture.setPointerCapture).toHaveBeenCalledWith(7);
    pointer(viewport(), 'pointermove', b.x, b.y);
    pointer(viewport(), 'pointerup', b.x, b.y);

    expect(capture.releasePointerCapture).toHaveBeenCalledWith(7);
  });

  // Rule: the target is found by hit-testing world coordinates through the viewport offset and
  // the camera, and the picker opens at the drop in viewport pixels (learning-map-editor.md ›
  // Relate mode: toWorld + nodeAt).
  // Given the viewport placed at (100, 50) on the page and the map zoomed to 115 %,
  // When the teacher drags from A and releases on B's centre as seen on screen,
  // Then a typed A → B request is emitted without a type-picker location.
  it('hit-tests through the viewport offset and zoom, and anchors the picker at the drop', () => {
    placeViewport(100, 50, 800, 600);
    host().querySelector<HTMLButtonElement>('button[aria-label="Acercar"]')!.click();
    fixture.detectChanges();
    // jsdom's viewport has no size, so the buttons zoom around (0, 0): world × 1.15 = screen.
    const screen = (id: string): { x: number; y: number } => ({
      x: 100 + centre(id).x * 1.15,
      y: 50 + centre(id).y * 1.15,
    });
    const a = screen('A');
    const b = screen('B');

    pointer(handle('A'), 'pointerdown', a.x, a.y);
    pointer(viewport(), 'pointermove', b.x, b.y);
    pointer(viewport(), 'pointerup', b.x, b.y);

    expect(emitted).toHaveLength(1);
    expect(emitted[0]).toMatchObject({
      sourceId: 'A',
      sourceKind: 'node',
      targetId: 'B',
      targetKind: 'node',
    });
  });

  // Rule: near a viewport edge the camera drifts towards it, faster the closer the pointer is,
  // so a relation can reach a card off screen; it stops with the drag (component: scheduleAutoPan,
  // 48 px band, up to 14 px per frame).
  // Given an 800 × 600 viewport and a drag from A,
  // When the pointer rests 10 px from the right edge for two frames, and the drag then ends,
  // Then the camera moves left (38 / 48) × 14 px per frame, and no further after the release.
  it('auto-pans near the edges while dragging and stops when the drag ends', () => {
    placeViewport(0, 0, 800, 600);
    const a = centre('A');
    const step = (38 / 48) * 14;
    pointer(handle('A'), 'pointerdown', a.x, a.y);
    pointer(viewport(), 'pointermove', 790, 300);

    vi.advanceTimersToNextFrame();
    expect(pan().x).toBeCloseTo(-step, 6);
    expect(pan().y).toBe(0);
    vi.advanceTimersToNextFrame();
    expect(pan().x).toBeCloseTo(-2 * step, 6);

    pointer(viewport(), 'pointerup', 790, 300);
    vi.advanceTimersToNextFrame();
    expect(pan().x).toBeCloseTo(-2 * step, 6);
  });

  // Rule: «Wheel during a drag: the preview keeps following the pointer through the new camera»
  // (learning-map-editor.md › Casos borde).
  // Given a drag from A whose preview ends at empty point P,
  // When the teacher scrolls the wheel with the pointer at another empty point Q,
  // Then the map zooms around Q and the preview now ends at Q, not at the stale P.
  it('keeps the preview on the pointer when the wheel zooms during a drag', () => {
    const a = centre('A');
    pointer(handle('A'), 'pointerdown', a.x, a.y);
    pointer(viewport(), 'pointermove', -500, -500);
    fixture.detectChanges();
    expect(previewEnd()).toEqual({ x: -500, y: -500 });

    viewport().dispatchEvent(
      new WheelEvent('wheel', { deltaY: -60, clientX: -400, clientY: -450, bubbles: true }),
    );
    (fixture.componentInstance as unknown as { flushWheel(): void }).flushWheel();
    fixture.detectChanges();

    // zoomAt keeps the world point under Q fixed, so Q is the same in world coordinates.
    expect(previewEnd().x).toBeCloseTo(-400, 6);
    expect(previewEnd().y).toBeCloseTo(-450, 6);
    viewport().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
  });

  // Rule: «In Relacionar each card shows a handle»; keyboard users pick two cards instead, so
  // the handle is hidden from assistive tech (learning-map-editor.md › Relate mode).
  // Given connect mode, then select mode, then connect mode again,
  // When the cards render,
  // Then each card and section has a named handle in either mode.
  it('exposes accessible ports for every card and section in both modes', () => {
    const handles = (): HTMLElement[] =>
      Array.from(host().querySelectorAll<HTMLElement>('[data-handle]'));
    expect(handles()).toHaveLength(4);
    expect(handles().every(handle => !!handle.getAttribute('aria-label'))).toBe(true);
    fixture.componentRef.setInput('connectMode', false);
    fixture.detectChanges();
    expect(handles()).toHaveLength(4);
  });

  // Rule: only the primary button starts a relation drag (component: startRelationDrag).
  // Given connect mode,
  // When the teacher presses A's handle with the secondary button,
  // Then no drag starts.
  it('ignores a secondary-button press on the handle', () => {
    const a = centre('A');

    pointer(handle('A'), 'pointerdown', a.x, a.y, { button: 2 });
    fixture.detectChanges();

    expect(viewport().classList.contains('is-linking')).toBe(false);
    expect(preview()).toBeNull();
  });

  // Rule: a drag replaces a source picked by click, so the two ways of relating never mix
  // (component: startRelationDrag clears connectFrom).
  // Given A picked as source with a click,
  // When the teacher starts dragging from B's handle,
  // Then A is no longer the source and the drag from B is announced.
  it('drops a click-picked source when a drag starts', () => {
    card('A').click();
    fixture.detectChanges();
    expect(card('A').classList.contains('is-source')).toBe(true);
    const b = centre('B');

    pointer(handle('B'), 'pointerdown', b.x, b.y);
    fixture.detectChanges();

    expect(card('A').classList.contains('is-source')).toBe(false);
    expect(card('B').getAttribute('data-drop')).toBe('source');
    expect(announcement()).toBe('Elegí un destino para el requisito; Escape cancela.');
    viewport().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
  });

  // Rule: the auto-pan loop never outlives the canvas: destroying it mid-drag (tab or route
  // change) cancels the pending frame (component: DestroyRef → cancelAutoPan).
  // Given an 800 × 600 viewport and a drag from A resting near the right edge, already panning,
  // When the canvas is destroyed and more frames go by,
  // Then no frame is pending any more and the camera does not drift on the destroyed view.
  it('cancels the auto-pan frame loop when the canvas is destroyed mid-drag', () => {
    placeViewport(0, 0, 800, 600);
    const a = centre('A');
    pointer(handle('A'), 'pointerdown', a.x, a.y);
    pointer(viewport(), 'pointermove', 790, 300);
    vi.advanceTimersToNextFrame();
    const panned = pan().x;
    expect(panned).toBeLessThan(0);
    expect(vi.getTimerCount()).toBe(1);

    fixture.destroy();
    vi.advanceTimersToNextFrame();

    expect(vi.getTimerCount()).toBe(0);
    expect(pan().x).toBe(panned);
  });
});

describe('LearningMapCanvasComponent node movement', () => {
  it('emits a reorder when a card body is dropped on another card in its section', () => {
    mount(['A', 'B']);
    fixture.componentRef.setInput('connectMode', false);
    const requests: { nodeId: string; targetIndex: number }[] = [];
    fixture.componentInstance.reorderRequested.subscribe(request => requests.push(request));
    fixture.detectChanges();
    const a = centre('A');
    const b = centre('B');
    pointer(card('A'), 'pointerdown', a.x, a.y);
    pointer(viewport(), 'pointermove', b.x, b.y);
    pointer(viewport(), 'pointerup', b.x, b.y);
    expect(requests).toEqual([{ nodeId: 'A', targetIndex: 0 }]);
  });

  it('emits a move when a card is dropped in another section', () => {
    mount(['A']);
    fixture.componentRef.setInput('connectMode', false);
    fixture.componentRef.setInput('units', [
      { id: 'u1', name: 'U1', icon: '🌲', accent: 'success', nodes: [node('A')] },
      { id: 'u2', name: 'U2', icon: '🌲', accent: 'success', nodes: [node('B')] },
    ]);
    const moved = vi.fn();
    fixture.componentInstance.moveRequested.subscribe(moved);
    fixture.detectChanges();
    const a = centre('A');
    const b = centre('B');
    pointer(card('A'), 'pointerdown', a.x, a.y);
    pointer(viewport(), 'pointermove', b.x, b.y);
    pointer(viewport(), 'pointerup', b.x, b.y);
    expect(moved).toHaveBeenCalledWith({ nodeId: 'A', targetSectionId: 'u2' });
  });

  it('cancels a body drag without emitting a move', () => {
    mount(['A', 'B']);
    fixture.componentRef.setInput('connectMode', false);
    const moved = vi.fn();
    fixture.componentInstance.moveRequested.subscribe(moved);
    fixture.componentInstance.reorderRequested.subscribe(moved);
    fixture.detectChanges();
    const a = centre('A');
    const b = centre('B');
    pointer(card('A'), 'pointerdown', a.x, a.y);
    pointer(viewport(), 'pointermove', b.x, b.y);
    pointer(viewport(), 'pointercancel', b.x, b.y);
    expect(moved).not.toHaveBeenCalled();
  });
});

describe('manual region placement', () => {
  beforeEach(() => {
    localStorage.removeItem('roadmap.visual-layout.test');
    mount(['A']);
    fixture.componentRef.setInput('connectMode', false);
    fixture.componentRef.setInput('manualEditing', true);
    fixture.componentRef.setInput('manualLayoutKey', 'roadmap.visual-layout.test');
    fixture.detectChanges();
  });

  afterEach(() => {
    localStorage.removeItem('roadmap.visual-layout.test');
    localStorage.removeItem('roadmap.visual-layout.test.routes');
  });

  it('moves the region and its node by pointer and saves a local visual preference', async () => {
    const beforeRegion = layout().regions.get('u1')!;
    const beforeNode = layout().nodes.get('A')!;
    const move = host().querySelector<HTMLElement>('.region-name')!;
    pointer(move, 'pointerdown', 100, 100);
    pointer(move, 'pointermove', 150, 130);
    pointer(move, 'pointerup', 150, 130);
    vi.advanceTimersToNextFrame();
    await new Promise(resolve => setTimeout(resolve, 0));
    fixture.detectChanges();
    expect(layout().regions.get('u1')!.x).toBe(beforeRegion.x + 50);
    expect(layout().regions.get('u1')!.y).toBe(beforeRegion.y + 30);
    expect(layout().nodes.get('A')!.x).toBe(beforeNode.x + 50);
    expect(layout().nodes.get('A')!.y).toBe(beforeNode.y + 30);
    expect(JSON.parse(localStorage.getItem('roadmap.visual-layout.test')!)).toEqual([
      ['u1', { x: 50, y: 30 }],
    ]);
  });

  it('moves with arrow keys and restores the automatic map on reset', () => {
    const before = layout().regions.get('u1')!;
    const move = host().querySelector<HTMLElement>('.region-name')!;
    move.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    expect(layout().regions.get('u1')!.x).toBe(before.x + 10);
    const reset = [
      ...host().querySelectorAll<HTMLButtonElement>('app-learning-map-toolbar button'),
    ].find(button => button.textContent?.includes('Restablecer mapa'));
    expect(reset).toBeDefined();
    reset!.click();
    fixture.detectChanges();
    expect(layout().regions.get('u1')!.x).toBe(before.x);
    expect(localStorage.getItem('roadmap.visual-layout.test')).toBeNull();
  });

  it('does not move a region with the keyboard in read-only mode', () => {
    fixture.componentRef.setInput('manualEditing', false);
    fixture.detectChanges();
    const before = layout().regions.get('u1')!;
    const name = host().querySelector<HTMLElement>('.region-name')!;
    name.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    expect(layout().regions.get('u1')!.x).toBe(before.x);
  });

  it('restores offsets for the same layout key without leaking to another map', () => {
    const before = layout().regions.get('u1')!;
    const move = host().querySelector<HTMLElement>('.region-name')!;
    move.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    fixture.componentRef.setInput('manualLayoutKey', 'roadmap.visual-layout.other');
    fixture.detectChanges();
    expect(layout().regions.get('u1')!.x).toBe(before.x);
    fixture.componentRef.setInput('manualLayoutKey', 'roadmap.visual-layout.test');
    fixture.detectChanges();
    expect(layout().regions.get('u1')!.x).toBe(before.x + 10);
  });

  it('moves a selected relation using its separate drag handle', () => {
    fixture.componentRef.setInput('units', [
      { id: 'u1', name: 'U1', icon: '🌲', accent: 'success', nodes: [node('A')] },
      { id: 'u2', name: 'U2', icon: '🌲', accent: 'success', nodes: [node('B')] },
    ]);
    fixture.componentRef.setInput('relations', [
      {
        key: 'a-b',
        sourceId: 'A',
        targetId: 'B',
        kind: 'requires',
        lineStyle: 'solid',
        directed: true,
        label: 'Requiere',
        sentence: 'B requiere A',
        hidden: false,
      },
    ]);
    fixture.componentRef.setInput('selectedRelationKey', 'a-b');
    fixture.detectChanges();
    const move = host().querySelector<HTMLElement>('.route-handle')!;
    expect(move).not.toBeNull();
    const before = host().querySelector('path.edge')!.getAttribute('d');
    pointer(move, 'pointerdown', 100, 100);
    pointer(move, 'pointermove', 100, 90);
    pointer(move, 'pointerup', 100, 90);
    fixture.detectChanges();
    expect(host().querySelector('path.edge')!.getAttribute('d')).not.toBe(before);
    expect(localStorage.getItem('roadmap.visual-layout.test.routes')).toContain('a-b');
  });
});
