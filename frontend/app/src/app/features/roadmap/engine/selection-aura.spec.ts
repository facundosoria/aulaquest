import * as THREE from 'three';
import { describe, expect, it } from 'vitest';
import { addSelectionAura, animateSelectionAura } from './selection-aura';

describe('selection aura', () => {
  it('wraps the coast in a larger continuous aura without individual spikes', () => {
    const group = new THREE.Group();
    addSelectionAura(group, 5);
    expect(group.children.every(child => child.name === 'selection-aura-shell')).toBe(true);
    expect(group.children).toHaveLength(2);
    const inner = group.children[0] as THREE.Mesh<THREE.BufferGeometry, THREE.ShaderMaterial>;
    inner.geometry.computeBoundingBox();
    expect(inner.geometry.boundingBox!.max.y).toBeGreaterThan(3.5);
    expect(inner.geometry.boundingBox!.max.y).toBeLessThan(4.2);
    expect(inner.material.uniforms['uOpacity'].value).toBeGreaterThan(0.7);
  });

  it('retains the continuous envelope and freezes its motion with reduced motion', () => {
    const group = new THREE.Group();
    addSelectionAura(group, 5);
    animateSelectionAura(group, 2, true);
    for (const child of group.children) {
      const shell = child as THREE.Mesh<THREE.BufferGeometry, THREE.ShaderMaterial>;
      expect(shell.visible).toBe(true);
      expect(shell.material.uniforms['uMotion'].value).toBe(0);
      expect(shell.material.uniforms['uTime'].value).toBe(0);
    }
    animateSelectionAura(group, 3, false);
    for (const child of group.children) {
      const shell = child as THREE.Mesh<THREE.BufferGeometry, THREE.ShaderMaterial>;
      expect(shell.material.uniforms['uMotion'].value).toBe(1);
      expect(shell.material.uniforms['uTime'].value).toBe(3);
    }
  });
});
