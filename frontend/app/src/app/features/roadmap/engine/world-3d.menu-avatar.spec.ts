import { TestBed } from '@angular/core/testing';
import * as THREE from 'three';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { LoggerService } from '../../../core/logger/logger.service';
import { sanitizeModularConfig } from '../../harbor/data-access/avatar-config';
import { AssetCacheService } from './asset-cache.service';
import { provideWorldAudioTesting } from './world-audio.testing';
import { AvatarModularService, type AvatarBuild } from './avatar-modular.service';
import { CharacterController } from './character-controller';
import { World3dService } from './world-3d.service';

/** Only the active-stage ownership is substituted; the character replacement runs for real. */
interface ActiveAvatarState {
  scene: THREE.Scene;
  renderer: unknown;
  charController: CharacterController | null;
  camController: { view: string };
}

describe('WorldMenu live avatar', () => {
  let world: World3dService;
  let state: ActiveAvatarState;
  let character: CharacterController;
  let build: AvatarBuild;
  const avatars = { read: vi.fn(), buildAvatar: vi.fn() };
  const playFootstep = vi.fn();

  beforeEach(() => {
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(null);
    const group = new THREE.Group();
    const body = new THREE.Group();
    group.add(body);
    build = { group, body, baseHeight: 1, groundPet: null, tick: vi.fn(), detach: vi.fn() };
    avatars.read.mockReturnValue(sanitizeModularConfig(null));
    avatars.buildAvatar.mockResolvedValue(build);
    TestBed.configureTestingModule({
      providers: [
        World3dService,
        { provide: AssetCacheService, useValue: {} },
        provideWorldAudioTesting(playFootstep),
        { provide: AvatarModularService, useValue: avatars },
        { provide: LoggerService, useValue: { error: vi.fn() } },
      ],
    });
    world = TestBed.inject(World3dService);
    state = world as unknown as ActiveAvatarState;
    state.renderer = {};
    state.camController = { view: 'first' };
    character = new CharacterController({} as AssetCacheService, 2, 1.73);
    character.char = new THREE.Group();
    character.char.position.set(5, 0, 7);
    character.char.rotation.y = 0.8;
    state.charController = character;
    state.scene.add(character.char);
  });

  it('plays the character footsteps through the world audio', () => {
    const controller = (
      world as unknown as { createCharacterController(): CharacterController }
    ).createCharacterController();
    (controller as unknown as { onFootstep(running: boolean): void }).onFootstep(true);
    expect(playFootstep).toHaveBeenCalledWith(true);
  });

  it('changes appearance while preserving position, rotation and first-person visibility', async () => {
    await world.refreshAvatar();
    expect(character.char).toBe(build.group);
    expect(character.char?.position.x).toBe(5);
    expect(character.char?.position.z).toBe(7);
    expect(character.char?.rotation.y).toBe(0.8);
    expect(build.body.visible).toBe(false);
  });

  it('discards a slow build after the stage has gone away', async () => {
    let finish!: (avatar: AvatarBuild) => void;
    avatars.buildAvatar.mockReturnValueOnce(
      new Promise<AvatarBuild>(resolve => {
        finish = resolve;
      }),
    );
    const previous = character.char;
    const pending = world.refreshAvatar();
    state.charController = null;
    finish(build);
    await pending;
    expect(character.char).toBe(previous);
    expect(build.detach).toHaveBeenCalledOnce();
  });

  it('does not build an avatar when the stage is not running', async () => {
    avatars.buildAvatar.mockClear();
    state.renderer = null;
    await world.refreshAvatar();
    expect(avatars.buildAvatar).not.toHaveBeenCalled();
  });
});
