import { ComponentFixture, TestBed } from '@angular/core/testing';
import * as THREE from 'three';
import { describe, expect, it } from 'vitest';
import { Icon3dComponent } from './icon-3d.component';
import { ARCADE_PLAY_SECONDS, arcadeMoment } from './icon-3d-arcade';
import { buildIconObject, buildPlaceIconObject } from './icon-3d-geometries';
import type { IconKey } from '../../data-access/roadmap/roadmap.models';

describe('arcade stage timing (WCAG 2.2.2)', () => {
  it('plays for less than five seconds and then rests', () => {
    expect(ARCADE_PLAY_SECONDS).toBeLessThan(5);
    expect(arcadeMoment(0)).toBe(0);
    expect(arcadeMoment(1.5)).toBe(1.5);
    expect(arcadeMoment(ARCADE_PLAY_SECONDS)).toBeNull();
    expect(arcadeMoment(60)).toBeNull();
  });
});

const ICON_KEYS: IconKey[] = [
  'generic_star',
  'generic_gem',
  'generic_sword',
  'generic_book',
  'generic_lightning',
  'generic_medal',
  'generic_key',
  'generic_skull',
];

describe('buildIconObject (HU-43, T-43.3)', () => {
  it('builds a 3D object for every catalog icon without throwing', () => {
    for (const key of ICON_KEYS) {
      expect(buildIconObject(key)).toBeTruthy();
    }
  });

  it('builds the heart of the recovery node, which is not part of the catalog', () => {
    const heart = buildIconObject('recovery-heart');
    let meshes = 0;
    heart.traverse(node => {
      if (node instanceof THREE.Mesh) meshes++;
    });

    // A ruby slab and its shine, cut like the star of the arcade set.
    expect(meshes).toBe(2);
    expect(ICON_KEYS as readonly string[]).not.toContain('recovery-heart');
  });
});

describe('buildPlaceIconObject (market and library of the world)', () => {
  it('builds a real 3D icon, made of meshes, for every place', () => {
    for (const place of ['market', 'library'] as const) {
      const icon = buildPlaceIconObject(place);
      let meshes = 0;
      icon.traverse(node => {
        if (node instanceof THREE.Mesh) meshes++;
      });
      expect(meshes).toBeGreaterThan(2);
    }
  });

  it('returns a fresh instance every call', () => {
    expect(buildPlaceIconObject('market')).not.toBe(buildPlaceIconObject('market'));
  });
});

describe('Icon3dComponent', () => {
  it('creates and destroys without throwing, even where WebGL is unavailable (jsdom)', () => {
    TestBed.configureTestingModule({ imports: [Icon3dComponent] });
    const fixture: ComponentFixture<Icon3dComponent> = TestBed.createComponent(Icon3dComponent);
    fixture.componentRef.setInput('iconKey', 'generic_sword');

    expect(() => fixture.detectChanges()).not.toThrow();
    expect(() => fixture.destroy()).not.toThrow();
  });
});
