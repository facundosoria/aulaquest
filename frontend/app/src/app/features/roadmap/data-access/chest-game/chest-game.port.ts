import { inject, InjectionToken } from '@angular/core';
import type { ChestGame } from '../../domain/chest-game';
import { HttpChestGame } from './http-chest-game.adapter';

/** Authoritative port for the roadmap matching chest game. Wired to HttpChestGame. */
export const CHEST_GAME = new InjectionToken<ChestGame>('CHEST_GAME', {
  providedIn: 'root',
  factory: (): ChestGame => inject(HttpChestGame),
});
