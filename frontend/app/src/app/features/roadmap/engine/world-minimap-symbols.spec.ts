import '@angular/compiler';
import { TestBed } from '@angular/core/testing';
import { GenericIcon } from '@2026-p4-fe/ui';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { WorldMinimapRenderer } from './world-minimap-renderer';
import { genOrganicSectionWorld } from '../domain/world-gen/organic-world';
import type { MinimapPoint, WorldMinimapSnapshot } from '../domain/world-minimap';
import type { MinimapSymbolSource } from './world-minimap-symbols';

function setup(): {
  renderer: WorldMinimapRenderer;
  ctx: {
    stroke: ReturnType<typeof vi.fn<(path?: Path2D) => void>>;
    fill: ReturnType<typeof vi.fn<(path?: Path2D) => void>>;
    arc: ReturnType<typeof vi.fn>;
  };
  sources: readonly MinimapSymbolSource[];
  point: MinimapPoint;
  path: { mock: { calls: unknown[][] } };
  nodes: ReturnType<GenericIcon['lineNodes']>;
} {
  const legend = TestBed.createComponent(GenericIcon);
  legend.componentRef.setInput('name', 'star');
  legend.componentRef.setInput('rendering', 'line');
  legend.detectChanges();
  const nodes = legend.componentInstance.lineNodes();
  const path = vi.fn(
    class {
      addPath = vi.fn();
    },
  );
  vi.stubGlobal('Path2D', path);
  const ctx = {
    save: vi.fn(),
    restore: vi.fn(),
    translate: vi.fn(),
    scale: vi.fn(),
    stroke: vi.fn<(path?: Path2D) => void>(),
    fill: vi.fn<(path?: Path2D) => void>(),
    beginPath: vi.fn(),
    arc: vi.fn(),
    setTransform: vi.fn(),
    fillRect: vi.fn(),
    drawImage: vi.fn(),
    moveTo: vi.fn(),
    lineTo: vi.fn(),
    closePath: vi.fn(),
    rotate: vi.fn(),
    globalAlpha: 1,
  };
  const canvas = document.createElement('canvas');
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockImplementation(function (
    this: HTMLCanvasElement,
  ) {
    return this === canvas ? (ctx as unknown as CanvasRenderingContext2D) : null;
  });
  const renderer = new WorldMinimapRenderer(
    canvas,
    genOrganicSectionWorld(
      {
        id: 'symbols',
        title: 'Map',
        description: '',
        order: 1,
        biome: 'japan',
        modules: [],
      },
      'course',
    ),
    2,
    Math.sqrt(3),
  );
  const sources = [
    { kind: 'challenge' as const, color: '#ffd365', filled: false, stroked: true, nodes },
  ];
  renderer.setSymbols(sources);
  const point: MinimapPoint = {
    id: 'node',
    kind: 'challenge',
    x: 0,
    z: 0,
    title: '',
    locked: false,
  };
  return { renderer, ctx, sources, point, path, nodes };
}

describe('minimap symbols match the legend', () => {
  afterEach(() => {
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('uses the legend star path at both marker sizes instead of replacing it with a dot', () => {
    const { renderer, ctx, sources, point, path, nodes } = setup();
    const compiled = path.mock.calls.length;
    renderer.setSymbols(sources);
    expect(path.mock.calls).toHaveLength(compiled);
    const symbols = renderer as unknown as {
      drawPoint(point: MinimapPoint, selected: null, compact: boolean): void;
    };
    symbols.drawPoint(point, null, false);
    symbols.drawPoint(point, null, true);
    expect(path).toHaveBeenCalledWith(nodes[0][1]['d']);
    expect(ctx.stroke).toHaveBeenCalled();
    expect(new Set(ctx.stroke.mock.calls.map(call => call[0])).size).toBe(1);
    expect(ctx.arc).not.toHaveBeenCalled();
  });

  it('fills on player approach, becomes hollow again on leaving, and keeps locked markers hollow', () => {
    const { renderer, ctx, point } = setup();
    const frame: WorldMinimapSnapshot = {
      player: { x: -12, z: 0, heading: 0 },
      sx: 2,
      sz: Math.sqrt(3),
      points: [point],
      route: [],
      targetId: point.id,
    };
    const iconFills = (): number =>
      ctx.fill.mock.calls.filter(([path]) => path !== undefined).length;
    renderer.draw(frame);
    expect(iconFills()).toBe(0);
    ctx.fill.mockClear();
    renderer.draw({ ...frame, player: { ...frame.player, x: -2 } });
    expect(iconFills()).toBeGreaterThan(0);
    ctx.fill.mockClear();
    renderer.draw(frame);
    expect(iconFills()).toBe(0);
    ctx.fill.mockClear();
    renderer.draw({
      ...frame,
      player: { ...frame.player, x: -2 },
      points: [{ ...point, locked: true }],
    });
    expect(iconFills()).toBe(0);
  });
});
