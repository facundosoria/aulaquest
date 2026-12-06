import { describe, expect, it } from 'vitest';
import * as THREE from 'three';
import { buildOceanShore } from './ocean-shore';
import {
  OCEAN_SEGMENTS,
  OCEAN_SPAN,
  OCEAN_Y,
  PIRATE_OCEAN_PALETTE,
  WANDER_ARC_SWING,
  WANDER_ARRIVE_DIST,
  buildOcean,
  oceanColorAt,
  oceanWaveHeight,
  pickWanderTarget,
  pickWanderTargetArc,
  stepShipToward,
} from './ocean-3d';

describe('Ocean (pirate seas)', () => {
  it('drives fine water detail through the material clock as well as the coarse swell', () => {
    const ocean = buildOcean();
    const shader = {
      uniforms: {} as Record<string, { value: unknown }>,
      vertexShader: THREE.ShaderLib.standard.vertexShader,
      fragmentShader: THREE.ShaderLib.standard.fragmentShader,
    };
    (ocean.mesh.material as THREE.MeshStandardMaterial).onBeforeCompile(
      shader as Parameters<THREE.MeshStandardMaterial['onBeforeCompile']>[0],
      {} as THREE.WebGLRenderer,
    );
    expect(shader.uniforms['uOceanTime']).toBeDefined();
    ocean.update(4.5);
    expect(shader.uniforms['uOceanTime'].value).toBe(4.5);
    ocean.dispose();
  });

  it('releases geometry, material and the owned shore texture exactly once', () => {
    const shore = buildOceanShore(
      { tiles: [{ q: 0, r: 0 }], roads: [], islets: [] },
      2,
      Math.sqrt(3),
    )!;
    const ocean = buildOcean(100, PIRATE_OCEAN_PALETTE, shore);
    const scene = new THREE.Scene();
    scene.add(ocean.mesh);
    let disposals = 0;
    for (const resource of [
      ocean.mesh.geometry,
      ocean.mesh.material as THREE.Material,
      shore.texture,
    ]) {
      resource.addEventListener('dispose', () => disposals++);
    }
    ocean.dispose();
    ocean.dispose();
    expect(disposals).toBe(3);
    expect(ocean.mesh.parent).toBeNull();
  });

  it('keeps translated water in phase with world-space shoreline foam', () => {
    const ocean = buildOcean();
    ocean.mesh.position.set(310, OCEAN_Y, -175);
    ocean.update(3);
    const pos = ocean.mesh.geometry.getAttribute('position');
    expect(pos.getY(0)).toBeCloseTo(oceanWaveHeight(pos.getX(0) + 310, pos.getZ(0) - 175, 3));
    ocean.mesh.geometry.dispose();
    (ocean.mesh.material as THREE.Material).dispose();
  });
  it('surface sits between the sand and water hex levels', () => {
    expect(OCEAN_Y).toBeGreaterThan(-0.35);
    expect(OCEAN_Y).toBeLessThan(0);
  });

  it('swell is deterministic and bounded', () => {
    expect(oceanWaveHeight(3, -2, 1.5)).toBe(oceanWaveHeight(3, -2, 1.5));
    expect(Math.abs(oceanWaveHeight(10, 4, 7))).toBeLessThanOrEqual(0.15);
    expect(oceanWaveHeight(0, 0, 0)).not.toBe(oceanWaveHeight(0, 0, 2));
  });

  it('paints flat bands from shore to deep water', () => {
    expect(oceanColorAt(0, OCEAN_SPAN, PIRATE_OCEAN_PALETTE).getHex()).toBe(
      PIRATE_OCEAN_PALETTE.shore,
    );
    expect(oceanColorAt(OCEAN_SPAN * 0.3, OCEAN_SPAN, PIRATE_OCEAN_PALETTE).getHex()).toBe(
      PIRATE_OCEAN_PALETTE.mid,
    );
    expect(oceanColorAt(OCEAN_SPAN * 0.49, OCEAN_SPAN, PIRATE_OCEAN_PALETTE).getHex()).toBe(
      PIRATE_OCEAN_PALETTE.deep,
    );
  });

  it('builds a coarse flat-shaded plane below the island', () => {
    const ocean = buildOcean();
    expect(ocean.mesh.position.y).toBe(OCEAN_Y);
    const pos = ocean.mesh.geometry.getAttribute('position') as THREE.BufferAttribute;
    expect(pos.count).toBe((OCEAN_SEGMENTS + 1) * (OCEAN_SEGMENTS + 1));
    const mat = ocean.mesh.material as THREE.MeshStandardMaterial;
    expect(mat.flatShading).toBe(true);
    expect(mat.vertexColors).toBe(true);
    expect(ocean.mesh.geometry.getAttribute('color')).toBeTruthy();
  });

  it('update moves vertices with the swell', () => {
    const ocean = buildOcean();
    const pos = ocean.mesh.geometry.getAttribute('position') as THREE.BufferAttribute;
    ocean.update(2.5);
    expect(pos.getY(0)).toBeCloseTo(oceanWaveHeight(pos.getX(0), pos.getZ(0), 2.5));
    expect(pos.version).toBeGreaterThan(0);
  });
});

describe('Ship wandering (pirate seas)', () => {
  it('picks waypoints inside the ring', () => {
    for (const rand of [0, 0.25, 0.5, 0.75, 0.999]) {
      const [x, z] = pickWanderTarget(10, -4, 20, 38, () => rand);
      const dist = Math.hypot(x - 10, z + 4);
      expect(dist).toBeGreaterThanOrEqual(20);
      expect(dist).toBeLessThanOrEqual(38);
    }
  });

  it('advances bow-first toward the waypoint', () => {
    const step = stepShipToward(0, 0, 0, 0, 10, 2, 0.5);
    expect(step.arrived).toBe(false);
    expect(step.heading).toBeCloseTo(0);
    expect(step.z).toBeGreaterThan(0);
    expect(step.x).toBeCloseTo(0);
  });

  it('turns at most the max rate per step', () => {
    const step = stepShipToward(0, 0, 0, -10, 0, 5, 0.5, 1);
    expect(step.heading).toBeCloseTo(-0.5);
    expect(step.arrived).toBe(false);
  });

  it('arrives without moving once inside the arrival radius', () => {
    const step = stepShipToward(0, 0, 1, 0, WANDER_ARRIVE_DIST / 2, 5, 0.5);
    expect(step.arrived).toBe(true);
    expect(step.x).toBe(0);
    expect(step.z).toBe(0);
  });

  it('keeps arc waypoints near the current bearing', () => {
    for (const rand of [0, 0.25, 0.5, 0.75, 0.999]) {
      const [x, z] = pickWanderTargetArc(10, -4, 20, 38, 1.2, WANDER_ARC_SWING, () => rand);
      const dist = Math.hypot(x - 10, z + 4);
      expect(dist).toBeGreaterThanOrEqual(20);
      expect(dist).toBeLessThanOrEqual(38);
      let diff = Math.atan2(x - 10, z + 4) - 1.2;
      while (diff > Math.PI) diff -= Math.PI * 2;
      while (diff < -Math.PI) diff += Math.PI * 2;
      expect(Math.abs(diff)).toBeLessThanOrEqual(WANDER_ARC_SWING + 1e-9);
    }
  });
});
