import * as THREE from 'three';
import { describe, expect, it } from 'vitest';
import { AvatarModularService } from './avatar-modular.service';
import { sanitizeModularConfig, type AvatarModularConfig } from './avatar-config';

interface PetPreviewApi {
  buildPetPreview(config: AvatarModularConfig): {
    group: THREE.Group;
    tick(time: number, delta: number): void;
    detach(): void;
  };
}

describe('standalone avatar pet preview', () => {
  // The pet assembler needs neither HTTP nor a character rig for procedural/empty pets.
  const service = (): PetPreviewApi =>
    Object.create(AvatarModularService.prototype) as PetPreviewApi;

  it('uses the equipped pet and centers it without loading a character body', () => {
    const preview = service().buildPetPreview({ ...sanitizeModularConfig(null), pet: 'owl' });
    expect(preview.group.children).toHaveLength(1);
    const pet = preview.group.children[0];
    expect(pet.name).toBe('pet_owl');
    preview.tick(2, 0.016);
    expect(pet.position.length()).toBe(0);
    expect(new THREE.Box3().setFromObject(preview.group).isEmpty()).toBe(false);
    preview.detach();
    expect(preview.group.children).toHaveLength(0);
  });

  it('does not substitute a different pet when none is equipped', () => {
    const preview = service().buildPetPreview({ ...sanitizeModularConfig(null), pet: 'none' });
    expect(preview.group.children).toHaveLength(0);
    preview.tick(0, 0);
    preview.detach();
  });
});
