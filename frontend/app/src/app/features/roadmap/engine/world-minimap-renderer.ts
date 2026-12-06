import type { MinimapPoint, WorldMinimapSnapshot } from '../domain/world-minimap';
import type { WorldLayout } from '../domain/world-gen/world-gen';
import { getRoadModelAndRot } from '../domain/world-gen/auto-tiler';
import { NB, key } from '../domain/world-gen/hex-math';
import { HEX_TERRAIN_PALETTES } from './hex-terrain';
import {
  MINIMAP_INK as INK,
  MinimapSymbolAtlas,
  type MinimapSymbolSource,
} from './world-minimap-symbols';

const cssColor = (color: number): string => `#${color.toString(16).padStart(6, '0')}`;

/** Cached cartography, then a small live overlay. Nothing is rendered through WebGL twice. */
export class WorldMinimapRenderer {
  private readonly symbols = new MinimapSymbolAtlas();
  private readonly ctx: CanvasRenderingContext2D | null;
  private readonly background: HTMLCanvasElement;
  private readonly bounds: { x: number; z: number; width: number; height: number };
  private readonly rasterScale: number;
  private readonly water: string;
  private center = { x: 0, z: 0 };
  private zoom = 1;
  private following = true;
  private width = 300;
  private height = 208;
  private scale = 1;

  constructor(
    private readonly canvas: HTMLCanvasElement,
    layout: WorldLayout,
    sx: number,
    sz: number,
  ) {
    this.ctx = canvas.getContext('2d');
    this.water =
      layout.biome === 'lava'
        ? '#502f32'
        : layout.biome === 'space' || layout.biome === 'cyberpunk'
          ? '#202d46'
          : '#164b53';
    this.background = canvas.ownerDocument.createElement('canvas');
    const land = layout.terrain?.cells.filter(c => c.surface !== 'water') ?? layout.tiles;
    const xs = land.map(p => sx * (p.q + p.r / 2)),
      zs = land.map(p => sz * p.r);
    const minX = xs.reduce((m, x) => Math.min(m, x), 0) - sx,
      minZ = zs.reduce((m, z) => Math.min(m, z), 0) - sz;
    this.bounds = {
      x: minX,
      z: minZ,
      width: xs.reduce((m, x) => Math.max(m, x), sx) + sx - minX,
      height: zs.reduce((m, z) => Math.max(m, z), sz) + sz - minZ,
    };
    // Bound the static background to 2048px per axis even when the world grows. Pan/zoom
    // reuse this raster; only actor positions, route and interest icons are redrawn live.
    this.rasterScale = Math.min(10, 2048 / Math.max(this.bounds.width, this.bounds.height));
    this.background.width = Math.max(1, Math.ceil(this.bounds.width * this.rasterScale));
    this.background.height = Math.max(1, Math.ceil(this.bounds.height * this.rasterScale));
    const bg = this.background.getContext('2d');
    if (!bg) return;
    bg.scale(this.rasterScale, this.rasterScale);
    bg.translate(-minX, -minZ);
    const palette = HEX_TERRAIN_PALETTES[layout.biome];
    const ax = (q: number, r: number): [number, number] => [sx * (q + r / 2), sz * r];
    const landKeys = new Set(land.map(p => key(p.q, p.r)));
    const coastline = new Path2D();
    const hex = (x: number, z: number): Path2D => {
      const path = new Path2D();
      for (let i = 0; i < 6; i++) {
        const a = Math.PI / 6 + (i * Math.PI) / 3;
        path.lineTo(x + (Math.cos(a) * sx) / Math.sqrt(3), z + (Math.sin(a) * sz) / 1.5);
      }
      path.closePath();
      return path;
    };
    for (const p of land) {
      const [x, z] = ax(p.q, p.r);
      // Only exposed edges get a shoreline. Interior hexes stay quiet at radar scale.
      for (let i = 0; i < 6; i++) {
        const [dq, dr] = NB[(5 - i + 6) % 6];
        if (landKeys.has(key(p.q + dq, p.r + dr))) continue;
        const a = Math.PI / 6 + (i * Math.PI) / 3,
          b = a + Math.PI / 3;
        coastline.moveTo(x + (Math.cos(a) * sx) / Math.sqrt(3), z + (Math.sin(a) * sz) / 1.5);
        coastline.lineTo(x + (Math.cos(b) * sx) / Math.sqrt(3), z + (Math.sin(b) * sz) / 1.5);
      }
    }
    bg.lineJoin = 'round';
    bg.strokeStyle = 'rgba(112,174,170,0.22)';
    bg.lineWidth = sx * 0.65;
    bg.stroke(coastline);
    bg.strokeStyle = cssColor(palette.rock);
    bg.lineWidth = sx * 0.2;
    bg.stroke(coastline);
    for (const p of land) {
      const [x, z] = ax(p.q, p.r);
      const shape = hex(x, z);
      bg.fillStyle = cssColor(
        'surface' in p && p.surface === 'garden' ? palette.garden : palette.land,
      );
      bg.fill(shape);
      // Seal antialiasing seams between adjoining tiles in the cached image.
      bg.strokeStyle = bg.fillStyle;
      bg.lineWidth = sx * 0.035;
      bg.stroke(shape);
      // A little terrace shading preserves the world contours without a honeycomb overlay.
      if ('elevation' in p && typeof p.elevation === 'number' && p.elevation > 0) {
        bg.fillStyle = `rgba(255,255,235,${Math.min(0.12, p.elevation * 0.025)})`;
        bg.fill(shape);
      }
    }
    bg.strokeStyle = cssColor(palette.path);
    bg.lineWidth = sx * 0.24;
    bg.lineCap = 'round';
    bg.lineJoin = 'round';
    const connections = new Map<string, number[]>();
    for (let mask = 0; mask < 64; mask++) {
      const directions = NB.flatMap((_, i) => (mask & (1 << i) ? [i] : []));
      const model = getRoadModelAndRot(directions);
      connections.set(`${model.model}:${Math.round(model.rotY * 1e6)}`, directions);
    }
    const roadKeys = new Set(layout.roads.map(r => key(r.q, r.r)));
    for (const road of layout.roads) {
      const [x, z] = ax(road.q, road.r);
      const directions = (
        connections.get(`${road.model}:${Math.round(road.rotY * 1e6)}`) ?? []
      ).filter(i => {
        const [dq, dr] = NB[i];
        return roadKeys.has(key(road.q + dq, road.r + dr));
      });
      bg.beginPath();
      const exits = directions.map(i => {
        const [dq, dr] = NB[i],
          [ex, ez] = ax(road.q + dq, road.r + dr);
        return [(x + ex) / 2, (z + ez) / 2];
      });
      if (exits.length === 2) {
        bg.moveTo(exits[0][0], exits[0][1]);
        bg.quadraticCurveTo(x, z, exits[1][0], exits[1][1]);
      } else
        for (const [ex, ez] of exits) {
          bg.moveTo(x, z);
          bg.lineTo(ex, ez);
        }
      bg.stroke();
    }
    for (const entrance of layout.terrain?.entrances ?? []) {
      bg.beginPath();
      [entrance.from, ...(entrance.via ?? []), entrance.to].forEach((p, i) => {
        const [x, z] = ax(p.q, p.r);
        if (i) bg.lineTo(x, z);
        else bg.moveTo(x, z);
      });
      bg.stroke();
    }
    for (const p of [
      layout.castle,
      ...layout.modules.filter(m => !m.moduleId.startsWith('__flag')),
      ...layout.attachments,
    ]) {
      const [x, z] = ax(p.q, p.r);
      bg.save();
      bg.translate(x + p.ox * sx, z + p.oz * sz);
      bg.rotate(-p.rotY);
      const w = sx * (p === layout.castle ? 0.82 : 0.66),
        h = sz * (p === layout.castle ? 0.86 : 0.7);
      bg.fillStyle = 'rgba(18,37,35,0.2)';
      bg.fillRect(-w + sx * 0.15, -h + sz * 0.2, w * 2, h * 2);
      bg.fillStyle = layout.biome === 'snow' ? '#687a83' : '#53594a';
      bg.fillRect(-w, -h, w * 2, h * 2);
      bg.fillStyle = layout.biome === 'japan' ? '#777762' : '#85816b';
      bg.beginPath();
      bg.moveTo(-w, -h);
      bg.lineTo(0, -h * 0.65);
      bg.lineTo(0, h * 0.65);
      bg.lineTo(-w, h);
      bg.closePath();
      bg.fill();
      if (layout.biome === 'japan') {
        bg.fillStyle = '#41483e';
        bg.fillRect(-w * 0.72, -h * 0.68, w * 1.44, h * 1.36);
        bg.strokeStyle = '#93907a';
        bg.lineWidth = sx * 0.045;
        bg.strokeRect(-w * 0.72, -h * 0.68, w * 1.44, h * 1.36);
      }
      bg.restore();
    }
    for (const p of layout.decor) {
      if (!/tree|pine|palm|bamboo|cactus/i.test(p.model)) continue;
      const [x, z] = ax(p.q, p.r);
      const radius = sx * (0.46 + (Math.abs(p.q * 7 + p.r * 11) % 5) * 0.025);
      bg.save();
      bg.translate(x + p.ox * sx, z + p.oz * sz);
      bg.fillStyle = 'rgba(28,47,36,0.2)';
      bg.beginPath();
      bg.ellipse(sx * 0.13, sz * 0.22, radius, radius * 0.8, 0, 0, Math.PI * 2);
      bg.fill();
      bg.fillStyle = layout.biome === 'japan' ? '#ad4e72' : '#35664e';
      if (/pine|bamboo/i.test(p.model)) {
        bg.beginPath();
        bg.moveTo(0, -radius * 1.2);
        bg.lineTo(radius * 0.85, radius * 0.7);
        bg.lineTo(-radius * 0.85, radius * 0.7);
        bg.closePath();
        bg.fill();
      } else {
        bg.beginPath();
        bg.arc(0, 0, radius, 0, Math.PI * 2);
        bg.fill();
      }
      bg.fillStyle = layout.biome === 'japan' ? '#c66083' : '#477c5b';
      bg.beginPath();
      bg.arc(-radius * 0.22, -radius * 0.24, radius * 0.55, 0, Math.PI * 2);
      bg.fill();
      bg.restore();
    }
  }

  setSymbols(sources: readonly MinimapSymbolSource[]): void {
    if (this.ctx) this.symbols.setSources(sources);
  }

  setZoom(factor: number): void {
    this.zoom = Math.max(0.75, Math.min(6, this.zoom * factor));
  }
  recenter(): void {
    this.following = true;
    this.zoom = Math.max(2, this.zoom);
  }
  pan(dx: number, dz: number): void {
    this.following = false;
    this.center.x = Math.max(
      this.bounds.x,
      Math.min(this.bounds.x + this.bounds.width, this.center.x - dx / this.scale),
    );
    this.center.z = Math.max(
      this.bounds.z,
      Math.min(this.bounds.z + this.bounds.height, this.center.z - dz / this.scale),
    );
  }

  hitTest(x: number, y: number, frame: WorldMinimapSnapshot): MinimapPoint | null {
    return (
      frame.points.find(p => {
        const [px, py] = this.project(p.x, p.z);
        return Math.hypot(px - x, py - y) < 11;
      }) ?? null
    );
  }

  private project(x: number, z: number): [number, number] {
    return [
      this.width / 2 + (x - this.center.x) * this.scale,
      this.height / 2 + (z - this.center.z) * this.scale,
    ];
  }

  draw(frame: WorldMinimapSnapshot): void {
    const ctx = this.ctx;
    if (!ctx) return;
    this.width = this.canvas.clientWidth || 300;
    this.height = this.canvas.clientHeight || 208;
    const dpr = Math.min(2, this.canvas.ownerDocument.defaultView?.devicePixelRatio ?? 1);
    if (
      this.canvas.width !== Math.round(this.width * dpr) ||
      this.canvas.height !== Math.round(this.height * dpr)
    ) {
      this.canvas.width = Math.round(this.width * dpr);
      this.canvas.height = Math.round(this.height * dpr);
    }
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    const fit = Math.min(
      (this.width - 28) / this.bounds.width,
      (this.height - 24) / this.bounds.height,
    );
    this.scale = fit * this.zoom;
    if (this.following) {
      // The overview shows the whole island; zooming gradually becomes a player-following radar.
      const follow = Math.min(1, Math.max(0, this.zoom - 1));
      this.center = {
        x: (this.bounds.x + this.bounds.width / 2) * (1 - follow) + frame.player.x * follow,
        z: (this.bounds.z + this.bounds.height / 2) * (1 - follow) + frame.player.z * follow,
      };
    }
    ctx.fillStyle = this.water;
    ctx.fillRect(0, 0, this.width, this.height);
    const scale = this.scale,
      [bx, bz] = this.project(this.bounds.x, this.bounds.z);
    ctx.drawImage(
      this.background,
      bx,
      bz,
      (this.background.width / this.rasterScale) * scale,
      (this.background.height / this.rasterScale) * scale,
    );
    if (frame.route.length > 1) {
      ctx.beginPath();
      frame.route.forEach((p, i) => {
        const [x, y] = this.project(p.x, p.z);
        if (i) ctx.lineTo(x, y);
        else ctx.moveTo(x, y);
      });
      ctx.lineJoin = 'round';
      ctx.lineCap = 'round';
      ctx.strokeStyle = INK;
      ctx.lineWidth = 5.5;
      ctx.stroke();
      ctx.strokeStyle = '#ffd447';
      ctx.lineWidth = 3.5;
      ctx.stroke();
    }
    // Keep dense 100+ node worlds readable, retaining the objective and nearby useful services.
    const priority = (p: MinimapPoint): number =>
      p.id === frame.targetId
        ? 0
        : p.kind === 'npc' || p.kind === 'market' || p.kind === 'portal'
          ? 1
          : p.locked
            ? 3
            : 2;
    const visible: MinimapPoint[] = [];
    for (const point of [...frame.points].sort((a, b) => priority(a) - priority(b))) {
      const [x, y] = this.project(point.x, point.z);
      if (
        visible.some(p => {
          const [px, py] = this.project(p.x, p.z);
          return Math.hypot(px - x, py - y) < 21;
        })
      )
        continue;
      visible.push(point);
    }
    const nearby = (kind: 'challenge' | 'content'): Set<string> =>
      new Set(
        frame.points
          .filter(p => p.kind === kind && !p.locked && !p.completed && p.id !== frame.targetId)
          .sort(
            (a, b) =>
              Math.hypot(a.x - frame.player.x, a.z - frame.player.z) -
              Math.hypot(b.x - frame.player.x, b.z - frame.player.z),
          )
          .slice(0, 2)
          .map(p => p.id),
      );
    const nearbyChallenges = nearby('challenge'),
      nearbyContent = nearby('content');
    for (const point of visible.reverse()) {
      const compact =
        this.zoom < 2 &&
        point.id !== frame.targetId &&
        ((point.kind === 'content' && !nearbyContent.has(point.id)) ||
          (point.kind === 'challenge' && !nearbyChallenges.has(point.id)));
      const distance = Math.hypot(point.x - frame.player.x, point.z - frame.player.z);
      // Fade from outline at three tiles to fully filled within one and a half tiles.
      const proximity = point.locked
        ? 0
        : Math.max(0, Math.min(1, (frame.sx * 3 - distance) / (frame.sx * 1.5)));
      this.drawPoint(point, frame.targetId, compact, proximity);
    }
    const [px, pz] = this.project(frame.player.x, frame.player.z);
    ctx.save();
    ctx.translate(px, pz);
    ctx.rotate(Math.PI - frame.player.heading);
    ctx.beginPath();
    ctx.moveTo(0, 0);
    ctx.arc(0, 0, 32, -Math.PI / 2 - 0.45, -Math.PI / 2 + 0.45);
    ctx.closePath();
    ctx.fillStyle = 'rgba(255,255,255,0.16)';
    ctx.fill();
    ctx.beginPath();
    ctx.moveTo(0, -10);
    ctx.lineTo(-7, 7);
    ctx.lineTo(0, 3);
    ctx.lineTo(7, 7);
    ctx.closePath();
    ctx.strokeStyle = INK;
    ctx.lineWidth = 3;
    ctx.stroke();
    ctx.fillStyle = '#ffffff';
    ctx.fill();
    ctx.restore();
  }

  private drawPoint(
    point: MinimapPoint,
    selected: string | null,
    compact = false,
    proximity = 0,
  ): void {
    const ctx = this.ctx!;
    let [x, y] = this.project(point.x, point.z);
    const margin = 16;
    const outside = x < margin || x > this.width - margin || y < margin || y > this.height - margin;
    if (outside && point.id !== selected) return;
    x = Math.max(margin, Math.min(this.width - margin, x));
    y = Math.max(margin, Math.min(this.height - margin, y));
    ctx.save();
    ctx.translate(x, y);
    if (point.id === selected) {
      ctx.beginPath();
      ctx.arc(0, 0, 12, 0, Math.PI * 2);
      ctx.strokeStyle = INK;
      ctx.lineWidth = 4;
      ctx.stroke();
      ctx.strokeStyle = '#ffda65';
      ctx.lineWidth = 1.5;
      ctx.stroke();
    }
    const size = compact ? 12 : 18;
    // Compact markers use the very same glyph, only scaled down.
    this.symbols.draw(ctx, point.kind, size, point.locked ? '#bac2c5' : undefined, proximity);
    if (point.locked || point.completed) {
      ctx.save();
      ctx.translate(size * 0.36, size * 0.36);
      this.symbols.draw(ctx, point.locked ? 'locked' : 'completed', size * 0.55);
      ctx.restore();
    }
    ctx.restore();
  }

  dispose(): void {
    this.background.width = 0;
    this.background.height = 0;
  }
}
