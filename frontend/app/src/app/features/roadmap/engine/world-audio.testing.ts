import { Provider } from '@angular/core';
import { vi } from 'vitest';
import { AudioService } from './audio.service';

/**
 * The one AudioService stand-in for specs that build World3dService: it only needs the footsteps
 * the character controller plays. Pass a spy to assert on them.
 */
export function provideWorldAudioTesting(
  playFootstep: (running: boolean) => void = vi.fn(),
): Provider {
  return { provide: AudioService, useValue: { playFootstep } };
}
