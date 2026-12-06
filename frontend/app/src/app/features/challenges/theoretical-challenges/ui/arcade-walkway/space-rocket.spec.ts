import { describe, expect, it } from 'vitest';
import {
  rocketFrameAt,
  rocketGeometry,
  rocketNozzle,
  rocketPose,
  rocketTrail,
} from './space-rocket';

describe('Space rocket finale geometry', () => {
  const geometry = rocketGeometry(1280, 720, 17.5, 1040, 216);
  it('balances the crew against the pet without letting the rocket dominate the scene', () => {
    for (const height of [288, 360, 720]) {
      const petSize = height * 0.3;
      const g = rocketGeometry(1280, height, 17.5, 1040, petSize);
      const astronautHeight = 97 * g.scale;
      const rocketHeight = 288 * g.scale;
      expect(astronautHeight).toBeGreaterThanOrEqual(petSize * 0.5);
      expect(astronautHeight).toBeLessThanOrEqual(petSize * 0.7);
      expect(rocketHeight).toBeLessThanOrEqual(height * 0.56);
      expect(rocketHeight).toBeGreaterThanOrEqual(astronautHeight * 2.9);
    }
  });

  it('keeps the rocket on the existing floor and uses a fixed pivot through liftoff', () => {
    const idle = rocketPose(0, geometry);
    const start = rocketPose(2620, geometry);
    expect(start).toEqual(idle);
    expect(idle.y).toBeCloseTo(126 * geometry.scale);
    expect(rocketPose(3000, geometry).x).toBe(start.x);
    expect(rocketPose(3000, geometry).y).toBeGreaterThan(start.y);
  });
  it('follows a C arc with continuous position and speed into a rightward exit', () => {
    expect(rocketPose(3700, geometry).angle).toBeCloseTo(45);
    for (const time of [3250, 4150]) {
      const before = rocketPose(time - 0.01, geometry);
      const at = rocketPose(time, geometry);
      const after = rocketPose(time + 0.01, geometry);
      expect((at.x - before.x) / 0.01).toBeCloseTo((after.x - at.x) / 0.01, 3);
      expect((at.y - before.y) / 0.01).toBeCloseTo((after.y - at.y) / 0.01, 3);
    }
    const end = rocketPose(5070, geometry);
    expect(end.angle).toBe(90);
    expect(end.y).toBe(rocketPose(4150, geometry).y);
    expect(end.x - 240 * geometry.scale).toBeGreaterThan(1280 - 1040);
  });
  it('keeps the nozzle attached when the rocket rotates', () => {
    const vertical = rocketPose(3000, geometry);
    const right = rocketPose(4500, geometry);
    expect(rocketNozzle(vertical, geometry.scale).x).toBe(vertical.x);
    expect(rocketNozzle(vertical, geometry.scale).y).toBeLessThan(vertical.y);
    expect(rocketNozzle(right, geometry.scale).x).toBeLessThan(right.x);
    expect(rocketNozzle(right, geometry.scale).y).toBeCloseTo(right.y);
  });
  it('leaves trail particles at their birth positions while the ship keeps moving', () => {
    const first = rocketTrail(3000, geometry).find(particle => particle.born === 2940);
    const later = rocketTrail(3100, geometry).find(particle => particle.born === 2940);
    expect(first).toBeDefined();
    expect(later).toBeDefined();
    expect(later?.x).toBe(first?.x);
    expect(later?.y).toBe(first?.y);
    expect(later?.opacity).toBeLessThan(first?.opacity ?? 0);
    expect(rocketTrail(3450, geometry).some(particle => particle.born === 2940)).toBe(false);
  });
  it('keeps the entrance open until the pet is inside and closes before ignition', () => {
    expect(rocketFrameAt(1600)).toBe('rocket/rocket_door_open.png');
    expect(rocketFrameAt(1900)).toBe('rocket/rocket_idle.png');
    expect(rocketFrameAt(2000)).toBe('rocket/rocket_armed.png');
    expect(rocketFrameAt(2620)).toBe('rocket/rocket_flight.png');
  });
  it('fits the enlarged rocket and its arc in different scene heights', () => {
    for (const height of [288, 360, 720]) {
      const g = rocketGeometry(960, height, 17.5, 720, height * 0.3);
      const at = rocketPose(4150, g);
      expect(height * 0.825 - at.y - 162 * g.scale).toBeGreaterThanOrEqual(31.9);
    }
  });
});
