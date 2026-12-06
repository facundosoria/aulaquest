import type { MinimapPoint } from '../domain/world-minimap';

export const MINIMAP_SYMBOLS = [
  { kind: 'npc', icon: 'chat', color: '#66dced' },
  { kind: 'market', icon: 'bag', color: '#92df6d' },
  { kind: 'challenge', icon: 'star', color: '#ffd365' },
  { kind: 'content', icon: 'book', color: '#9dc9ff' },
  { kind: 'portal', icon: 'globe', color: '#d4a0ff' },
  { kind: 'castle', icon: 'home', color: '#f0dbc1' },
  { kind: 'reward', icon: 'chest', color: '#f0ad68' },
] as const;

export const MINIMAP_STATUS_SYMBOLS = [
  { kind: 'locked', icon: 'lock', color: '#bac2c5' },
  { kind: 'completed', icon: 'check', color: '#ffffff' },
] as const;

export const MINIMAP_INK = '#101923';
type SymbolKind = MinimapPoint['kind'] | 'locked' | 'completed';

export interface MinimapSymbolSource {
  kind: SymbolKind;
  color: string;
  filled: boolean;
  stroked: boolean;
  /** The actual GenericIcon geometry used by the legend, on its 24-unit grid. */
  nodes: readonly (readonly [
    'path' | 'circle' | 'rect' | 'polyline',
    Readonly<Record<string, string>>,
  ])[];
  /** Canonical body geometry for the proximity fill, including in pixel appearance. */
  interiorNodes?: MinimapSymbolSource['nodes'];
}

/** Compile the library's icon geometry only when the legend or appearance changes. */
export class MinimapSymbolAtlas {
  private sources: readonly MinimapSymbolSource[] | null = null;
  private readonly glyphs = new Map<
    SymbolKind,
    {
      source: MinimapSymbolSource;
      path: Path2D;
      interiors: readonly Path2D[];
    }
  >();

  setSources(sources: readonly MinimapSymbolSource[]): void {
    if (sources === this.sources) return;
    this.sources = sources;
    this.glyphs.clear();
    for (const source of sources) {
      const paths = source.nodes.map(node => this.compileNode(node));
      const path = new Path2D();
      paths.forEach(node => path.addPath(node));
      const interiors =
        source.interiorNodes && source.interiorNodes !== source.nodes
          ? source.interiorNodes.map(node => this.compileNode(node))
          : paths;
      this.glyphs.set(source.kind, { source, path, interiors });
    }
  }

  private compileNode([tag, attrs]: MinimapSymbolSource['nodes'][number]): Path2D {
    const node = new Path2D(tag === 'path' ? attrs['d'] : undefined);
    const n = (name: string): number => Number(attrs[name] ?? 0);
    if (tag === 'circle') node.arc(n('cx'), n('cy'), n('r'), 0, Math.PI * 2);
    else if (tag === 'rect') {
      const rx = n('rx'),
        ry = n('ry');
      if (rx || ry)
        node.roundRect(n('x'), n('y'), n('width'), n('height'), { x: rx || ry, y: ry || rx });
      else node.rect(n('x'), n('y'), n('width'), n('height'));
    } else if (tag === 'polyline') {
      const points = (attrs['points'] ?? '')
        .trim()
        .split(/[\s,]+/)
        .filter(Boolean)
        .map(Number);
      for (let i = 0; i + 1 < points.length; i += 2) {
        if (i === 0) node.moveTo(points[i], points[i + 1]);
        else node.lineTo(points[i], points[i + 1]);
      }
    }
    return node;
  }

  draw(
    ctx: CanvasRenderingContext2D,
    kind: SymbolKind,
    size: number,
    color?: string,
    proximity = 0,
  ): void {
    const glyph = this.glyphs.get(kind);
    if (!glyph) return;
    const amount = Math.max(0, Math.min(1, proximity));
    ctx.save();
    ctx.scale(size / 24, size / 24);
    ctx.translate(-12, -12);
    ctx.lineJoin = 'round';
    ctx.lineCap = 'round';
    ctx.strokeStyle = MINIMAP_INK;
    ctx.lineWidth = glyph.source.stroked ? 4 : 2.5;
    ctx.stroke(glyph.path);
    ctx.fillStyle = color ?? glyph.source.color;
    ctx.strokeStyle = color ?? glyph.source.color;
    if (amount > 0) {
      ctx.save();
      ctx.globalAlpha *= amount;
      // Fill each body separately so internal globe/book lines do not cut holes in the body.
      glyph.interiors.forEach(path => ctx.fill(path));
      ctx.restore();
    }
    if (glyph.source.filled) ctx.fill(glyph.path);
    if (glyph.source.stroked) {
      ctx.lineWidth = 1.75;
      ctx.stroke(glyph.path);
    }
    if (amount > 0) {
      ctx.save();
      ctx.globalAlpha *= amount;
      ctx.fillStyle = MINIMAP_INK;
      ctx.strokeStyle = MINIMAP_INK;
      // Keep the original symbol's internal details readable over the coloured body.
      if (glyph.source.filled) ctx.fill(glyph.path);
      if (glyph.source.stroked) ctx.stroke(glyph.path);
      ctx.restore();
    }
    ctx.restore();
  }
}
