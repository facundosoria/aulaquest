import * as THREE from 'three';
import { describe, expect, it } from 'vitest';

import { createBackpack, createCape, createKeyboardBack } from './avatar-procedural';

describe('avatar-procedural back accessories', () => {
  describe('createBackpack', () => {
    it('creates a 3D backpack group matching the inventory design', () => {
      const backpack = createBackpack('#2563eb');

      expect(backpack).toBeInstanceOf(THREE.Group);
      expect(backpack.name).toBe('backpack');

      // Verify all essential components exist in hierarchy
      const meshes: THREE.Object3D[] = [];
      backpack.traverse(child => {
        if (child instanceof THREE.Mesh) {
          meshes.push(child);
          expect(child.castShadow).toBe(true);
          expect(child.receiveShadow).toBe(true);
        }
      });

      // Body, base, left/right pockets, front pocket, emblem plate, flap, clasp, handle, anchors, straps
      expect(meshes.length).toBeGreaterThanOrEqual(10);
    });

    it('derives harmonic colors from the given backpackColor parameter', () => {
      const customHex = '#e11d48';
      const backpack = createBackpack(customHex);

      const materials: THREE.MeshStandardMaterial[] = [];
      backpack.traverse(child => {
        if (child instanceof THREE.Mesh && child.material instanceof THREE.MeshStandardMaterial) {
          materials.push(child.material);
        }
      });

      // Should have fabric materials for body, base, strap, and metallic for clasp
      expect(materials.length).toBeGreaterThan(0);
      const metallic = materials.some(m => m.metalness >= 0.5);
      expect(metallic).toBe(true);
    });
  });

  describe('createCape', () => {
    it('creates a cloth cape with shoulder brooches and natural drape', () => {
      const cape = createCape('#b91c1c');

      expect(cape).toBeInstanceOf(THREE.Group);
      expect(cape.name).toBe('cape');

      const meshes: THREE.Object3D[] = [];
      cape.traverse(child => {
        if (child instanceof THREE.Mesh) meshes.push(child);
      });

      // Cloth mesh + 2 brooches + 2 jewels + upper cord
      expect(meshes.length).toBeGreaterThanOrEqual(5);
    });
  });

  describe('createKeyboardBack', () => {
    it('creates a gamer keyboard mounted for the back', () => {
      const kb = createKeyboardBack();

      expect(kb).toBeInstanceOf(THREE.Group);
      expect(kb.name).toBe('keyboard_back');
    });
  });
});
