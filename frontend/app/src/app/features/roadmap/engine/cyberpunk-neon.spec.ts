import * as THREE from 'three';
import { describe, expect, it, vi } from 'vitest';
import { buildNeonOutlines } from './cyberpunk-neon';
import type { WorldLayout } from '../domain/world-gen/world-gen';

describe('elevated cyberpunk hex outlines', () => {
  it('lights the actual route and limits the number of real street lights', () => {
    const scene = new THREE.Scene();
    const layout = {
      tiles: [],
      islets: [],
      roads: [
        { q: 0, r: 0 },
        { q: 1, r: 0 },
        { q: 2, r: 0 },
      ],
      decor: Array.from({ length: 20 }, (_, q) => ({
        q,
        r: 1,
        model: '/assets/roadmap/world/Hexagon/Assets/gltf/decoration/cyberpunk/streetlight.glb',
      })),
    } as unknown as WorldLayout;
    const result = buildNeonOutlines({
      scene,
      layout,
      radius: 1.15,
      tileTop: 0.15,
      ax: (q, r) => [2 * (q + r / 2), Math.sqrt(3) * r],
      groundHeight: () => 3,
    });
    const routes = scene.getObjectByName('cyberpunk-road-guides');
    expect(routes).toBeDefined();
    const lightSources: THREE.PointLight[] = [];
    routes!.traverse(object => {
      if (object instanceof THREE.PointLight) lightSources.push(object);
    });
    expect(lightSources.length).toBeGreaterThan(0);
    expect(lightSources.length).toBeLessThanOrEqual(6);
    expect(lightSources.every(light => !light.castShadow)).toBe(true);
    const lighting = result.roadLighting!;
    const originalCount = scene.children.length;
    lighting.update(35, 0);
    expect(lightSources.every(light => light.position.x > 20)).toBe(true);
    lighting.setEnabled(false);
    expect(lightSources.every(light => !light.visible)).toBe(true);
    expect(routes!.getObjectByName('cyberpunk-path-strips')?.visible).toBe(true);
    lighting.setEnabled(true);
    expect(scene.children.length).toBe(originalCount);
    const core = routes!.getObjectByName('cyberpunk-path-strips') as THREE.Mesh;
    expect(new THREE.Box3().setFromObject(core).min.y).toBeGreaterThan(3);
    const dispose = vi.spyOn(core.geometry, 'dispose');
    lighting.dispose();
    lighting.dispose();
    expect(dispose).toHaveBeenCalledOnce();
    expect(routes!.parent).toBeNull();
  });
  it('keeps the neon borders on the raised hex surface', () => {
    const context = {
      scene: new THREE.Scene(),
      layout: { tiles: [{ q: 0, r: 0 }], roads: [], islets: [] } as unknown as WorldLayout,
      ax: (q: number, r: number): [number, number] => [2 * (q + r / 2), Math.sqrt(3) * r],
      radius: 1.15,
      tileTop: 0.15,
      groundHeight: (): number => 3,
    };
    const result = buildNeonOutlines(context);
    const bounds = new THREE.Box3().setFromObject(context.scene);
    expect(bounds.min.y).toBeGreaterThan(3);
    expect(result.objs.length).toBeGreaterThan(0);
    result.objs.forEach(object => {
      object.geometry.dispose();
      const materials = Array.isArray(object.material) ? object.material : [object.material];
      materials.forEach(material => material.dispose());
    });
  });
});
