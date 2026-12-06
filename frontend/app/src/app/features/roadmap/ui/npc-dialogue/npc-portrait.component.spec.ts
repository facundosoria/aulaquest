import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterAll, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';

import * as THREE from 'three';

import { mentorAvatarConfig } from '../../domain/npc/mentor-look';
import type { NpcCharacter } from '../../domain/npc/npc-dialogue';
import { AvatarModularService } from '../../engine/avatar-modular.service';
import { NpcPortraitComponent } from './npc-portrait.component';

const LIBRARIAN: NpcCharacter = {
  name: 'Hernán',
  kind: 'adventurer',
  file: '',
  emoji: '🧙',
  greeting: 'npc.greeting.archibaldo',
};

// jsdom has no WebGL, so the real renderer always throws. We hand it a stub context so the 3D
// path runs end to end: the test only needs the renderer to construct, render once and be disposed.
let failNextContext = false;
let originalGetContext: typeof HTMLCanvasElement.prototype.getContext;

const GL_IDS = new Map<number, string>();
let nextGlId = 0x8000;

const isStatusName = (name: string): boolean =>
  name === 'LINK_STATUS' ||
  name === 'VALIDATE_STATUS' ||
  name === 'COMPILE_STATUS' ||
  name === 'SHADER_TYPE';

const makeFakeGl = (canvas: HTMLCanvasElement): WebGLRenderingContext => {
  const target: Record<string, unknown> = {};
  const nameOf = (value: unknown): string => GL_IDS.get(value as number) ?? '';
  return new Proxy(target, {
    get(t, prop): unknown {
      if (typeof prop === 'symbol') return undefined;
      if (prop === 'canvas') return canvas;
      if (prop === 'drawingBufferWidth') return canvas.width;
      if (prop === 'drawingBufferHeight') return canvas.height;
      if (Object.prototype.hasOwnProperty.call(t, prop)) return t[prop];
      if (/^[A-Z][A-Z0-9_]+$/.test(prop)) {
        const value = nextGlId++;
        GL_IDS.set(value, prop);
        t[prop] = value;
        return value;
      }
      const impl = (...args: unknown[]): unknown => {
        switch (prop) {
          case 'getParameter': {
            const name = nameOf(args[0]);
            if (name.includes('VERSION') || name.includes('VENDOR') || name.includes('RENDERER')) {
              return 'WebGL 1.0 (fake)';
            }
            return 16;
          }
          case 'getShaderPrecisionFormat':
            return { rangeMin: 127, rangeMax: 127, precision: 23 };
          case 'getSupportedExtensions':
            return [];
          case 'getExtension':
            return null;
          case 'getContextAttributes':
            return {
              alpha: true,
              antialias: true,
              depth: true,
              stencil: false,
              premultipliedAlpha: true,
            };
          case 'getError':
            return 0;
          case 'isContextLost':
            return () => false;
          case 'getShaderParameter':
            return isStatusName(nameOf(args[1])) ? true : 0;
          case 'getProgramParameter':
            return isStatusName(nameOf(args[1])) ? true : 0;
          case 'getShaderInfoLog':
          case 'getProgramInfoLog':
            return '';
          default:
            if (prop.startsWith('create')) return {};
            return undefined;
        }
      };
      t[prop] = impl;
      return impl;
    },
  }) as unknown as WebGLRenderingContext;
};

describe('NpcPortraitComponent', () => {
  let fixture: ComponentFixture<NpcPortraitComponent>;

  const mockAvatarService = {
    buildAvatar: vi.fn((): Promise<{ group: THREE.Group }> => {
      const group = new THREE.Group();
      group.add(new THREE.Mesh(new THREE.BoxGeometry(1, 2, 1)));
      return Promise.resolve({ group });
    }),
  };

  beforeAll(() => {
    originalGetContext = HTMLCanvasElement.prototype.getContext;
    HTMLCanvasElement.prototype.getContext = function (
      this: HTMLCanvasElement,
      contextId: string,
    ): RenderingContext | null {
      if (contextId === 'webgl' || contextId === 'webgl2' || contextId === 'experimental-webgl') {
        if (failNextContext) {
          failNextContext = false;
          return null;
        }
        return makeFakeGl(this);
      }
      return null;
    } as typeof HTMLCanvasElement.prototype.getContext;
  });

  afterAll(() => {
    HTMLCanvasElement.prototype.getContext = originalGetContext;
  });

  beforeEach(async () => {
    vi.clearAllMocks();
    failNextContext = false;

    await TestBed.configureTestingModule({
      imports: [NpcPortraitComponent],
      providers: [{ provide: AvatarModularService, useValue: mockAvatarService }],
    }).compileComponents();

    fixture = TestBed.createComponent(NpcPortraitComponent);
  });

  it('falls back to emoji when WebGL is unavailable', async () => {
    failNextContext = true;
    fixture.componentRef.setInput('character', LIBRARIAN);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    const emoji = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
      '.npc-portrait-emoji',
    );
    expect(emoji?.textContent?.trim()).toBe('🧙');
  });

  it('builds Archibaldo with the accessory of the biome of the world', async () => {
    fixture.componentRef.setInput('character', LIBRARIAN);
    fixture.componentRef.setInput('biome', 'snow');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    await vi.waitFor(() =>
      expect(mockAvatarService.buildAvatar).toHaveBeenCalledWith(mentorAvatarConfig('snow')),
    );

    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('canvas.npc-portrait-canvas')).toBeTruthy();
    expect(root.querySelector('.npc-portrait-emoji')).toBeNull();
  });

  it('cleans up resources and forces context loss on destroy', async () => {
    fixture.componentRef.setInput('character', LIBRARIAN);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    const renderer = (
      fixture.componentInstance as unknown as {
        renderer: { forceContextLoss: () => void; dispose: () => void } | null;
      }
    ).renderer;
    expect(renderer).not.toBeNull();

    const forceContextLoss = vi.spyOn(renderer!, 'forceContextLoss');
    const dispose = vi.spyOn(renderer!, 'dispose');

    fixture.destroy();

    expect(forceContextLoss).toHaveBeenCalledTimes(1);
    expect(dispose).toHaveBeenCalledTimes(1);
  });

  it('renders svg for alien character', () => {
    const alienChar: NpcCharacter = {
      name: 'Zorg',
      kind: 'alien',
      file: 'alien_npc.glb',
      emoji: '👽',
      greeting: 'npc.greeting.zorg',
    };
    fixture.componentRef.setInput('character', alienChar);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const svg = root.querySelector<SVGElement>('svg.npc-portrait-svg');
    expect(svg).toBeTruthy();
    expect(root.querySelector('.alien-head')).toBeTruthy();
  });

  it('renders svg for astronaut character', () => {
    const astronautChar: NpcCharacter = {
      name: 'Nova',
      kind: 'astronaut',
      file: 'astronaut_1.glb',
      emoji: '🧑‍🚀',
      greeting: 'npc.greeting.nova',
    };
    fixture.componentRef.setInput('character', astronautChar);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const svg = root.querySelector<SVGElement>('svg.npc-portrait-svg');
    expect(svg).toBeTruthy();
    expect(root.querySelector('.astronaut-helmet')).toBeTruthy();
  });

  it('renders svg for mech character', () => {
    const mechChar: NpcCharacter = {
      name: 'Unit-7',
      kind: 'mech',
      file: 'mech_1.glb',
      emoji: '🤖',
      greeting: 'npc.greeting.unit7',
    };
    fixture.componentRef.setInput('character', mechChar);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const svg = root.querySelector<SVGElement>('svg.npc-portrait-svg');
    expect(svg).toBeTruthy();
    expect(root.querySelector('.mech-head')).toBeTruthy();
  });
});
