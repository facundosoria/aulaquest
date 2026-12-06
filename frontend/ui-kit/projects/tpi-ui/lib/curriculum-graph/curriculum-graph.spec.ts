import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericCurriculumGraph } from './curriculum-graph';
import {
  GenericCurriculumEdge,
  GenericCurriculumNode,
  GenericCurriculumRejectedConnection,
} from './curriculum-graph.models';

const NODES: GenericCurriculumNode[] = [
  { id: 'u1', label: 'Basics', subtitle: '3 challenges', x: 0, y: 0 },
  { id: 'u2', label: 'Loops', x: 260, y: 0 },
  { id: 'u3', label: 'Functions and recursion in depth', x: 520, y: 0 },
  { id: 'u4', label: 'Arrays', x: 260, y: 160 },
];
const EDGES: GenericCurriculumEdge[] = [
  { from: 'u1', to: 'u2' },
  { from: 'u2', to: 'u3' },
];

describe('GenericCurriculumGraph', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericCurriculumGraph);
    fixture.componentRef.setInput('nodes', NODES);
    fixture.componentRef.setInput('edges', EDGES);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const connects: GenericCurriculumEdge[] = [];
    const rejected: GenericCurriculumRejectedConnection[] = [];
    const selected: GenericCurriculumNode[] = [];
    fixture.componentInstance.connect.subscribe(e => connects.push(e));
    fixture.componentInstance.connectRejected.subscribe(e => rejected.push(e));
    fixture.componentInstance.selectNode.subscribe(n => selected.push(n));
    const nodeEl = (id: string) => el.querySelector(`.node[data-id="${id}"]`) as SVGGElement;
    const click = (id: string) => {
      nodeEl(id).dispatchEvent(new MouseEvent('click', { bubbles: true }));
      fixture.detectChanges();
    };
    const key = (id: string, k: string) => {
      const event = new KeyboardEvent('keydown', { key: k, bubbles: true, cancelable: true });
      nodeEl(id).dispatchEvent(event);
      fixture.detectChanges();
      return event;
    };
    const status = () => el.querySelector('[role=status]')?.textContent?.trim();
    return { fixture, el, connects, rejected, selected, nodeEl, click, key, status };
  }

  it('draws every node and a directed edge with an arrowhead', () => {
    const { el } = setup();
    expect(el.querySelectorAll('.node')).toHaveLength(4);
    const edges = el.querySelectorAll('.edge');
    expect(edges).toHaveLength(2);
    const marker = el.querySelector('marker') as Element;
    expect(edges[0].getAttribute('marker-end')).toBe(`url(#${marker.id})`);
    expect(edges[0].getAttribute('d')).toMatch(/^M [\d.-]+ [\d.-]+ L [\d.-]+ [\d.-]+$/);
  });

  it('exposes named buttons in a named group with a single tab stop', () => {
    const { el, nodeEl } = setup({ caption: 'Course map' });
    expect(el.querySelector('.nodes')?.getAttribute('aria-label')).toBe('Course map');
    const nodes = Array.from(el.querySelectorAll('.node'));
    expect(nodes.every(n => n.getAttribute('role') === 'button')).toBe(true);
    expect(nodeEl('u3').getAttribute('aria-label')).toBe('Functions and recursion in depth');
    expect(nodes.map(n => n.getAttribute('tabindex'))).toEqual(['0', '-1', '-1', '-1']);
  });

  it('describes dependencies for assistive technology', () => {
    const { el, nodeEl } = setup();
    const text = (id: string) =>
      document.getElementById(nodeEl(id).getAttribute('aria-describedby')!)?.textContent;
    expect(text('u1')).toBe('3 challenges. Habilita: Loops');
    expect(text('u2')).toBe('Requiere: Basics. Habilita: Functions and recursion in depth');
    expect(text('u4')).toBe('');
    expect(el.querySelectorAll('.tpi-sr-only[id]')).toHaveLength(4);
  });

  it('builds description ids without the raw node id, so spaces cannot break aria-describedby', () => {
    const { el, fixture } = setup();
    fixture.componentRef.setInput('nodes', [{ id: 'unit 1', label: 'Odd id' }]);
    fixture.detectChanges();
    const id = el.querySelector('.node')!.getAttribute('aria-describedby')!;
    expect(id).not.toMatch(/\s/);
    expect(document.getElementById(id)).not.toBeNull();
  });

  it('cuts long labels visually while keeping the full accessible name', () => {
    const { nodeEl } = setup();
    expect(nodeEl('u3').querySelector('.name')?.textContent).toBe('Functions and recursi…');
  });

  it('selects on click and Enter/Space, emits, announces and marks the node', () => {
    const { fixture, nodeEl, click, key, selected, status } = setup();
    click('u2');
    expect(fixture.componentInstance.selectedId()).toBe('u2');
    expect(nodeEl('u2').getAttribute('aria-pressed')).toBe('true');
    expect(nodeEl('u2').classList).toContain('is-selected');
    expect(selected.map(n => n.id)).toEqual(['u2']);
    expect(status()).toContain('Loops');
    expect(key('u4', 'Enter').defaultPrevented).toBe(true);
    key('u1', ' ');
    expect(selected.map(n => n.id)).toEqual(['u2', 'u4', 'u1']);
  });

  it('moves focus to the nearest node with the arrow keys', async () => {
    const { fixture, nodeEl, key } = setup();
    nodeEl('u1').focus();
    key('u1', 'ArrowRight');
    await Promise.resolve();
    expect(document.activeElement).toBe(nodeEl('u2'));
    expect(fixture.componentInstance.tabStopId()).toBe('u2');
    key('u2', 'ArrowDown');
    await Promise.resolve();
    expect(document.activeElement).toBe(nodeEl('u4'));
    key('u4', 'Home');
    await Promise.resolve();
    expect(document.activeElement).toBe(nodeEl('u1'));
  });

  it('connects in two steps in connect mode and emits the new edge', () => {
    const { nodeEl, click, connects, status } = setup({ connectMode: true });
    click('u1');
    expect(nodeEl('u1').classList).toContain('is-source');
    expect(status()).toBe('Origen: Basics');
    click('u4');
    expect(connects).toEqual([{ from: 'u1', to: 'u4' }]);
    expect(status()).toBe('Conexión creada: Basics → Arrays');
    expect(nodeEl('u1').classList).not.toContain('is-source');
  });

  it('works from the keyboard and does not select while connecting', () => {
    const { key, connects, selected } = setup({ connectMode: true });
    key('u2', 'Enter');
    key('u4', ' ');
    expect(connects).toEqual([{ from: 'u2', to: 'u4' }]);
    expect(selected).toEqual([]);
  });

  it('refuses cycles, duplicates and self links, and says why', () => {
    const { click, connects, rejected, status } = setup({ connectMode: true });
    click('u3');
    click('u1');
    expect(rejected.at(-1)).toEqual({ from: 'u3', to: 'u1', reason: 'cycle' });
    expect(status()).toBe('No se puede conectar: crearía un ciclo');
    click('u1');
    click('u2');
    expect(rejected.at(-1)).toEqual({ from: 'u1', to: 'u2', reason: 'duplicate' });
    expect(status()).toBe('Esa conexión ya existe');
    expect(connects).toEqual([]);
  });

  it('cancels a connection in progress with Escape or by choosing the start again', () => {
    const { fixture, click, key, nodeEl, status } = setup({ connectMode: true });
    click('u1');
    const escape = key('u1', 'Escape');
    expect(escape.defaultPrevented).toBe(true);
    expect(fixture.componentInstance.connectFrom()).toBeNull();
    expect(status()).toBe('Conexión cancelada');
    click('u1');
    click('u1');
    expect(fixture.componentInstance.connectFrom()).toBeNull();
    expect(nodeEl('u1').classList).not.toContain('is-source');
    expect(key('u1', 'Escape').defaultPrevented).toBe(false);
  });

  it('flags nodes and edges that are part of an existing cycle', () => {
    const { el, nodeEl } = setup({
      edges: [...EDGES, { from: 'u3', to: 'u2' }],
    });
    expect(nodeEl('u2').classList).toContain('is-cyclic');
    expect(nodeEl('u3').classList).toContain('is-cyclic');
    expect(nodeEl('u1').classList).not.toContain('is-cyclic');
    expect(el.querySelectorAll('.edge.is-cyclic')).toHaveLength(2);
    expect(
      document.getElementById(nodeEl('u2').getAttribute('aria-describedby')!)?.textContent,
    ).toContain('Forma parte de un ciclo');
  });

  it('zooms with the buttons and the keyboard, within limits, and resets', () => {
    const { fixture, el } = setup();
    const [zoomIn, zoomOut, reset] = Array.from(
      el.querySelectorAll<HTMLButtonElement>('.toolbar button'),
    );
    expect(zoomIn.textContent).toContain('Acercar');
    const initial = fixture.componentInstance.viewBox();
    zoomIn.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.zoom()).toBe(1.25);
    expect(fixture.componentInstance.viewBox()).not.toBe(initial);
    for (let i = 0; i < 20; i++) zoomIn.click();
    expect(fixture.componentInstance.zoom()).toBe(2.5);
    for (let i = 0; i < 40; i++) zoomOut.click();
    expect(fixture.componentInstance.zoom()).toBe(0.4);
    reset.click();
    expect(fixture.componentInstance.zoom()).toBe(1);
    expect(fixture.componentInstance.viewBox()).toBe(initial);
    el.querySelector('.graph')?.dispatchEvent(
      new KeyboardEvent('keydown', { key: '+', bubbles: true }),
    );
    expect(fixture.componentInstance.zoom()).toBe(1.25);
    el.querySelector('.graph')?.dispatchEvent(
      new KeyboardEvent('keydown', { key: '0', bubbles: true }),
    );
    expect(fixture.componentInstance.zoom()).toBe(1);
  });

  it('zooms with Ctrl+wheel only', () => {
    const { fixture, el } = setup();
    const canvas = el.querySelector('.canvas') as HTMLElement;
    const plain = new WheelEvent('wheel', { deltaY: -100, cancelable: true, bubbles: true });
    canvas.dispatchEvent(plain);
    expect(plain.defaultPrevented).toBe(false);
    expect(fixture.componentInstance.zoom()).toBe(1);
    const ctrl = new WheelEvent('wheel', {
      deltaY: -100,
      ctrlKey: true,
      cancelable: true,
      bubbles: true,
    });
    canvas.dispatchEvent(ctrl);
    expect(ctrl.defaultPrevented).toBe(true);
    expect(fixture.componentInstance.zoom()).toBeGreaterThan(1);
  });

  it('draws a decorative minimap with every node and the visible area, or none', () => {
    const { el } = setup();
    const map = el.querySelector('.minimap') as SVGElement;
    expect(map.getAttribute('aria-hidden')).toBe('true');
    expect(map.querySelectorAll('.mini-node')).toHaveLength(4);
    expect(map.querySelector('.mini-view')).toBeTruthy();
    expect(setup({ minimap: false }).el.querySelector('.minimap')).toBeNull();
  });

  /** Gives an SVG a fixed on-screen box, as jsdom lays nothing out. */
  const boxOf = (svg: Element, width: number, height: number) =>
    vi.spyOn(svg, 'getBoundingClientRect').mockReturnValue({
      left: 0,
      top: 0,
      right: width,
      bottom: height,
      x: 0,
      y: 0,
      width,
      height,
      toJSON: () => ({}),
    });

  it('centres the map where the minimap was clicked, discounting the letterbox margin', () => {
    const { fixture, el } = setup();
    const graph = fixture.componentInstance;
    graph.zoom.set(2);
    fixture.detectChanges();
    const { width, height } = graph.bounds(); // 784 x 312 plane units
    const map = el.querySelector('.minimap') as SVGElement;
    // A square box around wide content: the content is width-bound and centred vertically.
    boxOf(map, 200, 200);
    const contentHeight = (height * 200) / width;
    map.dispatchEvent(
      new MouseEvent('click', { clientX: 100, clientY: 100 + contentHeight * 0.1, bubbles: true }),
    );
    // The click sits 10% of the content height below its centre.
    expect(graph.pan().x).toBeCloseTo(width / 4, 5);
    expect(graph.pan().y).toBeCloseTo(height * 0.6 - height / 4, 5);
  });

  it('pans by the letterboxed scale when the box is height-bound', () => {
    const { fixture, el } = setup();
    const graph = fixture.componentInstance;
    graph.zoom.set(2);
    fixture.detectChanges();
    const plane = el.querySelector('.plane') as SVGElement;
    // Wide, short box: the height limits the scale, not the width.
    boxOf(plane, 800, 100);
    const view = graph.viewport(); // half of the 784 x 312 content at zoom 2
    const unitsPerPixel = 1 / Math.min(800 / view.width, 100 / view.height);
    plane.dispatchEvent(
      new MouseEvent('pointerdown', { clientX: 400, clientY: 50, bubbles: true }),
    );
    plane.dispatchEvent(
      new MouseEvent('pointermove', { clientX: 350, clientY: 50, bubbles: true }),
    );
    expect(graph.pan().x).toBeCloseTo(50 * unitsPerPixel, 5);
    plane.dispatchEvent(new MouseEvent('pointerup', { bubbles: true }));
  });

  it('keeps the visible area on the content when the nodes shrink while the map is panned', () => {
    const { fixture } = setup();
    const graph = fixture.componentInstance;
    graph.zoom.set(2);
    graph.pan.set({ x: 900, y: 0 }); // scrolled to the far right of the wide plan
    fixture.detectChanges();
    fixture.componentRef.setInput('nodes', [NODES[0], NODES[1]]);
    fixture.detectChanges();
    const { x, width } = graph.bounds();
    const view = graph.viewport();
    // The signal itself holds the clamped value, not only the drawn viewport: reveal and drag
    // start from it.
    expect(graph.pan().x).toBeLessThanOrEqual(width - width / 2 + 1e-6);
    expect(view.x).toBeGreaterThanOrEqual(x);
    expect(view.x + view.width).toBeLessThanOrEqual(x + width + 1e-6);
    const [vx] = (fixture.nativeElement.querySelector('.plane') as SVGElement)
      .getAttribute('viewBox')!
      .split(' ')
      .map(Number);
    expect(vx).toBe(view.x);
  });

  it('draws a repeated edge once instead of repeating its track key', () => {
    const { el } = setup({ edges: [...EDGES, { from: 'u1', to: 'u2' }, { from: 'u1', to: 'u2' }] });
    expect(el.querySelectorAll('.edge')).toHaveLength(2);
  });

  it('renders an empty map without nodes', () => {
    const { el } = setup({ nodes: [], edges: [] });
    expect(el.querySelectorAll('.node')).toHaveLength(0);
    expect(el.querySelector('.minimap')).toBeNull();
  });

  it('accepts partial label overrides', () => {
    const { el } = setup({ labels: { zoomIn: 'Zoom in' } });
    expect(el.querySelector('.toolbar button')?.textContent).toContain('Zoom in');
  });

  it('clears connectFrom when connectMode is turned off and ignores Ctrl/Meta zoom shortcuts', () => {
    const { fixture, el, click, nodeEl } = setup({ connectMode: true });
    click('u1');
    expect(nodeEl('u1').classList).toContain('is-source');
    fixture.componentRef.setInput('connectMode', false);
    fixture.detectChanges();
    expect(fixture.componentInstance.connectFrom()).toBeNull();
    expect(nodeEl('u1').classList).not.toContain('is-source');

    el.querySelector('.graph')?.dispatchEvent(
      new KeyboardEvent('keydown', { key: '+', ctrlKey: true, bubbles: true }),
    );
    expect(fixture.componentInstance.zoom()).toBe(1);
  });
});
