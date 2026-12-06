import type * as THREE from 'three';
import { Group } from 'three';
import { describe, expect, it } from 'vitest';
import { WORLD_BIOMES, type Biome } from '../domain/world-gen/world-gen';
import { buildPortal, fitPortalLabelText, portalLabel, type PortalState } from './zone-portal';

/** Meshes and point clouds of a portal: what it costs to draw. */
function drawables(group: THREE.Object3D): THREE.Object3D[] {
  const found: THREE.Object3D[] = [];
  group.traverse(object => {
    if ((object as THREE.Mesh).isMesh || (object as THREE.Points).isPoints) found.push(object);
  });
  return found;
}

describe('zone portal (HU-58)', () => {
  it('stands a structure around a surface with a glowing edge and a state gem', () => {
    const portal = buildPortal('open');

    expect(portal.group.name).toBe('zone-portal');
    expect(portal.group.children).toContain(portal.core);
    for (const part of ['zone-portal-lit', 'zone-portal-rim', 'zone-portal-gem']) {
      expect(portal.group.getObjectByName(part)).toBeTruthy();
    }
    expect(portal.group.getObjectByName('zone-portal-bar')).toBeUndefined();
  });

  it('bars a locked portal and draws no sparks into it', () => {
    const locked = buildPortal('locked').group;

    expect(locked.getObjectByName('zone-portal-bar')).toBeTruthy();
    expect(locked.getObjectByName('zone-portal-inflow')).toBeUndefined();
    expect(buildPortal('open').group.getObjectByName('zone-portal-inflow')).toBeTruthy();
  });

  it('keeps the colors of each state: violet open, red edge locked, green complete', () => {
    const ring = (state: PortalState): number => {
      const rim = buildPortal(state).group.getObjectByName('zone-portal-rim') as THREE.Mesh;
      return (rim.material as THREE.MeshBasicMaterial).color.getHex();
    };

    expect(ring('open')).toBe(0xa78bfa);
    expect(ring('locked')).toBe(0xdc2626);
    expect(ring('complete')).toBe(0x4ade80);
  });

  it('builds every biome as a few meshes', () => {
    for (const biome of WORLD_BIOMES) {
      const portal = buildPortal('locked', biome);

      expect(portal.group.getObjectByName('zone-portal-bar'), biome).toBeTruthy();
      expect(drawables(portal.group).length, biome).toBeLessThanOrEqual(12);
    }
  });

  it('gives each biome its own structure', () => {
    const vertices = (biome: Biome): number => {
      const stone = buildPortal('open', biome).group.getObjectByName('zone-portal-lit');
      return (stone as THREE.Mesh).geometry.attributes['position'].count;
    };

    expect(new Set(WORLD_BIOMES.map(vertices)).size).toBe(WORLD_BIOMES.length);
    expect(buildPortal('open', 'snow').group.getObjectByName('zone-portal-ice')).toBeTruthy();
    expect(buildPortal('open', 'lava').group.getObjectByName('zone-portal-lavafall')).toBeTruthy();
  });

  it('moves the edge, the sparks and the biome animations on update', () => {
    const portal = buildPortal('open', 'space');
    const asteroid = portal.group.getObjectByName('zone-portal-asteroid')!;
    const sparks = portal.group.getObjectByName('zone-portal-inflow') as THREE.Points;
    const asteroidBefore = asteroid.position.clone();
    const sparkBefore = sparks.geometry.attributes['position'].getY(0);

    portal.update(1.5, 0.016);

    expect(asteroid.position.equals(asteroidBefore)).toBe(false);
    expect(sparks.geometry.attributes['position'].getY(0)).not.toBe(sparkBefore);
    expect((portal.core.material as THREE.ShaderMaterial).uniforms['uTime'].value).toBe(1.5);
  });

  it('releases its geometries, materials and textures, name tag included, when disposed', () => {
    const portal = buildPortal('open', 'lava');
    const label = portalLabel('Volcán');
    portal.group.add(label);
    const parent = new Group();
    parent.add(portal.group);
    const owned = new Set<{ addEventListener: (type: 'dispose', fn: () => void) => void }>();
    portal.group.traverse(object => {
      const drawable = object as THREE.Mesh | THREE.Sprite;
      if (!drawable.geometry) return;
      if (!(drawable as THREE.Sprite).isSprite) owned.add(drawable.geometry);
      const material = drawable.material as THREE.Material & { map?: THREE.Texture | null };
      owned.add(material);
      if (material.map) owned.add(material.map);
    });
    const released = new Set<unknown>();
    for (const resource of owned)
      resource.addEventListener('dispose', () => released.add(resource));

    portal.dispose();

    expect(owned.size).toBeGreaterThan(8);
    expect(released.size).toBe(owned.size);
    expect(parent.children).not.toContain(portal.group);
  });

  it('floats a name tag over the portal', () => {
    const label = portalLabel('Bosque de práctica');

    expect(label.name).toBe('zone-portal-label');
    expect(label.scale.x).toBeGreaterThan(label.scale.y);
  });

  it.each([
    ['one word', 'electroencefalografistaAngularReactividadModerna'],
    ['two words', 'ArquitecturaModerna ReactividadAngular'],
    [
      'several words',
      'Reactividad en Angular con señales y arquitectura modular moderna para cursos',
    ],
    ['an 80-character word', 'W'.repeat(80)],
  ])('keeps the full long portal name within the canvas for %s', (_caseName, name) => {
    const measureText = (text: string, fontSize: number): number =>
      Array.from(text).reduce(
        (width, character) =>
          width + fontSize * (character === 'W' ? 0.9 : /[il .,]/.test(character) ? 0.3 : 0.58),
        0,
      );
    const layout = fitPortalLabelText(name, measureText);
    const renderedName = layout.lines.join(name.includes(' ') ? ' ' : '');

    expect(layout.lines.length).toBeGreaterThan(1);
    expect(renderedName).toBe(name);
    expect(layout.lines.every(line => measureText(line, layout.fontSize) <= 460)).toBe(true);
  });
});
