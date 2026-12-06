import * as THREE from 'three';
import { describe, expect, it, vi } from 'vitest';
import { RewardChest } from './reward-chest';

function chest(): { model: THREE.Group; hinge: THREE.Group; runtime: RewardChest } {
  const model = new THREE.Group();
  const hinge = new THREE.Group();
  hinge.name = 'Lid_Hinge';
  model.add(hinge);
  const clip = new THREE.AnimationClip('Open_Chest', 2, [
    new THREE.NumberKeyframeTrack('Lid_Hinge.rotation[x]', [0, 2], [Math.PI / 2, 0]),
  ]);
  return { model, hinge, runtime: new RewardChest(model, [clip]) };
}
describe('RewardChest animation', () => {
  it('stays closed before winning, opens once, and closes for the next round', () => {
    const { hinge, runtime } = chest();
    runtime.update(1);
    expect(hinge.rotation.x).toBeCloseTo(Math.PI / 2);
    runtime.reveal(false);
    runtime.update(1);
    expect(hinge.rotation.x).toBeCloseTo(Math.PI / 4);
    runtime.update(3);
    expect(hinge.rotation.x).toBeCloseTo(0);
    runtime.reset();
    runtime.update(1);
    expect(hinge.rotation.x).toBeCloseTo(Math.PI / 2);
  });
  it('shows the completed opening immediately for reduced motion', () => {
    const { hinge, runtime } = chest();
    runtime.reveal(true);
    expect(hinge.rotation.x).toBeCloseTo(0);
  });
  it('releases animation ownership without disposing shared asset geometry', () => {
    const { model, runtime } = chest();
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(), new THREE.MeshBasicMaterial());
    model.add(mesh);
    const dispose = vi.spyOn(mesh.geometry, 'dispose');
    new THREE.Scene().add(model);
    runtime.dispose();
    expect(model.parent).toBeNull();
    expect(dispose).not.toHaveBeenCalled();
    mesh.geometry.dispose();
    mesh.material.dispose();
  });
});
