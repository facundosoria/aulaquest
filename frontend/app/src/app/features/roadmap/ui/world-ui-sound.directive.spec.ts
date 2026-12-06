// @vitest-environment jsdom
import '@angular/compiler';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AudioService } from '../engine/audio.service';
import { WorldUiSoundDirective } from './world-ui-sound.directive';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  /* Shared test environment. */
}

describe('WorldUiSoundDirective', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('plays a click for normal controls, a confirmation for Listo and nothing for disabled controls', () => {
    const audio = { playClick: vi.fn(), playConfirm: vi.fn() };
    TestBed.configureTestingModule({ providers: [{ provide: AudioService, useValue: audio }] });
    const directive = TestBed.runInInjectionContext(() => new WorldUiSoundDirective());
    const root = document.createElement('div');
    root.innerHTML =
      '<button><span>Settings</span></button><div data-world-sound="save"><button>Listo</button></div><button disabled>Disabled</button>';
    root.addEventListener('click', event => directive.onClick(event as MouseEvent));
    root.querySelector('span')?.click();
    root.querySelector<HTMLElement>('[data-world-sound=save] button')?.click();
    root.querySelector<HTMLElement>('[disabled]')?.click();
    expect(audio.playClick).toHaveBeenCalledTimes(1);
    expect(audio.playConfirm).toHaveBeenCalledTimes(1);
  });
});
