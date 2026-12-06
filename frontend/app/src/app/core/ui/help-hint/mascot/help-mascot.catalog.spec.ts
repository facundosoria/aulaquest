import { PET_GLB } from '../../../../features/harbor/data-access/pet-catalog';
import { STUDENT_PET_IDS } from '../../../roadmap/student-pet.contract';
import { drawablePets, petSpec } from './help-mascot.catalog';

describe('help mascot catalog', () => {
  it('has the 20 closed-catalog pets (18 Harbor GLBs + chicken + procedural owl)', () => {
    expect(drawablePets().length).toBe(20);
  });

  it('can draw every pet in the shared Roadmap contract, and no extra pet', () => {
    expect([...drawablePets()].sort()).toEqual(STUDENT_PET_IDS.map(id => id.toLowerCase()).sort());
  });

  it('points every GLB/glTF model to the Harbor assets folder and sets owl url to null', () => {
    for (const kind of drawablePets()) {
      const spec = petSpec(kind)!;
      if (kind === 'owl') {
        expect(spec.url).toBeNull();
      } else {
        expect(spec.url).toMatch(/^assets\/harbor\/(mascotas|cosmetics)\//);
      }
    }
  });

  it('knows which pets fly and which stand', () => {
    const flying = ['ovni', 'drone', 'ghost', 'demon', 'bat', 'alpaking', 'dragon', 'owl'];
    for (const kind of drawablePets()) {
      expect(petSpec(kind)!.type).toBe(flying.includes(kind) ? 'fly' : 'ground');
    }
  });

  it('resolves color variants A and B for chicken and robot', () => {
    expect(petSpec('chicken')?.url).toBe('assets/harbor/cosmetics/mixed/chicken_plushie_A.gltf');
    expect(petSpec('chicken', 'A')?.url).toBe(
      'assets/harbor/cosmetics/mixed/chicken_plushie_A.gltf',
    );
    expect(petSpec('chicken', 'B')?.url).toBe(
      'assets/harbor/cosmetics/mixed/chicken_plushie_B.gltf',
    );
    expect(petSpec('chicken', 'B')?.variant).toBe('B');

    expect(petSpec('robot')?.variant).toBe('A');
    expect(petSpec('robot', 'A')?.variant).toBe('A');
    expect(petSpec('robot', 'B')?.variant).toBe('B');
  });

  it('does not take the names of Object.prototype for pets', () => {
    for (const name of ['constructor', 'toString', 'valueOf', 'hasOwnProperty', '__proto__']) {
      expect(petSpec(name)).toBeNull();
    }
  });

  describe('against the Harbor catalog', () => {
    const harbor = Object.entries(PET_GLB);

    it('has every pet of Harbor', () => {
      expect(harbor.map(([kind]) => kind).filter(kind => petSpec(kind) === null)).toEqual([]);
    });

    it('points each Harbor GLB pet to the same model file', () => {
      const different = harbor
        .filter(([kind, glb]) => !petSpec(kind)?.url?.endsWith('/' + glb.file))
        .map(([kind]) => kind);
      expect(different).toEqual([]);
    });

    it('moves each pet the same way (flying or on the ground)', () => {
      const different = harbor
        .filter(([kind, glb]) => petSpec(kind)?.type !== (glb.type === 'flying' ? 'fly' : 'ground'))
        .map(([kind]) => kind);
      expect(different).toEqual([]);
    });

    it('has only owl and chicken in addition to PET_GLB', () => {
      expect(
        drawablePets()
          .filter(kind => !Object.hasOwn(PET_GLB, kind))
          .sort(),
      ).toEqual(['chicken', 'owl']);
    });
  });

  it('draws nothing (and does not fail) for legacy or unknown pets', () => {
    expect(petSpec('dog')).toBeNull();
    expect(petSpec('frog')).toBeNull();
    expect(petSpec('dragonfly')).toBeNull();
    expect(petSpec('salamander')).toBeNull();
    expect(petSpec('none')).toBeNull();
    expect(petSpec('')).toBeNull();
  });
});
