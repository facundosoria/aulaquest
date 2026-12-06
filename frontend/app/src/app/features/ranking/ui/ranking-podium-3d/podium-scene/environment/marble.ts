import * as THREE from 'three';

import { fbm } from './noise';

const WIDTH = 256;
const HEIGHT = 128;

/**
 * Polished black marble with violet veins, drawn once on a small canvas (the prototype used
 * 640x320). Without a 2D context (jsdom, a locked-down browser) there is no texture and the
 * marble keeps its plain color.
 */
export function createMarbleTexture(): THREE.CanvasTexture | null {
  const canvas = document.createElement('canvas');
  canvas.width = WIDTH;
  canvas.height = HEIGHT;
  const context = canvas.getContext('2d');
  if (!context) return null;
  const image = context.createImageData(WIDTH, HEIGHT);
  for (let y = 0; y < HEIGHT; y++) {
    for (let x = 0; x < WIDTH; x++) {
      const u = (x / WIDTH) * 6;
      const v = (y / HEIGHT) * 3;
      const warp = fbm(u * 0.9 + 5.2, v * 0.9 + 1.3);
      const vein = Math.pow(1 - Math.abs(Math.sin((u * 1.4 + v * 0.9 + warp * 4.5) * Math.PI)), 14);
      const second = Math.sin((u * 0.6 - v * 1.2 + fbm(u * 1.7 + 9, v * 1.7 + 3) * 5.0) * Math.PI);
      const vein2 = Math.pow(1 - Math.abs(second), 22) * 0.6;
      const base = 0.065 + fbm(u * 1.6 + 2.0, v * 1.6 + 7.0) * 0.075;
      const k = Math.min(1, vein * 0.9 + vein2);
      const i = (y * WIDTH + x) * 4;
      image.data[i] = Math.min(255, (base * 0.9 + k * 0.5) * 255);
      image.data[i + 1] = Math.min(255, (base * 0.8 + k * 0.42) * 255);
      image.data[i + 2] = Math.min(255, (base * 1.3 + k * 0.62) * 255);
      image.data[i + 3] = 255;
    }
  }
  context.putImageData(image, 0, 0);
  const texture = new THREE.CanvasTexture(canvas);
  texture.colorSpace = THREE.SRGBColorSpace;
  texture.wrapS = THREE.RepeatWrapping;
  texture.wrapT = THREE.RepeatWrapping;
  texture.anisotropy = 4;
  return texture;
}
