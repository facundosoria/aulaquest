import { Injectable, signal } from '@angular/core';
import type { View } from '../../engine/camera-controller';

export type EnvironmentTheme = 'tabletop' | 'arcade';

const ENV_STORAGE_KEY = 'educa_theme_env';
const EFFECTS_KEY = 'educa_effects_on';
const CAMERA_VIEW_KEY = 'educa_camera_view';

/** Roadmap-specific environment, camera view, and visual-effects preferences. */
@Injectable({ providedIn: 'root' })
export class ThemeService {
  readonly environment = signal<EnvironmentTheme>('tabletop');
  readonly effects = signal<boolean>(true);
  readonly cameraView = signal<View>('free');

  constructor() {
    if (typeof window !== 'undefined') {
      try {
        // TODO: remove legacy mock-theme cleanup after the next major release.
        localStorage.removeItem('mock-theme');
        const saved = localStorage.getItem(ENV_STORAGE_KEY) as EnvironmentTheme | null;
        if (saved === 'arcade' || saved === 'tabletop') {
          this.environment.set(saved);
        }
        const fx = localStorage.getItem(EFFECTS_KEY);
        if (fx === '0') this.effects.set(false);
        const savedView = localStorage.getItem(CAMERA_VIEW_KEY);
        if (savedView === 'first' || savedView === 'third' || savedView === 'free') {
          this.cameraView.set(savedView);
        }
      } catch {
        /* ignore */
      }
    }
  }

  setEnvironment(theme: EnvironmentTheme): void {
    this.environment.set(theme);
    if (typeof window !== 'undefined') {
      try {
        localStorage.setItem(ENV_STORAGE_KEY, theme);
      } catch {
        /* Storage unavailable (private mode): the preference just is not persisted. */
      }
    }
  }

  toggleEnvironment(): EnvironmentTheme {
    const next = this.environment() === 'tabletop' ? 'arcade' : 'tabletop';
    this.setEnvironment(next);
    return next;
  }

  setEffects(on: boolean): void {
    this.effects.set(on);
    if (typeof window !== 'undefined') {
      try {
        localStorage.setItem(EFFECTS_KEY, on ? '1' : '0');
      } catch {
        /* Storage unavailable (private mode): the preference just is not persisted. */
      }
    }
  }

  toggleEffects(): boolean {
    const next = !this.effects();
    this.setEffects(next);
    return next;
  }

  setCameraView(view: View): void {
    this.cameraView.set(view);
    if (typeof window !== 'undefined') {
      try {
        localStorage.setItem(CAMERA_VIEW_KEY, view);
      } catch {
        /* Storage unavailable (private mode): the preference just is not persisted. */
      }
    }
  }
}
