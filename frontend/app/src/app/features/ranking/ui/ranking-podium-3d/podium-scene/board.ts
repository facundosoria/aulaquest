import * as THREE from 'three';

import type { RankingPodiumCutoff, RankingPodiumListRow } from '../ranking-podium-3d.models';
import { createCanvasTexture, fitWidth, fontFamily, wrapLines } from './canvas-text';

const WIDTH = 8.2;
const PIXELS_PER_UNIT = 320;
const HEADER = 0.8;
/** The line with the names of the columns, under the title. */
const COLUMNS = 0.42;
const ROW = 0.68;
/** Room a cutoff caption takes before the row it precedes, and the jump of skipped places. */
const CUT = 0.34;
const GAP = 0.24;
const PAD = 0.12;
/** How far above the grass the board hangs, on its posts. */
const LIFT = 0.7;
const FRAME = 0.2;

/** Colors of the standing of a row, the same meaning as the table of the page (RF-RNK-04). */
const STANDING_COLOR: Record<RankingPodiumListRow['standing'], string> = {
  promo: '#4caf50',
  regular: '#d9b26f',
  risk: '#d9534f',
};
const CUT_COLOR = { p90: '#2e7d32', p10: '#b3261e' } as const;
/** Where the columns are: the place and the name on the left, the figures centered, the points on the right. */
const COL = {
  place: 0.4,
  name: 1.1,
  level: 3.9,
  badges: 5.05,
  mandatory: 6.3,
  points: WIDTH - 0.3,
};
/** The columns when the percentile takes one more (RF-RNK-02), closer to each other. */
const COL_WITH_PERCENTILE = {
  ...COL,
  level: 3.45,
  badges: 4.35,
  mandatory: 5.35,
  percentile: 6.35,
};
const WOOD = '#6b4423';

export interface BoardTexts {
  title: string;
  xp: string;
  score: string;
  /** Names of the columns: level, badges and mandatory challenges passed. */
  level: string;
  badges: string;
  mandatory: string;
  percentile: string;
}

export interface Board {
  group: THREE.Group;
  setRows(
    rows: readonly RankingPodiumListRow[],
    texts: BoardTexts,
    cutoffs?: readonly RankingPodiumCutoff[],
  ): void;
  /** Width of the board with its frame, in world units. */
  readonly width: number;
  /** Height of its middle above the grass, to look at it. */
  readonly centerY: number;
}

function drawSharedPlaceMark(
  context: CanvasRenderingContext2D,
  x: number,
  y: number,
  size: number,
): void {
  context.save();
  context.strokeStyle = context.fillStyle;
  context.lineWidth = size * 0.085;
  context.beginPath();
  for (const offset of [0, size * 0.45]) {
    const center = x + offset;
    const head = y - size * 0.18;
    const shoulders = y + size * 0.3;
    context.moveTo(center + size * 0.15, head);
    context.arc(center, head, size * 0.15, 0, Math.PI * 2);
    context.moveTo(center - size * 0.22, shoulders);
    context.arc(center, shoulders, size * 0.22, Math.PI, 0);
  }
  context.stroke();
  context.restore();
}

/**
 * The ranking table beside the podium as one wooden board on two posts: a header with the title
 * and, on parchment, one row per place after the podium, in order and without overlapping. Each
 * row shows the place, the name and the points aligned to the right; a band of the standing's
 * color marks the row, the cutoffs (P90, P10) are written before the row that follows them, a
 * wider gap marks skipped places and the student's own row is highlighted in gold. It is one
 * texture on one plane, so it stays sharp and costs a single draw.
 */
export function buildBoard(): Board {
  const group = new THREE.Group();
  const wood = new THREE.MeshStandardMaterial({
    color: 0x5e3c20,
    roughness: 0.95,
    flatShading: true,
  });
  const frame = new THREE.Mesh(new THREE.BoxGeometry(1, 1, 0.16), wood);
  frame.castShadow = true;
  frame.receiveShadow = true;
  const posts = [-1, 1].map(side => {
    const post = new THREE.Mesh(new THREE.BoxGeometry(0.2, 1, 0.2), wood);
    post.position.set((side * (WIDTH + FRAME * 2 - 0.5)) / 2, 0, -0.02);
    post.castShadow = true;
    return post;
  });
  group.add(frame, ...posts);

  let face: THREE.Mesh | null = null;
  let centerY = 3;

  return {
    group,
    width: WIDTH + FRAME * 2,
    get centerY(): number {
      return centerY;
    },
    setRows(rows, texts, cutoffs = []) {
      // Height of the parchment: the header and every row with its captions and gaps.
      let body = PAD + COLUMNS + cutoffs.length * CUT;
      for (const row of rows) {
        if (row.gapBefore) body += GAP;
        body += ROW;
      }
      const total = HEADER + body + PAD;
      centerY = LIFT + FRAME + total / 2;

      if (face) {
        face.geometry.dispose();
        (face.material as THREE.MeshStandardMaterial).map?.dispose();
        (face.material as THREE.Material).dispose();
        group.remove(face);
      }
      // Keep long classifications within the texture budget of modest GPUs.
      const density = Math.min(PIXELS_PER_UNIT, 2048 / Math.max(WIDTH, total));
      const { canvas, texture } = createCanvasTexture(
        Math.round(WIDTH * density),
        Math.round(total * density),
      );
      // This dynamic sign needs only the base texture level. Avoid generating GPU mipmaps
      // from a canvas that is replaced whenever the student's ranking changes.
      texture.generateMipmaps = false;
      texture.minFilter = THREE.LinearFilter;
      texture.magFilter = THREE.LinearFilter;
      texture.anisotropy = 1;
      face = new THREE.Mesh(
        new THREE.PlaneGeometry(WIDTH, total),
        new THREE.MeshBasicMaterial({ map: texture, toneMapped: false }),
      );
      face.position.set(0, LIFT + FRAME + total / 2, 0.1);
      face.receiveShadow = true;
      group.add(face);

      frame.scale.set(WIDTH + FRAME * 2, total + FRAME * 2, 1);
      frame.position.y = LIFT + FRAME + total / 2;
      posts.forEach(post => {
        post.scale.y = LIFT + FRAME + 0.6;
        post.position.y = (LIFT + FRAME + 0.6) / 2;
      });

      const context = canvas.getContext('2d', { willReadFrequently: true });
      if (!context) return;
      const family = fontFamily();
      const withPercentile = rows.some(row => row.percentile !== null);
      const col: typeof COL_WITH_PERCENTILE | typeof COL = withPercentile
        ? COL_WITH_PERCENTILE
        : COL;
      const px = (units: number): number => units * density;
      const width = canvas.width;
      context.fillStyle = '#f3e8c8';
      context.fillRect(0, 0, width, canvas.height);
      // Header on dark wood.
      context.fillStyle = WOOD;
      context.fillRect(0, 0, width, px(HEADER));
      context.fillStyle = '#c9a24a';
      context.fillRect(0, px(HEADER) - px(0.05), width, px(0.05));
      context.fillStyle = '#f6ecd2';
      context.textBaseline = 'middle';
      context.textAlign = 'center';
      context.font = `800 ${px(0.38)}px ${family}`;
      context.fillText(fitWidth(context, texts.title, width * 0.9), width / 2, px(HEADER) / 2);

      // The names of the columns.
      const head = px(HEADER) + px(COLUMNS) / 2 + px(PAD) / 2;
      context.fillStyle = '#7a6a4c';
      context.font = `800 ${px(0.15)}px ${family}`;
      context.textAlign = 'center';
      for (const [label, at] of [
        [texts.level, col.level],
        [texts.badges, col.badges],
        [texts.mandatory, col.mandatory],
        ...(withPercentile ? [[texts.percentile, COL_WITH_PERCENTILE.percentile]] : []),
      ] as [string, number][]) {
        // A long name shrinks to its column instead of losing letters.
        const text = label.toUpperCase();
        const room = px(withPercentile ? 0.95 : 1.1);
        context.font = `800 ${px(0.15)}px ${family}`;
        const fit = Math.min(1, room / context.measureText(text).width);
        context.font = `800 ${px(0.15) * fit}px ${family}`;
        context.fillText(text, px(at), head);
      }
      // The points are right-aligned, so their title sits over the middle of the widest one.
      context.font = `800 ${px(0.28)}px ${family}`;
      const widest = Math.max(
        0,
        ...rows.map(
          row =>
            context.measureText(
              `${row.value ?? '—'} ${row.metric === 'score' ? texts.score : texts.xp}`,
            ).width,
        ),
      );
      context.font = `800 ${px(0.15)}px ${family}`;
      context.textAlign = 'center';
      context.fillText(
        rows[0]?.metric === 'score' ? texts.score : texts.xp,
        px(COL.points) - widest / 2,
        head,
      );
      context.fillStyle = 'rgba(94, 60, 32, 0.35)';
      context.fillRect(px(0.3), px(HEADER + COLUMNS + PAD / 2), width - px(0.6), px(0.02));

      let y = px(HEADER + COLUMNS + PAD);
      const drawCut = (zone: RankingPodiumCutoff['zone'], index: number): void => {
        const cut = cutoffs.find(item => item.zone === zone && item.beforeRow === index);
        if (!cut) return;
        context.fillStyle = CUT_COLOR[zone];
        context.textAlign = 'left';
        context.font = `700 ${px(0.17)}px ${family}`;
        context.fillText(
          fitWidth(context, cut.label, width - px(0.6)),
          px(0.3),
          y + px(CUT) / 2 - px(0.02),
        );
        context.fillRect(px(0.3), y + px(CUT) - px(0.07), width - px(0.6), px(0.025));
        y += px(CUT);
      };
      for (const [index, row] of rows.entries()) {
        drawCut('p90', index);
        if (row.gapBefore) {
          context.fillStyle = '#8a7b5d';
          context.textAlign = 'center';
          context.font = `700 ${px(0.2)}px ${family}`;
          context.fillText('⋮', width / 2, y + px(GAP) / 2);
          y += px(GAP);
        }
        drawCut('p10', index);
        if (row.hidden) {
          const mid = y + px(ROW) / 2;
          context.fillStyle = '#7a6a4c';
          context.textAlign = 'left';
          context.font = `800 ${px(0.3)}px ${family}`;
          if (!row.omitPosition) context.fillText(String(row.position), px(COL.place), mid);
          // The compact API omits distant metrics. Draw blurred markers across every column.
          context.save();
          context.filter = `blur(${px(0.045)}px)`;
          context.fillStyle = 'rgba(91, 74, 51, 0.55)';
          for (const [center, width] of [
            [col.name + 0.72, 1.45],
            [col.level, 0.38],
            [col.badges, 0.38],
            [col.mandatory, 0.48],
            ...(withPercentile ? [[COL_WITH_PERCENTILE.percentile, 0.38]] : []),
            [COL.points - 0.42, 0.72],
          ]) {
            context.fillRect(px(center - width / 2), mid - px(0.08), px(width), px(0.16));
          }
          context.restore();
          y += px(ROW);
          context.fillStyle = 'rgba(94, 60, 32, 0.18)';
          context.fillRect(px(0.3), y - px(0.012), width - px(0.6), px(0.012));
          continue;
        }
        if (row.isMe) {
          context.fillStyle = '#f6d878';
          context.fillRect(px(0.14), y + px(0.03), width - px(0.28), px(ROW) - px(0.06));
        }
        context.fillStyle = STANDING_COLOR[row.standing];
        context.fillRect(px(0.14), y + px(0.03), px(0.09), px(ROW) - px(0.06));
        const mid = y + px(ROW) / 2;
        const blurred = (
          field: NonNullable<RankingPodiumListRow['blurredFields']>[number],
        ): boolean => !row.isMe && !!row.blurredFields?.includes(field);
        const blurMark = (center: number, markWidth: number): void => {
          context.save();
          context.filter = `blur(${px(0.045)}px)`;
          context.fillStyle = 'rgba(91, 74, 51, 0.55)';
          context.fillRect(px(center - markWidth / 2), mid - px(0.08), px(markWidth), px(0.16));
          context.restore();
        };
        context.fillStyle = row.isMe ? '#5a3a00' : '#3b2f22';
        context.textAlign = 'left';
        context.font = `800 ${px(0.3)}px ${family}`;
        const shared = row.sharedPosition != null;
        context.fillText(String(row.position), px(COL.place), mid, px(shared ? 0.43 : 0.65));
        if (shared) drawSharedPlaceMark(context, px(COL.place + 0.49), mid, px(0.2));
        const unit = row.metric === 'score' ? texts.score : texts.xp;
        context.textAlign = 'right';
        context.font = `800 ${px(0.28)}px ${family}`;
        if (blurred('XP')) blurMark(COL.points - 0.42, 0.72);
        else context.fillText(`${row.value ?? '—'} ${unit}`, px(COL.points), mid);
        context.textAlign = 'center';
        context.font = `700 ${px(0.27)}px ${family}`;
        if (blurred('LEVEL')) blurMark(col.level, 0.38);
        else context.fillText(row.level === null ? '—' : String(row.level), px(col.level), mid);
        if (blurred('BADGES')) blurMark(col.badges, 0.38);
        else context.fillText(row.badges == null ? '—' : String(row.badges), px(col.badges), mid);
        if (blurred('STATE')) blurMark(col.mandatory, 0.48);
        else
          context.fillText(
            row.mandatoryPct == null ? '—' : `${Math.round(row.mandatoryPct)} %`,
            px(col.mandatory),
            mid,
          );
        if (withPercentile) {
          if (blurred('PERCENTILE')) blurMark(COL_WITH_PERCENTILE.percentile, 0.38);
          else
            context.fillText(
              row.percentile === null ? '—' : String(row.percentile),
              px(COL_WITH_PERCENTILE.percentile),
              mid,
            );
        }
        context.textAlign = 'left';
        context.font = `${row.isMe ? 800 : 600} ${px(0.29)}px ${family}`;
        const room = px(col.level - 0.55 - col.name);
        if (blurred('NAME')) blurMark(col.name + 0.72, 1.45);
        else {
          context.font = `600 ${px(0.23)}px ${family}`;
          const lines = wrapLines(context, row.label, room, 2);
          lines.forEach((line, index) =>
            context.fillText(line, px(COL.name), mid + (index - (lines.length - 1) / 2) * px(0.27)),
          );
        }
        y += px(ROW);
        context.fillStyle = 'rgba(94, 60, 32, 0.18)';
        context.fillRect(px(0.3), y - px(0.012), width - px(0.6), px(0.012));
      }
      drawCut('p90', rows.length);
      drawCut('p10', rows.length);
      texture.needsUpdate = true;
    },
  };
}
