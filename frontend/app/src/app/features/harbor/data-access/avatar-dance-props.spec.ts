import { type BufferGeometry, Group, Mesh, Object3D } from 'three';
import { describe, expect, it } from 'vitest';

import { AvatarDanceProp, findHandSlot } from './avatar-dance-prop';
import { AVATAR_DANCE_PROPS, dancePropFor, dancePropForClip } from './avatar-dance-props';
import { AVATAR_DANCES } from './avatar-dances';

function rig(): { root: Group; right: Object3D; left: Object3D; sword: Object3D } {
  const root = new Group();
  const right = new Object3D();
  right.name = 'handslotr';
  const left = new Object3D();
  left.name = 'handslotl';
  const sword = new Object3D();
  right.add(sword);
  root.add(right, left);
  return { root, right, left, sword };
}

describe('dance props catalog', () => {
  it('only names dances of the catalog', () => {
    const ids = new Set<string>(AVATAR_DANCES.map(dance => dance.id));
    for (const id of Object.keys(AVATAR_DANCE_PROPS)) expect(ids.has(id)).toBe(true);
  });

  it('gives the guitar to the guitar dance and the ball to the goalkeeper', () => {
    expect(dancePropFor('guitar')).toBe('guitar');
    expect(dancePropFor('goalkeeper-kick')).toBe('ball');
    expect(dancePropFor('thriller')).toBeNull();
  });

  it('finds the object from the name of the baked clip', () => {
    expect(dancePropForClip('emote-guitar')).toBe('guitar');
    expect(dancePropForClip('winner-samba')).toBe('maracas');
    expect(dancePropForClip('silver-thriller')).toBeNull();
    expect(dancePropForClip('unknown')).toBeNull();
  });
});

describe('dance prop in the hands', () => {
  it('finds the hand slots of the rig', () => {
    const { root, right, left } = rig();
    expect(findHandSlot(root, 'r')).toBe(right);
    expect(findHandSlot(root, 'l')).toBe(left);
    expect(findHandSlot(new Group(), 'r')).toBeNull();
  });

  it('puts the object in the hand, hides what the hand held, and gives it back', () => {
    const { right, root, sword } = rig();
    const prop = new AvatarDanceProp(root, 'ball');
    expect(prop.attached).toBe(true);
    expect(right.getObjectByName('emote-prop-ball')).toBeDefined();
    expect(sword.visible).toBe(false);
    prop.dispose();
    expect(right.getObjectByName('emote-prop-ball')).toBeUndefined();
    expect(sword.visible).toBe(true);
  });

  it('puts one maraca in each hand', () => {
    const { right, left, root } = rig();
    const prop = new AvatarDanceProp(root, 'maracas');
    expect(right.getObjectByName('emote-prop-maracas')).toBeDefined();
    expect(left.getObjectByName('emote-prop-maracas')).toBeDefined();
    prop.dispose();
  });

  it('frees the geometry and materials it built', () => {
    const { root, left } = rig();
    const prop = new AvatarDanceProp(root, 'guitar');
    const parts: BufferGeometry[] = [];
    left.traverse(node => {
      if (node instanceof Mesh) parts.push((node as Mesh<BufferGeometry>).geometry);
    });
    expect(parts.length).toBeGreaterThan(0);
    let freed = 0;
    for (const part of parts) part.addEventListener('dispose', () => freed++);
    prop.dispose();
    expect(freed).toBe(parts.length);
  });

  it('builds every kind without a hand to hold it', () => {
    for (const kind of new Set(Object.values(AVATAR_DANCE_PROPS))) {
      expect(new AvatarDanceProp(new Group(), kind).attached).toBe(false);
    }
  });
});
