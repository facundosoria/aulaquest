import * as THREE from 'three';
import { describe, expect, it } from 'vitest';

import { InteractionMarker } from './interaction-marker';

describe('interaction marker replaces building symbols', () => {
  it('anchors above the visible geometry instead of an offset model origin', () => {
    const scene = new THREE.Scene();
    const building = new THREE.Group();
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(2, 2, 2));
    mesh.position.set(6, 1, -4);
    building.add(mesh);
    building.position.set(2, 3, 7);
    building.rotation.y = Math.PI / 2;
    scene.add(building);
    const marker = new InteractionMarker(scene);

    marker.setTarget(building);

    const center = mesh.getWorldPosition(new THREE.Vector3());
    expect(marker.group.position.x).toBeCloseTo(center.x);
    expect(marker.group.position.z).toBeCloseTo(center.z);
    expect(marker.group.position.y).toBeCloseTo(center.y + 1.45);
    building.position.add(new THREE.Vector3(1, 2, 3));
    marker.update(1, false);
    expect(marker.group.position.x).toBeCloseTo(center.x + 1);
    expect(marker.group.position.y).toBeCloseTo(center.y + 3.45);
    building.rotation.y = Math.PI / 4;
    building.scale.set(2, 1.5, 0.5);
    marker.update(2, false);
    mesh.getWorldPosition(center);
    expect(marker.group.position.x).toBeCloseTo(center.x);
    expect(marker.group.position.z).toBeCloseTo(center.z);
    expect(marker.group.position.y).toBeCloseTo(center.y + 1.95);
    marker.dispose();
    mesh.geometry.dispose();
  });

  it('smoothly shrinks the symbol before revealing the triangle and reverses on exit', () => {
    const scene = new THREE.Scene();
    const building = new THREE.Group();
    const symbol = new THREE.Group();
    symbol.scale.setScalar(0.5);
    const symbols = [symbol];
    scene.add(building, symbol);
    const marker = new InteractionMarker(scene);

    marker.setTarget(building, symbols, true);
    marker.update(0, true);
    expect(marker.group.visible).toBe(false);
    marker.update(0.06, true);
    expect(symbol.scale.x).toBeGreaterThan(0);
    expect(symbol.scale.x).toBeLessThan(0.5);
    expect(marker.group.visible).toBe(false);
    marker.setTarget(building, symbols, true);
    marker.update(0.18, true);
    expect(symbol.visible).toBe(false);
    expect(marker.group.visible).toBe(true);
    expect(marker.group.scale.x).toBeGreaterThan(0);
    expect(marker.group.scale.x).toBeLessThan(1);
    marker.update(0.3, true);
    expect(marker.group.scale.x).toBe(1);

    marker.setTarget(null, undefined, true);
    marker.update(0.34, true);
    expect(marker.group.visible).toBe(true);
    expect(marker.group.scale.x).toBeLessThan(1);
    expect(symbol.visible).toBe(false);
    marker.update(0.6, true);
    expect(marker.group.visible).toBe(false);
    expect(symbol.visible).toBe(true);
    expect(symbol.scale.x).toBe(0.5);
    marker.dispose();
  });

  it('finishes the outgoing transition before moving to another building', () => {
    const scene = new THREE.Scene();
    const first = new THREE.Group();
    const second = new THREE.Group();
    second.position.x = 10;
    scene.add(first, second);
    const marker = new InteractionMarker(scene);
    marker.setTarget(first);
    marker.update(0, true);

    marker.setTarget(second, undefined, true);
    marker.update(0.06, true);
    expect(marker.group.position.x).toBe(0);
    marker.update(0.3, true);
    marker.update(0.6, true);
    expect(marker.group.position.x).toBe(10);
    expect(marker.group.visible).toBe(true);
    marker.dispose();
  });

  it('completes pending transitions immediately when animation is disabled', () => {
    const scene = new THREE.Scene();
    const building = new THREE.Group();
    const symbol = new THREE.Group();
    scene.add(building, symbol);
    const marker = new InteractionMarker(scene);
    marker.setTarget(building, [symbol], true);

    marker.update(0, false);

    expect(marker.group.visible).toBe(true);
    expect(symbol.visible).toBe(false);
    marker.setTarget(null, undefined, true);
    marker.update(0.01, false);
    expect(marker.group.visible).toBe(false);
    expect(symbol.visible).toBe(true);
    marker.dispose();
  });

  it('reverses an interrupted exit without restarting or losing the original symbol scale', () => {
    const scene = new THREE.Scene();
    const building = new THREE.Group();
    const symbol = new THREE.Group();
    symbol.scale.set(2, 0.5, 3);
    const symbols = [symbol];
    scene.add(building, symbol);
    const marker = new InteractionMarker(scene);
    marker.setTarget(building, symbols, true);
    marker.update(0, true);
    marker.update(0.18, true);
    marker.setTarget(null, undefined, true);
    marker.update(0.2, true);
    const exitingScale = marker.group.scale.x;

    marker.setTarget(building, symbols, true);
    marker.update(0.26, true);

    expect(marker.group.scale.x).toBeGreaterThan(exitingScale);
    marker.update(0.32, true);
    expect(marker.group.scale.x).toBe(1);
    marker.dispose();
    expect(symbol.scale.toArray()).toEqual([2, 0.5, 3]);
    expect(symbol.visible).toBe(true);
  });

  it('does not change shared symbol materials or other instances during an exchange', () => {
    const scene = new THREE.Scene();
    const building = new THREE.Group();
    const material = new THREE.MeshBasicMaterial({ opacity: 0.7 });
    const geometry = new THREE.BoxGeometry();
    const symbol = new THREE.Mesh(geometry, material);
    const other = new THREE.Mesh(geometry, material);
    scene.add(building, symbol, other);
    const marker = new InteractionMarker(scene);
    marker.setTarget(building, [symbol], true);
    marker.update(0, true);
    marker.update(0.06, true);

    expect(symbol.scale.x).toBeLessThan(1);
    expect(material.opacity).toBe(0.7);
    expect(material.transparent).toBe(false);
    expect(other.visible).toBe(true);
    expect(other.scale.toArray()).toEqual([1, 1, 1]);
    marker.dispose();
    geometry.dispose();
    material.dispose();
  });

  it('does not show a triangle for a target hidden by an ancestor', () => {
    const scene = new THREE.Scene();
    const parent = new THREE.Group();
    const building = new THREE.Group();
    parent.add(building);
    parent.visible = false;
    scene.add(parent);
    const marker = new InteractionMarker(scene);

    marker.setTarget(building);

    expect(marker.group.visible).toBe(false);
    parent.visible = true;
    marker.update(1, false);
    expect(marker.group.visible).toBe(true);
    expect(marker.group.position.toArray().every(Number.isFinite)).toBe(true);
    marker.dispose();
  });

  it('hides the selected building symbol and restores it when selection clears', () => {
    const scene = new THREE.Scene();
    const building = new THREE.Group();
    const symbol = new THREE.Group();
    scene.add(building, symbol);
    const marker = new InteractionMarker(scene);

    marker.setTarget(building, [symbol]);

    expect(marker.group.visible).toBe(true);
    expect(symbol.visible).toBe(false);
    marker.setTarget(null);
    expect(marker.group.visible).toBe(false);
    expect(symbol.visible).toBe(true);
    marker.dispose();
  });

  it('restores the previous symbol when switching buildings and on disposal', () => {
    const scene = new THREE.Scene();
    const first = new THREE.Group();
    const second = new THREE.Group();
    const firstSymbol = new THREE.Group();
    const secondSymbol = new THREE.Group();
    scene.add(first, second, firstSymbol, secondSymbol);
    const marker = new InteractionMarker(scene);

    marker.setTarget(first, [firstSymbol]);
    marker.setTarget(second, [secondSymbol]);

    expect(firstSymbol.visible).toBe(true);
    expect(secondSymbol.visible).toBe(false);
    marker.dispose();
    expect(secondSymbol.visible).toBe(true);
  });

  it('keeps symbols that were already hidden hidden after deselection', () => {
    const scene = new THREE.Scene();
    const building = new THREE.Group();
    const symbol = new THREE.Group();
    symbol.visible = false;
    scene.add(building, symbol);
    const marker = new InteractionMarker(scene);

    marker.setTarget(building, [symbol]);
    marker.setTarget(null);

    expect(symbol.visible).toBe(false);
    marker.dispose();
  });
});
