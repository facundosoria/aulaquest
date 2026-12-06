import { AnimationClip, AnimationMixer, Bone, Group, NumberKeyframeTrack, Object3D } from 'three';
import { describe, expect, it } from 'vitest';

import { AvatarDancePlayback } from './avatar-dance-playback';
import { sanitizeModularConfig } from './avatar-config';

function rig(): { playback: AvatarDancePlayback; chest: Bone } {
  const root = new Group();
  const chest = new Bone();
  chest.name = 'chest';
  root.add(chest);
  const mixer = new AnimationMixer(root);
  const idle = mixer.clipAction(clip('idle', 0.2));
  idle.play();
  mixer.update(0);
  return { playback: new AvatarDancePlayback(mixer, idle), chest };
}

function clip(name: string, angle: number, duration = 2): AnimationClip {
  return new AnimationClip(name, duration, [
    new NumberKeyframeTrack('chest.rotation[z]', [0, duration], [angle, angle]),
  ]);
}

describe('personal celebrations', () => {
  it('accepts known saved ids and migrates missing or unknown ids safely', () => {
    expect(sanitizeModularConfig({ danceId: 'thriller' }).danceId).toBe('thriller');
    expect(sanitizeModularConfig(null).danceId).toBe('thriller');
    expect(sanitizeModularConfig({ danceId: 'six-seven' }).danceId).toBe('thriller');
    expect(sanitizeModularConfig({ danceId: 'twerk' }).danceId).toBe('thriller');
    expect(sanitizeModularConfig({ danceId: '../../unknown' }).danceId).toBe('thriller');
  });

  it('switches dances on the same avatar and returns to its own settled pose', () => {
    const { playback, chest } = rig();
    playback.play(clip('samba', 0.8));
    playback.update(0.4);
    expect(chest.rotation.z).toBeCloseTo(0.8);
    playback.play(clip('thriller', -0.5));
    playback.update(0.4);
    expect(chest.rotation.z).toBeCloseTo(-0.5);
    playback.update(2.5);
    expect(playback.playing).toBe(false);
    expect(chest.rotation.z).toBeCloseTo(0.2);
  });

  it('stops a running celebration when reduced motion applies', () => {
    const { playback, chest } = rig();
    playback.play(clip('samba', 0.8));
    playback.update(0.5);
    playback.update(0.5, false);
    expect(playback.playing).toBe(false);
    expect(chest.rotation.z).toBeCloseTo(0.2);
  });

  it('keeps a selected preview moving until it is stopped', () => {
    const { playback, chest } = rig();
    playback.play(clip('preview', 0.8, 1), true);
    playback.update(2.5);
    expect(playback.playing).toBe(true);
    expect(chest.rotation.z).toBeCloseTo(0.8);
    playback.stop(true);
    expect(playback.playing).toBe(false);
  });

  it('keeps the last movement of an emote before blending back to its pose', () => {
    const { playback, chest } = rig();
    playback.play(clip('kick', 0.8, 1));
    playback.update(0.8);
    expect(playback.playing).toBe(true);
    expect(chest.rotation.z).toBeCloseTo(0.8);
    playback.update(0.2);
    expect(playback.playing).toBe(false);
    expect(chest.rotation.z).toBeCloseTo(0.8);
    playback.update(0.5);
    expect(chest.rotation.z).toBeCloseTo(0.2);
  });

  it('plays a gesture shorter than the normal return transition', () => {
    const { playback, chest } = rig();
    playback.play(clip('short-gesture', 0.8, 0.3));
    playback.update(0.2);
    expect(playback.playing).toBe(true);
    expect(chest.rotation.z).toBeGreaterThan(0.5);
    playback.update(0.6);
    expect(playback.playing).toBe(false);
    expect(chest.rotation.z).toBeCloseTo(0.2);
  });
});

describe('dance props on the shared playback', () => {
  function handRig(): { playback: AvatarDancePlayback; hand: Object3D } {
    const root = new Group();
    const hand = new Object3D();
    hand.name = 'handslotr';
    root.add(hand);
    const mixer = new AnimationMixer(root);
    return { playback: new AvatarDancePlayback(mixer, null), hand };
  }

  it('holds the ball for the goalkeeper kick and lets it go when the dance ends', () => {
    const { playback, hand } = handRig();
    playback.play(new AnimationClip('emote-goalkeeper-kick', 1, []));
    expect(hand.getObjectByName('emote-prop-ball')).toBeDefined();
    playback.update(1.2);
    expect(hand.getObjectByName('emote-prop-ball')).toBeUndefined();
  });

  it('drops the object when the dance is cut short or changes', () => {
    const { playback, hand } = handRig();
    playback.play(new AnimationClip('emote-fishing', 2, []));
    expect(hand.getObjectByName('emote-prop-fishing-rod')).toBeDefined();
    playback.play(new AnimationClip('silver-thriller', 2, []));
    expect(hand.children).toHaveLength(0);
    playback.play(new AnimationClip('emote-fishing', 2, []));
    playback.stop(true);
    expect(hand.children).toHaveLength(0);
  });
});
