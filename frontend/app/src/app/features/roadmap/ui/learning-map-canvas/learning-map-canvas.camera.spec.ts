import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { LayoutResult, MapRect } from '../../domain/map-layout/map-layout';
import {
  LearningMapCanvasComponent,
  type LearningMapNode,
  type LearningMapRelation,
  type LearningMapUnit,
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

const requires = (sourceId: string, targetId: string): LearningMapRelation => ({
  key: `REQUIRES:${sourceId}->${targetId}`,
  sourceId,
  targetId,
  kind: 'requires',
  lineStyle: 'solid',
  directed: true,
  label: 'Requiere',
  sentence: `«${targetId}» requiere «${sourceId}»`,
  hidden: false,
});

const UNITS: LearningMapUnit[] = [
  { id: 'u1', name: 'U1', icon: '🌲', accent: 'success', nodes: [node('A'), node('B'), node('C')] },
  { id: 'u2', name: 'U2', icon: '🌋', accent: 'warning', nodes: [node('D'), node('E')] },
];
const RELATIONS = [requires('A', 'B'), requires('B', 'C'), requires('C', 'D')];

/**
 * jsdom has no ResizeObserver and measures every element as 0 × 0. This stand-in lets a test
 * decide when the viewport gets a real size, the way a browser reports it after layout.
 */
class FakeResizeObserver {
  static current: FakeResizeObserver | null = null;
  readonly observe = vi.fn();
  readonly unobserve = vi.fn();
  readonly disconnect = vi.fn();

  constructor(private readonly callback: ResizeObserverCallback) {
    FakeResizeObserver.current = this;
  }

  resize(width: number, height: number): void {
    const entry = { contentRect: { width, height } } as unknown as ResizeObserverEntry;
    this.callback([entry], this);
  }
}

interface Camera {
  readonly x: number;
  readonly y: number;
  readonly zoom: number;
}

interface PointerOptions {
  readonly pointerId?: number;
  readonly button?: number;
}

/** Fires a pointer event with the fields the canvas reads (a MouseEvent plus `pointerId`). */
function pointer(
  target: Element,
  type: string,
  clientX: number,
  clientY: number,
  { pointerId = 1, button = 0 }: PointerOptions = {},
): void {
  const event = new MouseEvent(type, { bubbles: true, cancelable: true, clientX, clientY, button });
  Object.defineProperty(event, 'pointerId', { value: pointerId });
  target.dispatchEvent(event);
}

/** Fires a keydown; returns whether the canvas called preventDefault. */
function press(target: Element, key: string, init: KeyboardEventInit = {}): boolean {
  const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...init });
  target.dispatchEvent(event);
  return event.defaultPrevented;
}

let fixture: ComponentFixture<LearningMapCanvasComponent>;

beforeEach(() => {
  vi.stubGlobal('ResizeObserver', FakeResizeObserver);
  vi.stubGlobal('requestAnimationFrame', undefined);
  TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  fixture = TestBed.createComponent(LearningMapCanvasComponent);
  fixture.componentRef.setInput('units', UNITS);
  fixture.componentRef.setInput('relations', RELATIONS);
  fixture.detectChanges();
});

afterEach(() => {
  TestBed.resetTestingModule();
  FakeResizeObserver.current = null;
  vi.unstubAllGlobals();
});

const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
const viewport = (): HTMLElement => host().querySelector<HTMLElement>('.viewport')!;
const cards = (): HTMLButtonElement[] =>
  Array.from(host().querySelectorAll<HTMLButtonElement>('button[data-node]'));
const zoomLabel = (): string => host().querySelector('.zoom-value')?.textContent?.trim() ?? '';
const button = (label: string): HTMLButtonElement =>
  Array.from(host().querySelectorAll<HTMLButtonElement>('.zoom-tools button')).find(
    item => item.getAttribute('aria-label') === label || item.textContent?.trim() === label,
  )!;
const click = (label: string, times = 1): void => {
  for (let step = 0; step < times; step++) button(label).click();
  fixture.detectChanges();
};
// Camera and layout are protected signals: reading them gives exact numbers, where the CSS
// transform string would go through jsdom's style parser.
const canvas = (): {
  pan: () => { x: number; y: number };
  zoom: () => number;
  layout: () => LayoutResult;
} =>
  fixture.componentInstance as unknown as {
    pan: () => { x: number; y: number };
    zoom: () => number;
    layout: () => LayoutResult;
  };
const camera = (): Camera => ({ ...canvas().pan(), zoom: canvas().zoom() });
const content = (): MapRect => canvas().layout().content;
/** Gives the viewport a size, as the browser's ResizeObserver would after layout. */
const resize = (width: number, height: number): void => {
  FakeResizeObserver.current!.resize(width, height);
  fixture.detectChanges();
};
/** World point → viewport pixels through the current camera. */
const toScreen = (x: number, y: number): { x: number; y: number } => {
  const { x: panX, y: panY, zoom } = camera();
  return { x: x * zoom + panX, y: y * zoom + panY };
};

/**
 * Zoom controls: the buttons and keys the teacher uses to get closer or see the whole course.
 * The limits (35 %–160 %) keep cards readable on one end and the map overviewable on the other.
 */
describe('LearningMapCanvasComponent external selection', () => {
  it('opens collapsed ancestors before focusing a nested node', async () => {
    fixture.componentRef.setInput('units', [
      { ...UNITS[0], nodes: [] },
      {
        id: 'child',
        parentId: 'u1',
        name: 'Child',
        icon: '🌲',
        accent: 'success',
        nodes: [node('Z')],
      },
    ]);
    fixture.componentRef.setInput('initiallyCollapsed', ['u1', 'child']);
    fixture.detectChanges();
    fixture.componentInstance.focusElement({ id: 'Z', kind: 'node' });
    fixture.detectChanges();
    await fixture.whenStable();
    expect(host().querySelector('[data-node="Z"]')).not.toBeNull();
  });

  it('focuses a requested node through the canvas API', async () => {
    resize(800, 600);
    const card = cards()[0];
    const focus = vi.spyOn(card, 'focus');
    fixture.componentInstance.focusElement({ id: card.dataset['node']!, kind: 'node' });
    fixture.detectChanges();
    await fixture.whenStable();
    expect(focus).toHaveBeenCalled();
  });
});

describe('LearningMapCanvasComponent viewport resize', () => {
  it('preserves the world point at the viewport centre', () => {
    resize(800, 600);
    const before = camera();
    const x = (400 - before.x) / before.zoom;
    const y = (300 - before.y) / before.zoom;
    resize(600, 600);
    const after = camera();
    expect((300 - after.x) / after.zoom).toBeCloseTo(x);
    expect((300 - after.y) / after.zoom).toBeCloseTo(y);
  });
});

describe('LearningMapCanvasComponent zoom controls', () => {
  // Rule: «Acercar» zooms 15 % per press up to MAX_ZOOM 1.6 (learning-map-layout.md › Camera
  // math; map-camera.ts).
  // Given the map at 100 %,
  // When the teacher presses «Acercar» five times,
  // Then the label reads 115, 132, 152 and then stays at 160 %.
  it('zooms in by 15 % per press and stops at 160 %', () => {
    const steps: string[] = [];
    for (let step = 0; step < 5; step++) {
      click('Acercar');
      steps.push(zoomLabel());
    }

    expect(steps).toEqual(['115%', '132%', '152%', '160%', '160%']);
    expect(camera().zoom).toBe(1.6);
  });

  // Rule: «Alejar» zooms out down to MIN_ZOOM 0.35 (learning-map-editor.md › Camera and
  // navigation).
  // Given the map at 100 %,
  // When the teacher presses «Alejar» nine times,
  // Then the zoom bottoms out at 35 % and does not go lower.
  it('zooms out down to 35 % and no further', () => {
    const steps: string[] = [];
    for (let step = 0; step < 9; step++) {
      click('Alejar');
      steps.push(zoomLabel());
    }

    expect(steps).toEqual(['87%', '76%', '66%', '57%', '50%', '43%', '38%', '35%', '35%']);
    expect(camera().zoom).toBe(0.35);
  });

  // Rule: the zoom buttons zoom around the viewport centre, so what the teacher is looking at
  // stays in the middle (component: zoomBy → zoomAt at width / 2, height / 2).
  // Given an 800 × 600 viewport, framed by the initial fit,
  // When the teacher presses «Acercar»,
  // Then the world point at the centre of the screen is still there.
  it('zooms the buttons around the centre of the viewport', () => {
    resize(800, 600);
    const before = camera();
    const centre = { x: (400 - before.x) / before.zoom, y: (300 - before.y) / before.zoom };

    click('Acercar');

    const after = toScreen(centre.x, centre.y);
    expect(camera().zoom).toBeCloseTo(before.zoom * 1.15, 6);
    expect(after.x).toBeCloseTo(400, 6);
    expect(after.y).toBeCloseTo(300, 6);
  });

  // Rule: `+` (or `=`) and `-` zoom while the map has focus; with Ctrl, Meta or Alt they belong
  // to the browser's own zoom (learning-map-editor.md › Camera and navigation).
  // Given the map at 100 %,
  // When the teacher presses `+`, `=`, `-` and then Ctrl + `+`,
  // Then the zoom goes 115, 132, 115 % and the Ctrl press is left alone.
  it('zooms with + = and - keys, leaving Ctrl + + to the browser', () => {
    expect(press(viewport(), '+')).toBe(true);
    fixture.detectChanges();
    expect(zoomLabel()).toBe('115%');
    press(viewport(), '=');
    fixture.detectChanges();
    expect(zoomLabel()).toBe('132%');
    press(viewport(), '-');
    fixture.detectChanges();
    expect(zoomLabel()).toBe('115%');

    expect(press(viewport(), '+', { ctrlKey: true })).toBe(false);
    fixture.detectChanges();
    expect(zoomLabel()).toBe('115%');
  });

  // Rule: the shortcuts work from anywhere inside the map, such as a focused card (the keydown
  // listener is on the viewport).
  // Given focus on a card,
  // When the teacher presses `-`,
  // Then the map zooms out.
  it('zooms with the keyboard while a card has focus', () => {
    press(cards()[0], '-');
    fixture.detectChanges();

    expect(zoomLabel()).toBe('87%');
  });
});

/**
 * Wheel zoom: the map zooms like a geographic map, keeping the spot under the pointer fixed, so
 * the teacher can dive into one corner of a large course without losing it.
 */
describe('LearningMapCanvasComponent wheel zoom', () => {
  // jsdom reports the viewport at (0, 0) with size 0 × 0: screen and client coordinates
  // coincide and the camera is not clamped, so the zoom math is visible as is.
  const wheel = (deltaY: number, clientX: number, clientY: number): boolean => {
    const event = new WheelEvent('wheel', {
      deltaY,
      clientX,
      clientY,
      bubbles: true,
      cancelable: true,
    });
    viewport().dispatchEvent(event);
    fixture.detectChanges();
    return event.defaultPrevented;
  };

  // Rule: «Wheel: zoom at the cursor» (learning-map-editor.md › Camera and navigation) and the
  // page itself never scrolls under the map.
  // Given the camera at (0, 0, 100 %),
  // When the teacher scrolls up one notch with the pointer at (200, 100),
  // Then the zoom grows to e^0.24 ≈ 127 %, the world point (200, 100) is still under the pointer,
  // and the wheel event is consumed.
  it('zooms at the cursor and keeps that world point under it', () => {
    const consumed = wheel(-60, 200, 100);

    expect(consumed).toBe(true);
    expect(zoomLabel()).toBe('127%');
    const { x, y, zoom } = camera();
    expect((200 - x) / zoom).toBeCloseTo(200, 6);
    expect((100 - y) / zoom).toBeCloseTo(100, 6);
  });

  // Rule: one wheel event moves at most one bounded step (deltaY clamped to ±60), so a
  // trackpad flick does not jump from 100 % to the limit (component: onWheel).
  // Given the map at 100 %,
  // When a single wheel event reports deltaY 1000,
  // Then the zoom only drops to e^-0.24 ≈ 79 %.
  it('bounds a large wheel delta to one step', () => {
    wheel(1000, 0, 0);

    expect(zoomLabel()).toBe('79%');
  });

  // Rule: the wheel obeys the same limits as the buttons (MIN_ZOOM / MAX_ZOOM).
  // Given the map at 100 %,
  // When the teacher keeps scrolling in, and then keeps scrolling out,
  // Then the zoom stops at 160 % and at 35 %.
  it('keeps the wheel within 35 % and 160 %', () => {
    for (let step = 0; step < 10; step++) wheel(-60, 0, 0);
    expect(zoomLabel()).toBe('160%');

    for (let step = 0; step < 20; step++) wheel(60, 0, 0);
    expect(zoomLabel()).toBe('35%');
  });
});

/**
 * Pan: dragging empty space moves the camera. Interactive things (cards, relations, buttons,
 * handles) keep their own gesture, so selecting a card never shifts the map under the teacher.
 */
describe('LearningMapCanvasComponent pan', () => {
  // Rule: dragging an empty spot pans by the pointer delta; the camera moves, not the world
  // (learning-map-editor.md › Camera and navigation).
  // Given the camera at (0, 0) and no viewport size (no clamping in jsdom),
  // When the teacher drags the background from (100, 100) to (130, 120) and releases,
  // Then the camera and the world transform move by (30, 20) and the dragging state ends.
  it('pans by the pointer delta when dragging empty space', () => {
    pointer(viewport(), 'pointerdown', 100, 100);
    fixture.detectChanges();
    expect(viewport().classList.contains('is-dragging')).toBe(true);

    pointer(viewport(), 'pointermove', 130, 120);
    pointer(viewport(), 'pointerup', 130, 120);
    fixture.detectChanges();

    expect(camera()).toEqual({ x: 30, y: 20, zoom: 1 });
    expect(host().querySelector<HTMLElement>('.world')!.style.transform).toBe(
      'translate(30px, 20px) scale(1)',
    );
    expect(viewport().classList.contains('is-dragging')).toBe(false);
    pointer(viewport(), 'pointermove', 300, 300);
    expect(camera()).toEqual({ x: 30, y: 20, zoom: 1 });
  });

  // A region body starts a region drag, not a camera pan.
  it('does not pan from the body of a region', () => {
    const region = host().querySelector('section.region')!;

    pointer(region, 'pointerdown', 50, 50);
    pointer(viewport(), 'pointermove', 40, 70);
    pointer(viewport(), 'pointerup', 40, 70);

    expect(camera()).toEqual({ x: 0, y: 0, zoom: 1 });
  });

  // Rule: the pan never starts on a card, a relation, a button or a control (NO_PAN,
  // learning-map-editor.md › Camera and navigation).
  // Given a card, a region name button, an add control and a relation hit area,
  // When the teacher presses on each and moves the pointer,
  // Then the camera stays put and the viewport never enters the dragging state.
  it('never pans from cards, buttons or relation hit areas', () => {
    const targets = [
      cards()[0],
      host().querySelector('.region-name')!,
      host().querySelector('.region-add')!,
      host().querySelector('path.edge-hit')!,
    ];

    for (const target of targets) {
      pointer(target, 'pointerdown', 100, 100);
      fixture.detectChanges();
      expect(viewport().classList.contains('is-dragging')).toBe(false);
      pointer(viewport(), 'pointermove', 180, 160);
      pointer(viewport(), 'pointerup', 180, 160);
    }

    expect(camera()).toEqual({ x: 0, y: 0, zoom: 1 });
  });

  // Rule: only the primary button pans; a right click is left to the context menu
  // (component: onPointerDown checks `button !== 0`).
  // Given the background,
  // When the teacher drags with the secondary button,
  // Then the camera does not move.
  it('ignores secondary-button drags', () => {
    pointer(viewport(), 'pointerdown', 100, 100, { button: 2 });
    pointer(viewport(), 'pointermove', 150, 150, { button: 2 });

    expect(camera()).toEqual({ x: 0, y: 0, zoom: 1 });
  });

  // Rule: the pan follows the pointer that started it, so a second finger does not hijack it
  // (component: drag.pointer).
  // Given a pan started by pointer 1,
  // When pointer 2 moves,
  // Then the camera ignores it, and pointer 1 still pans.
  it('follows only the pointer that started the pan', () => {
    pointer(viewport(), 'pointerdown', 100, 100, { pointerId: 1 });
    pointer(viewport(), 'pointermove', 400, 400, { pointerId: 2 });
    expect(camera()).toEqual({ x: 0, y: 0, zoom: 1 });

    pointer(viewport(), 'pointermove', 110, 105, { pointerId: 1 });
    expect(camera()).toEqual({ x: 10, y: 5, zoom: 1 });
  });

  // Rule: a cancelled pointer (system gesture, lost window) ends the pan
  // (component: onPointerCancel → onPointerUp).
  // Given a pan in progress,
  // When the system cancels the pointer,
  // Then the dragging state ends and later moves do not pan.
  it('ends the pan when the pointer is cancelled', () => {
    pointer(viewport(), 'pointerdown', 100, 100);
    pointer(viewport(), 'pointercancel', 100, 100);
    fixture.detectChanges();
    pointer(viewport(), 'pointermove', 200, 200);

    expect(viewport().classList.contains('is-dragging')).toBe(false);
    expect(camera()).toEqual({ x: 0, y: 0, zoom: 1 });
  });

  it('pans freely in every direction and fits the map again', () => {
    resize(800, 600);
    const initial = camera();
    pointer(viewport(), 'pointerdown', 400, 300);
    pointer(viewport(), 'pointermove', 5400, 5300);
    expect(camera().x).toBeCloseTo(initial.x + 5000);
    expect(camera().y).toBeCloseTo(initial.y + 5000);
    pointer(viewport(), 'pointermove', -4600, -4700);
    expect(camera().x).toBeCloseTo(initial.x - 5000);
    expect(camera().y).toBeCloseTo(initial.y - 5000);
    pointer(viewport(), 'pointerup', -4600, -4700);
    viewport().dispatchEvent(new KeyboardEvent('keydown', { key: '0', bubbles: true }));
    fixture.detectChanges();
    expect(camera().x).toBeCloseTo(initial.x);
    expect(camera().y).toBeCloseTo(initial.y);
  });
});

/**
 * «Ajustar» and the initial framing: the map opens showing the whole course and the teacher can
 * always get back to that overview. It must never blow a small map up, and never fit into a
 * viewport that has not been measured yet.
 */
describe('LearningMapCanvasComponent fit', () => {
  /** Centre of the content on screen, which a fit puts at the centre of the viewport. */
  const contentCentre = (): { x: number; y: number } => {
    const box = content();
    return toScreen(box.x + box.width / 2, box.y + box.height / 2);
  };

  // Rule: the first layout with a known viewport frames the whole map, never above 100 %
  // (learning-map-layout.md › Camera math: fitCamera, FIT_MAX_ZOOM 1).
  // Given a map much smaller than a 4000 × 3000 viewport,
  // When the viewport gets its size,
  // Then the zoom stays at 100 % and the content is centred.
  it('frames the map once the viewport is measured, never enlarging it', () => {
    expect(camera()).toEqual({ x: 0, y: 0, zoom: 1 });

    resize(4000, 3000);

    expect(zoomLabel()).toBe('100%');
    expect(contentCentre().x).toBeCloseTo(2000, 6);
    expect(contentCentre().y).toBeCloseTo(1500, 6);
  });

  // Rule: «Ajustar» fits the content box plus 48 world px of padding per side (fitCamera).
  // Given a 700 × 500 viewport, smaller than the map,
  // When the viewport gets its size,
  // Then the zoom drops below 100 %, the padded content fits and is centred.
  it('shrinks a large map to fit inside the viewport with its padding', () => {
    resize(700, 500);
    const box = content();
    const { zoom } = camera();

    expect(zoom).toBeLessThan(1);
    expect(zoom).toBeGreaterThanOrEqual(0.35);
    // The padding is in world pixels, so it shrinks with the zoom like the content.
    expect((box.width + 96) * zoom).toBeLessThanOrEqual(700 + 1e-6);
    expect((box.height + 96) * zoom).toBeLessThanOrEqual(500 + 1e-6);
    expect(contentCentre().x).toBeCloseTo(350, 6);
    expect(contentCentre().y).toBeCloseTo(250, 6);
  });

  // Rule: «The initial fit waits until the viewport has a real width and height; fitting a
  // zero-height box once produced a 35 % zoom» (learning-map-editor.md › Camera and navigation).
  // Given a viewport that is 800 px wide but has no height yet,
  // When it reports that size, and later a real height,
  // Then nothing happens at first, and the map is framed once the height arrives.
  it('waits for a real height before the initial fit', () => {
    resize(800, 0);
    expect(camera()).toEqual({ x: 0, y: 0, zoom: 1 });

    resize(800, 600);

    expect(contentCentre().x).toBeCloseTo(400, 6);
    expect(contentCentre().y).toBeCloseTo(300, 6);
  });

  // Rule: the initial framing happens once; later layout changes and resizes keep the teacher's
  // view (component: «frame the whole map once; later changes keep the view»).
  // Given the map framed and then zoomed to 115 %,
  // When the layout changes and the viewport is resized,
  // Then the zoom is still 115 %.
  it('frames only once and then keeps the teacher’s zoom', () => {
    resize(4000, 3000);
    click('Acercar');
    expect(zoomLabel()).toBe('115%');

    fixture.componentRef.setInput('units', [...UNITS].reverse());
    fixture.detectChanges();
    resize(4200, 3100);

    expect(zoomLabel()).toBe('115%');
  });

  // Rule: «Ajustar» brings back the overview after zooming and panning (learning-map-editor.md
  // › Camera and navigation).
  // Given a framed map, zoomed in twice and dragged aside,
  // When the teacher presses «Ajustar»,
  // Then the zoom is back at 100 % and the content centred again.
  it('reframes the map with «Ajustar»', () => {
    resize(4000, 3000);
    click('Acercar', 2);
    pointer(viewport(), 'pointerdown', 100, 100);
    pointer(viewport(), 'pointermove', 400, 250);
    pointer(viewport(), 'pointerup', 400, 250);
    expect(zoomLabel()).toBe('132%');

    click('Ajustar');

    expect(zoomLabel()).toBe('100%');
    expect(contentCentre().x).toBeCloseTo(2000, 6);
    expect(contentCentre().y).toBeCloseTo(1500, 6);
  });

  // Rule: `0` is the keyboard shortcut of «Ajustar» (learning-map-editor.md › Camera and
  // navigation).
  // Given a framed map zoomed in,
  // When the teacher presses `0` on the map,
  // Then it is framed again.
  it('reframes the map with the 0 key', () => {
    resize(4000, 3000);
    click('Acercar');

    expect(press(viewport(), '0')).toBe(true);
    fixture.detectChanges();

    expect(zoomLabel()).toBe('100%');
  });

  // Rule: without a measured viewport there is nothing to fit into, so «Ajustar» keeps the
  // camera (component: fit returns early when the width is 0).
  // Given jsdom's unmeasured viewport and a zoom of 115 %,
  // When the teacher presses «Ajustar»,
  // Then the zoom stays at 115 %.
  it('keeps the camera when «Ajustar» has no viewport to fit into', () => {
    click('Acercar');

    click('Ajustar');

    expect(zoomLabel()).toBe('115%');
  });

  // Rule: «Ajustar» and `0` guard width and height like the initial fit, since fitting into a
  // zero-height box picks the 35 % minimum (component: fit; learning-map-editor.md › Camera).
  // Given a viewport 800 px wide but with no height (hidden pane), zoomed to 115 %,
  // When the teacher presses «Ajustar» and then `0`,
  // Then the camera stays exactly where it was, at 115 %.
  it('keeps the camera when «Ajustar» is pressed on a viewport with no height', () => {
    resize(800, 0);
    click('Acercar');
    const before = camera();
    expect(zoomLabel()).toBe('115%');

    click('Ajustar');
    expect(camera()).toEqual(before);
    press(viewport(), '0');
    fixture.detectChanges();

    expect(camera()).toEqual(before);
    expect(zoomLabel()).toBe('115%');
  });
});

/**
 * Minimap: the overview of the whole course with a frame for what is on screen. A click or a
 * drag there is the quickest way for the teacher to jump to a distant unit.
 */
describe('LearningMapCanvasComponent minimap', () => {
  const minimap = (): SVGSVGElement => host().querySelector<SVGSVGElement>('svg.minimap')!;
  const frame = (): MapRect => {
    const rect = host().querySelector('rect.minimap-view')!;
    const read = (name: string): number => Number(rect.getAttribute(name));
    return { x: read('x'), y: read('y'), width: read('width'), height: read('height') };
  };
  const frameCentre = (): { x: number; y: number } => {
    const view = frame();
    return { x: view.x + view.width / 2, y: view.y + view.height / 2 };
  };
  const regionCentre = (id: string): { x: number; y: number } => {
    const rect = canvas().layout().regions.get(id)!;
    return { x: rect.x + rect.width / 2, y: rect.y + rect.height / 2 };
  };

  /**
   * jsdom has no SVG geometry (createSVGPoint, getScreenCTM). The fake maps the minimap as
   * screen = world / 10 + 500, so its inverse is world = (screen − 500) × 10.
   */
  const fakeMinimapGeometry = (): void => {
    const point = {
      x: 0,
      y: 0,
      matrixTransform: (): { x: number; y: number } => ({
        x: (point.x - 500) * 10,
        y: (point.y - 500) * 10,
      }),
    };
    Object.assign(minimap(), {
      createSVGPoint: (): typeof point => point,
      getScreenCTM: (): { inverse: () => object } => ({ inverse: (): object => ({}) }),
    });
  };
  /** Screen point of a world point under the fake minimap geometry. */
  const onMinimap = (world: { x: number; y: number }): { x: number; y: number } => ({
    x: world.x / 10 + 500,
    y: world.y / 10 + 500,
  });

  beforeEach(() => {
    resize(800, 600);
    host().querySelector<HTMLButtonElement>('.minimap-toggle')!.click();
    fixture.detectChanges();
    fakeMinimapGeometry();
  });

  // Rule: the minimap draws every region and frames the part of the world on screen
  // (learning-map-layout.md › Camera math: visibleWorld).
  // Given the map framed in an 800 × 600 viewport,
  // When the minimap renders,
  // Then it has one rectangle per region and a frame of 800 / zoom × 600 / zoom world pixels.
  it('draws every region and frames the visible part of the world', () => {
    const { x, y, zoom } = camera();

    expect(host().querySelectorAll('rect.minimap-region')).toHaveLength(2);
    expect(frame().x).toBeCloseTo(-x / zoom, 6);
    expect(frame().y).toBeCloseTo(-y / zoom, 6);
    expect(frame().width).toBeCloseTo(800 / zoom, 6);
    expect(frame().height).toBeCloseTo(600 / zoom, 6);
  });

  it('keeps both distant viewport and content inside the minimap viewBox', () => {
    pointer(viewport(), 'pointerdown', 400, 300);
    pointer(viewport(), 'pointermove', 50400, -49700);
    pointer(viewport(), 'pointerup', 50400, -49700);
    fixture.detectChanges();
    const [x, y, width, height] = minimap().getAttribute('viewBox')!.split(' ').map(Number);
    const view = frame();
    const box = content();
    expect(x).toBeLessThanOrEqual(Math.min(view.x, box.x));
    expect(y).toBeLessThanOrEqual(Math.min(view.y, box.y));
    expect(x + width).toBeGreaterThanOrEqual(Math.max(view.x + view.width, box.x + box.width));
    expect(y + height).toBeGreaterThanOrEqual(Math.max(view.y + view.height, box.y + box.height));
  });

  // Rule: «Minimap click or drag: centres the camera on that point» (learning-map-editor.md ›
  // Camera and navigation).
  // Given the minimap,
  // When the teacher clicks on the spot of region «U2»,
  // Then the camera centres on it and the zoom is kept.
  it('centres the camera where the minimap is clicked', () => {
    const zoom = camera().zoom;
    const target = regionCentre('u2');
    const at = onMinimap(target);

    pointer(minimap(), 'pointerdown', at.x, at.y);
    fixture.detectChanges();

    expect(camera().zoom).toBe(zoom);
    expect(frameCentre().x).toBeCloseTo(target.x, 6);
    expect(frameCentre().y).toBeCloseTo(target.y, 6);
  });

  // Rule: dragging on the minimap keeps centring, like a handle, until the pointer is released
  // (component: onMinimapPointerMove / onMinimapPointerUp).
  // Given a press on «U1»'s spot,
  // When the pointer moves to «U2»'s spot, is released, and moves again,
  // Then the camera follows to «U2» and stays there after the release.
  it('keeps centring while dragging on the minimap, until release', () => {
    const first = onMinimap(regionCentre('u1'));
    const second = regionCentre('u2');
    const at = onMinimap(second);

    pointer(minimap(), 'pointerdown', first.x, first.y);
    pointer(minimap(), 'pointermove', at.x, at.y);
    pointer(minimap(), 'pointerup', at.x, at.y);
    pointer(minimap(), 'pointermove', first.x, first.y);
    fixture.detectChanges();

    expect(frameCentre().x).toBeCloseTo(second.x, 6);
    expect(frameCentre().y).toBeCloseTo(second.y, 6);
  });
});

/**
 * Keyboard navigation: cards are real buttons and arrow keys move between them, so a teacher
 * who does not use a mouse can walk the whole map and keep the focused card on screen.
 */
describe('LearningMapCanvasComponent keyboard navigation', () => {
  const focused = (): string | undefined =>
    (document.activeElement as HTMLElement | null)?.dataset['node'];

  // Rule: arrows move to the next or previous card, wrapping around; Home and End jump to the
  // first and last (learning-map-editor.md › Camera and navigation).
  // Given focus on the first card A of A–E,
  // When the teacher presses →, ↓, End, →, ←, ↑ and Home,
  // Then focus goes B, C, E, A (wrap), E (wrap), D, A, each key consumed.
  it('moves focus between cards with arrows, Home and End, wrapping around', () => {
    cards()[0].focus();
    const visited: (string | undefined)[] = [];

    for (const key of ['ArrowRight', 'ArrowDown', 'End', 'ArrowRight', 'ArrowLeft', 'ArrowUp']) {
      expect(press(document.activeElement!, key)).toBe(true);
      visited.push(focused());
    }
    press(document.activeElement!, 'Home');
    visited.push(focused());

    expect(visited).toEqual(['B', 'C', 'E', 'A', 'E', 'D', 'A']);
  });

  // Rule: arrows only navigate between cards; elsewhere they are left alone
  // (component: onKeydown returns when the target is not a card).
  // Given focus on the viewport itself,
  // When the teacher presses →,
  // Then focus stays and the key is not consumed.
  it('leaves arrow keys alone when focus is not on a card', () => {
    viewport().focus();

    expect(press(viewport(), 'ArrowRight')).toBe(false);
    expect(document.activeElement).toBe(viewport());
  });

  // Rule: moving focus brings the focused card into view, 24 px inside the edges, keeping the
  // zoom (component: revealRect).
  // Given an 800 × 600 viewport with the map dragged far to the left, leaving a card off screen,
  // When the teacher arrows onto that card,
  // Then the camera pans until the card is fully visible, at the same zoom.
  it('pans to bring the newly focused card into view', () => {
    resize(800, 600);
    pointer(viewport(), 'pointerdown', 400, 300);
    pointer(viewport(), 'pointermove', -5000, 300);
    pointer(viewport(), 'pointerup', -5000, 300);
    const zoom = camera().zoom;
    const nodes = canvas().layout().nodes;
    const ids = cards().map(item => item.dataset['node'] ?? '');
    const isVisible = (id: string): boolean => {
      const rect = nodes.get(id)!;
      const start = toScreen(rect.x, rect.y);
      const end = toScreen(rect.x + rect.width, rect.y + rect.height);
      return start.x >= 24 - 1e-6 && end.x <= 800 - 24 + 1e-6 && start.y >= 0 && end.y <= 600;
    };
    const hidden = ids.findIndex(id => !isVisible(id));
    expect(hidden).toBeGreaterThanOrEqual(0);

    cards()[(hidden - 1 + ids.length) % ids.length].focus();
    press(document.activeElement!, 'ArrowRight');
    fixture.detectChanges();

    expect(focused()).toBe(ids[hidden]);
    expect(isVisible(ids[hidden])).toBe(true);
    expect(camera().zoom).toBe(zoom);
  });

  // Rule: Escape is only consumed when there is something to cancel, so the page can still use
  // it (to close the picker or the inspector) (component: onKeydown).
  // Given select mode with nothing picked,
  // When the teacher presses Escape on the map,
  // Then the event is not consumed.
  it('lets Escape through when there is nothing to cancel', () => {
    expect(press(viewport(), 'Escape')).toBe(false);
  });
});

describe('touch gestures', () => {
  function touch(target: Element, type: string, id: number, x: number, y: number): void {
    const event = new MouseEvent(type, { bubbles: true, cancelable: true, clientX: x, clientY: y });
    Object.defineProperties(event, { pointerId: { value: id }, pointerType: { value: 'touch' } });
    target.dispatchEvent(event);
  }

  it('pans the background and pinches to zoom', () => {
    resize(800, 600);
    const before = camera();
    touch(viewport(), 'pointerdown', 1, 100, 100);
    touch(viewport(), 'pointermove', 1, 140, 130);
    expect(camera().x).not.toBe(before.x);
    touch(viewport(), 'pointerdown', 2, 200, 100);
    const zoom = camera().zoom;
    touch(viewport(), 'pointermove', 2, 300, 100);
    expect(camera().zoom).toBeGreaterThan(zoom);
    touch(viewport(), 'pointerup', 2, 300, 100);
    touch(viewport(), 'pointerup', 1, 140, 130);
  });

  it('starts a touch drag only after movement exceeds the threshold', () => {
    const card = cards()[0];
    touch(card, 'pointerdown', 3, 100, 100);
    const state = fixture.componentInstance as unknown as {
      nodeMove: () => { moved: boolean } | null;
    };
    expect(state.nodeMove()?.moved).toBe(false);
    touch(viewport(), 'pointermove', 3, 105, 100);
    expect(state.nodeMove()?.moved).toBe(true);
    touch(viewport(), 'pointercancel', 3, 105, 100);
  });

  it('selects a destination by touch and confirms an externally started connection', () => {
    const requests: unknown[] = [];
    fixture.componentInstance.connectRequested.subscribe(request => requests.push(request));
    fixture.componentInstance.beginConnection({ id: 'A', kind: 'node' });
    fixture.detectChanges();
    const target = cards()[1];
    touch(target, 'pointerdown', 4, 100, 100);
    touch(target, 'pointerup', 4, 100, 100);
    target.click();
    fixture.detectChanges();
    expect(requests).toEqual([]);
    button('Confirmar').click();
    expect(requests).toEqual([
      { sourceId: 'A', sourceKind: 'node', targetId: 'B', targetKind: 'node' },
    ]);
  });
});
