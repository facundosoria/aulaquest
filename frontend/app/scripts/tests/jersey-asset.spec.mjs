import fs from 'node:fs';
import { describe, expect, it } from 'vitest';
import { TORSO_OPTIONS } from '../../src/app/features/harbor/data-access/avatar-options.ts';

const dir = 'src/assets/harbor/character-v2/characters/gltf/';

/** The JSON part of a binary glTF. */
function readGlb(name) {
  const bytes = fs.readFileSync(dir + name + '.glb');
  const length = bytes.readUInt32LE(12);
  return { json: JSON.parse(bytes.toString('utf8', 20, 20 + length)), size: bytes.length };
}

describe.each([
  ['Belgrano', []],
  ['Independiente', []],
  ['River', []],
  ['MercadoLibre', []],
])('Jersey_%s torso', (team, marks) => {
  const jersey = readGlb('Jersey_' + team);
  const knight = readGlb('Knight');
  // The loader of the app drops the dots of the names (`upperarm.l` is `upperarml`): compare as it does.
  const clean = name => name.replace(/\s/g, '_').replace(/[[\].:/]/g, '');
  const names = glb => new Set(glb.json.nodes.map(node => clean(node.name)));

  it('is offered with the torsos of the classes, under the name of its file', () => {
    expect(TORSO_OPTIONS.map(option => option.value)).toContain('Jersey_' + team);
  });

  it('has the three meshes a torso is made of: the shirt and the skin of the arms', () => {
    const meshes = jersey.json.nodes.filter(node => node.mesh !== undefined).map(node => node.name);
    expect(meshes).toContain(`Jersey_${team}_Body`);
    expect(meshes).toContain(`Jersey_${team}_Trim`);
    expect(meshes).toContain(`Jersey_${team}_ArmSkin`);
  });

  it('keeps the names the avatar looks for, and none of a hood, a helmet or a cape', () => {
    const nodes = names(jersey);
    expect(nodes.has('Rig_Medium')).toBe(true);
    for (const name of nodes) expect(name).not.toMatch(/Hood|Helmet|Visor|Cape|Cloak|Mask|Hat/);
  });

  it('is skinned to bones that every class has, so it follows every animation', () => {
    const classBones = names(knight);
    const used = jersey.json.skins.flatMap(skin =>
      skin.joints.map(i => clean(jersey.json.nodes[i].name)),
    );
    expect(used.length).toBeGreaterThan(0);
    for (const bone of used) expect(classBones.has(bone)).toBe(true);
  });

  it('carries no marks of others: no crest, maker or sponsor', () => {
    expect(jersey.json.images.map(image => image.mimeType)).toEqual(marks.map(() => 'image/png'));
    const stamped = jersey.json.materials.filter(m => m.pbrMetallicRoughness?.baseColorTexture);
    expect(stamped.map(m => m.name).sort()).toEqual(marks.map(mark => 'Jersey_Logo_' + mark));
    for (const material of stamped) expect(material.alphaMode).toBe('BLEND');
  });

  it('paints the cloth with colours per area and stays light enough to load on demand', () => {
    const cloth = jersey.json.meshes.find(
      mesh => mesh.primitives[0].attributes.COLOR_0 !== undefined,
    );
    expect(cloth).toBeDefined();
    expect(jersey.size).toBeLessThan(2 * 1024 * 1024);
  });
});

describe('Jersey_River torso', () => {
  it('has its sash as a mesh of its own', () => {
    const meshes = readGlb('Jersey_River').json.nodes.map(node => node.name);
    expect(meshes).toContain('Jersey_River_Sash');
  });
});
