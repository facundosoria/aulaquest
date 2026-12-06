import fs from 'node:fs';
import { AnimationClip, PropertyBinding } from 'three';
import { describe, expect, it } from 'vitest';
import { AVATAR_DANCES } from '../../src/app/features/harbor/data-access/avatar-dances.ts';

const assets = 'src/assets/ranking/animations';
const target = fs.readFileSync('src/assets/harbor/world/characters/Knight.glb');
const rig = JSON.parse(target.toString('utf8', 20, 20 + target.readUInt32LE(12)));
const bones = new Set(
  rig.skins[0].joints.map(index => PropertyBinding.sanitizeNodeName(rig.nodes[index].name)),
);

describe('downloaded emote assets', () => {
  it('provides every catalog animation from a distinct source', () => {
    const sources = AVATAR_DANCES.map(
      emote => JSON.parse(fs.readFileSync(`${assets}/${emote.asset}.source.json`, 'utf8')).source,
    );
    expect(new Set(sources).size).toBe(AVATAR_DANCES.length);
    expect(sources).toContain('Flip Kick.fbx');
  });

  for (const emote of AVATAR_DANCES) {
    it(`${emote.id} loads a valid finite clip bound to the avatar rig`, () => {
      const [json] = JSON.parse(fs.readFileSync(`${assets}/${emote.asset}.json`, 'utf8'));
      const clip = AnimationClip.parse(json);
      expect(clip.validate()).toBe(true);
      expect(clip.duration).toBeGreaterThan(0);
      expect(clip.duration).toBeLessThan(60);
      expect(clip.tracks.length).toBeGreaterThanOrEqual(20);
      for (const track of clip.tracks) {
        expect(bones.has(track.name.split('.')[0])).toBe(true);
        expect([...track.values].every(Number.isFinite)).toBe(true);
        if (track.name.endsWith('.quaternion')) {
          for (let offset = 0; offset < track.values.length; offset += 4) {
            expect(Math.hypot(...track.values.slice(offset, offset + 4))).toBeCloseTo(1, 4);
          }
        }
        if (track.name === 'hips.position') {
          const x = track.values[0],
            z = track.values[2];
          for (let offset = 0; offset < track.values.length; offset += 3) {
            expect(track.values[offset]).toBe(x);
            expect(track.values[offset + 2]).toBe(z);
          }
        }
      }
    });
  }
});
