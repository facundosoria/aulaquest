import { describe, expect, it } from 'vitest';
import { PerspectiveCamera, Vector3 } from 'three';
import { PodiumPresentation } from '../../src/app/features/ranking/ui/ranking-podium-3d/podium-scene/presentation.ts';
import {
  CameraRig,
  CAMERA_FOV,
} from '../../src/app/features/ranking/ui/ranking-podium-3d/podium-scene/camera-rig.ts';

const steps = ['gold', 'silver', 'bronze'].map((tier, index) => ({
  tier,
  position: index + 1,
  label: `Alias ${index + 1}`,
}));
describe('podium presentation', () => {
  it('presents bronze, silver and gold, then returns to the complete podium within twenty-five seconds', () => {
    const movie = new PodiumPresentation();
    expect(movie.start(steps).tier).toBe('bronze');
    expect(movie.advance(6).tier).toBe('silver');
    expect(movie.advance(6).tier).toBe('gold');
    expect(movie.advance(9.1).tier).toBeNull();
    expect(movie.advance(4)).toBeNull();
  });
  it('skips empty places and never invents winners', () => {
    const movie = new PodiumPresentation();
    expect(
      movie.start(steps.map(step => ({ ...step, label: step.tier === 'gold' ? step.label : null })))
        .tier,
    ).toBe('gold');
    expect(movie.start([])).toBeNull();
    expect(movie.advance(3)).toBeNull();
  });
  it('can be stopped and replayed without a late timer restarting it', () => {
    const movie = new PodiumPresentation();
    movie.start(steps);
    movie.advance(4);
    movie.stop();
    expect(movie.advance(0.1)).toBeNull();
    expect(movie.start(steps).tier).toBe('bronze');
    expect(movie.advance(0).progress).toBe(0);
  });
  for (const aspect of [2, 0.45]) {
    it(`fits the character inside a ${aspect} aspect frame and returns to the overview`, () => {
      const camera = new PerspectiveCamera(CAMERA_FOV, aspect, 0.1, 400);
      const rig = new CameraRig(camera);
      const target = new Vector3(0, 3, 0.85);
      rig.present(target, 0.5, true);
      rig.update(1);
      camera.updateMatrixWorld(true);
      for (const point of [new Vector3(-0.65, 2, 0.85), new Vector3(0.65, 4, 0.85)]) {
        const projection = point.project(camera);
        expect(Math.abs(projection.x)).toBeLessThan(1);
        expect(Math.abs(projection.y)).toBeLessThan(0.9);
      }
      rig.reset();
      rig.update(1);
      expect(camera.position.distanceTo(new Vector3(3.7, 2.7, 0))).toBeCloseTo(
        rig.distance(aspect),
      );
    });
  }
});
