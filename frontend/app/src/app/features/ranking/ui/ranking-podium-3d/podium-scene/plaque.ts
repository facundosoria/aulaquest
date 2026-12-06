import * as THREE from 'three';

import { createCanvasTexture, fitWidth, fontFamily, wrapLines } from './canvas-text';

/** Size of the plate of a plaque, in world units; the frame adds a hand on each side. */
export const PLAQUE = { width: 2.38, height: 0.78 };
const FRAME = 0.025;
const PIXELS_PER_UNIT = 600;

/** What a plaque says: the place, who holds it and what they have. */
export interface PlaqueContent {
  position: number | null;
  label: string;
  labelBlurred?: boolean;
  /** The value with its unit ("410 XP"). */
  value: string;
  isMe: boolean;
}

export interface Plaque {
  group: THREE.Group;
  /** Writes a place on the plate; `empty` (a text) leaves it as an unclaimed step. */
  setContent(content: PlaqueContent | null, empty: string, accent?: number): void;
}

const css = (hex: number): string => `#${hex.toString(16).padStart(6, '0')}`;

/** A short wooden standard: medal to the left, name and XP in separate reading bands.
 * The cloth silhouette echoes the title banner; no oversized rectangular metal frame.
 */
export function buildPlaque(medalColor: number): Plaque {
  const group = new THREE.Group();
  const metal = new THREE.MeshStandardMaterial({
    color: medalColor,
    roughness: 0.5,
    metalness: 0.45,
  });
  const rail = new THREE.Mesh(
    new THREE.CylinderGeometry(FRAME, FRAME, PLAQUE.width + 0.1, 8),
    metal,
  );
  rail.rotation.z = Math.PI / 2;
  rail.position.y = PLAQUE.height / 2 + 0.025;
  rail.castShadow = true;
  group.add(rail);

  const { canvas, texture } = createCanvasTexture(
    Math.round(PLAQUE.width * PIXELS_PER_UNIT),
    Math.round(PLAQUE.height * PIXELS_PER_UNIT),
  );
  texture.generateMipmaps = false;
  texture.minFilter = THREE.LinearFilter;
  texture.anisotropy = 1;
  const plate = new THREE.Mesh(
    new THREE.PlaneGeometry(PLAQUE.width, PLAQUE.height),
    new THREE.MeshBasicMaterial({
      map: texture,
      toneMapped: false,
      transparent: true,
      alphaTest: 0.5,
      side: THREE.DoubleSide,
    }),
  );
  plate.position.z = 0.04;
  group.add(plate);

  return {
    group,
    setContent(content, empty, accent = medalColor) {
      metal.color.setHex(accent);
      const context = canvas.getContext('2d', { willReadFrequently: true });
      if (!context) return;
      const { width, height } = canvas;
      const family = fontFamily();
      context.clearRect(0, 0, width, height);
      // Two silhouettes give the cloth a fine embroidered hem, with clipped bottom corners.
      const silhouette = (inset: number): void => {
        context.beginPath();
        context.moveTo(inset, inset);
        context.lineTo(width - inset, inset);
        context.lineTo(width - inset, height * 0.88 - inset);
        context.lineTo(width - height * 0.12 - inset, height - inset);
        context.lineTo(height * 0.12 + inset, height - inset);
        context.lineTo(inset, height * 0.88 - inset);
        context.closePath();
        context.fill();
      };
      context.fillStyle = css(accent);
      silhouette(0);
      context.fillStyle = content?.isMe ? '#27496f' : '#1f3a5f';
      silhouette(height * 0.025);
      context.textBaseline = 'middle';
      if (!content) {
        context.fillStyle = '#f4ecd8';
        context.textAlign = 'center';
        context.font = `700 ${height * 0.2}px ${family}`;
        context.fillText(fitWidth(context, empty, width * 0.8), width / 2, height / 2);
      } else {
        const discX = height * 0.39;
        context.fillStyle = css(accent);
        context.beginPath();
        context.arc(discX, height * 0.46, height * 0.22, 0, Math.PI * 2);
        context.fill();
        context.fillStyle = '#3b2414';
        context.textAlign = 'center';
        context.font = `800 ${height * 0.3}px ${family}`;
        context.fillText(String(content.position ?? '—'), discX, height * 0.46);

        const left = height * 0.78;
        const room = width - left - height * 0.14;
        context.textAlign = 'left';
        context.fillStyle = '#fff5dc';
        context.font = `700 ${height * 0.235}px ${family}`;
        const lines = wrapLines(context, content.label, room, 2);
        const firstY = lines.length === 1 ? height * 0.36 : height * 0.23;
        context.save();
        if (content.labelBlurred) context.filter = `blur(${height * 0.055}px)`;
        lines.forEach((line, i) => context.fillText(line, left, firstY + i * height * 0.27));
        context.restore();
        if (content.value) {
          context.fillStyle = '#e2c892';
          context.font = `600 ${height * 0.18}px ${family}`;
          context.fillText(fitWidth(context, content.value, room), left, height * 0.78);
        }
      }
      texture.needsUpdate = true;
    },
  };
}
