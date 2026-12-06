import * as THREE from 'three';

import { createCanvasTexture, fitWidth, fontFamily, wrapLines } from './canvas-text';

const WIDTH = 3.9;
const HEIGHT = 1.7;
const PIXELS_PER_UNIT = 480;
const CLOTH = '#1f3a5f';
const CLOTH_EDGE = '#14263f';
const GOLD = '#c9a24a';
const CREAM = '#f6ecd2';

export interface TitleBanner {
  group: THREE.Group;
  /** Writes the title and, under it, the course; no course leaves the title alone. */
  setContent(title: string, course: string | null): void;
}

/**
 * The title as a blue banner hanging from a gold rod, with a thin gold border and a
 * swallowtail hem, the one blue accent of the scene. Only the title and the course go on it.
 */
export function buildTitleBanner(): TitleBanner {
  const group = new THREE.Group();
  const gold = new THREE.MeshStandardMaterial({
    color: 0xc9a24a,
    roughness: 0.4,
    metalness: 0.6,
    flatShading: true,
  });
  const rod = new THREE.Mesh(new THREE.CylinderGeometry(0.06, 0.06, WIDTH + 0.4, 10), gold);
  rod.rotation.z = Math.PI / 2;
  rod.position.y = HEIGHT / 2 + 0.05;
  rod.castShadow = true;
  group.add(rod);
  for (const side of [-1, 1]) {
    const knob = new THREE.Mesh(new THREE.SphereGeometry(0.11, 12, 8), gold);
    knob.position.set((side * (WIDTH + 0.4)) / 2, HEIGHT / 2 + 0.05, 0);
    group.add(knob);
  }

  const { canvas, texture } = createCanvasTexture(
    Math.round(WIDTH * PIXELS_PER_UNIT),
    Math.round(HEIGHT * PIXELS_PER_UNIT),
  );
  const cloth = new THREE.Mesh(
    new THREE.PlaneGeometry(WIDTH, HEIGHT),
    new THREE.MeshBasicMaterial({
      map: texture,
      transparent: true,
      alphaTest: 0.5,
      toneMapped: false,
      side: THREE.DoubleSide,
    }),
  );
  group.add(cloth);

  /** The cloth: a rectangle with a swallowtail notch at the bottom. */
  const shape = (context: CanvasRenderingContext2D, inset: number): void => {
    const { width, height } = canvas;
    const notch = height * 0.14;
    context.beginPath();
    context.moveTo(inset, inset);
    context.lineTo(width - inset, inset);
    context.lineTo(width - inset, height - inset);
    context.lineTo(width / 2, height - inset - notch);
    context.lineTo(inset, height - inset);
    context.closePath();
  };

  return {
    group,
    setContent(title, course) {
      const context = canvas.getContext('2d');
      if (!context) return;
      const { width, height } = canvas;
      const family = fontFamily();
      context.clearRect(0, 0, width, height);
      shape(context, 0);
      context.fillStyle = CLOTH;
      context.fill();
      context.lineWidth = height * 0.03;
      context.strokeStyle = CLOTH_EDGE;
      context.stroke();
      shape(context, height * 0.06);
      context.lineWidth = height * 0.012;
      context.strokeStyle = GOLD;
      context.stroke();

      context.textAlign = 'center';
      context.textBaseline = 'middle';
      context.fillStyle = CREAM;
      context.font = `800 ${height * 0.27}px ${family}`;
      const top = course ? height * 0.3 : height * 0.42;
      context.fillText(fitWidth(context, title, width * 0.84), width / 2, top);
      if (course) {
        // A thin gold rule with a diamond, then the course in up to two lines.
        const ruleY = height * 0.47;
        context.strokeStyle = GOLD;
        context.lineWidth = height * 0.01;
        context.beginPath();
        context.moveTo(width * 0.28, ruleY);
        context.lineTo(width * 0.72, ruleY);
        context.stroke();
        context.fillStyle = GOLD;
        context.beginPath();
        context.moveTo(width / 2 - height * 0.055, ruleY - height * 0.055);
        context.lineTo(width / 2 + height * 0.055, ruleY - height * 0.055);
        context.lineTo(width / 2 + height * 0.055, ruleY + height * 0.015);
        context.lineTo(width / 2, ruleY + height * 0.07);
        context.lineTo(width / 2 - height * 0.055, ruleY + height * 0.015);
        context.fill();
        context.fillStyle = '#e8d9ae';
        context.font = `600 ${height * 0.125}px ${family}`;
        const lines = wrapLines(context, course, width * 0.78, 2);
        lines.forEach((line, i) =>
          context.fillText(line, width / 2, height * 0.6 + i * height * 0.145),
        );
      }
      texture.needsUpdate = true;
    },
  };
}
