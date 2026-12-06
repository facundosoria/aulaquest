import { TestBed } from '@angular/core/testing';

import { describe, expect, it } from 'vitest';

import { RobotSkinId } from '../../data-access/robot-skin';
import { RobotSkinIconComponent } from './robot-skin-icon.component';

function render(skin: RobotSkinId, size = 40): HTMLElement {
  const fixture = TestBed.createComponent(RobotSkinIconComponent);
  fixture.componentRef.setInput('skin', skin);
  fixture.componentRef.setInput('size', size);
  fixture.detectChanges();
  return fixture.nativeElement as HTMLElement;
}

function stopColors(root: HTMLElement): string[] {
  return [...root.querySelectorAll('stop')].map(stop => stop.getAttribute('stop-color') ?? '');
}

describe('RobotSkinIconComponent', () => {
  it.each(['ROBOT_SKIN_RED', 'ROBOT_SKIN_SILVER', 'ROBOT_SKIN_GOLD'] as const)(
    'draws the %s robot as a decorative svg',
    skin => {
      const svg = render(skin).querySelector('svg')!;
      expect(svg.getAttribute('aria-hidden')).toBe('true');
      expect(svg.getAttribute('data-skin')).toBe(skin);
      expect(svg.getAttribute('height')).toBe('40');
      expect(svg.querySelector('image')).toBeNull();
    },
  );

  it('colours the shell with the palette of the skin', () => {
    expect(stopColors(render('ROBOT_SKIN_RED'))).toContain('#E24B4A');
    expect(stopColors(render('ROBOT_SKIN_SILVER'))).toContain('#B8C0CC');
    expect(stopColors(render('ROBOT_SKIN_GOLD'))).toContain('#E8B73B');
    expect(stopColors(render('ROBOT_SKIN_RED'))).not.toContain('#E8B73B');
  });

  it('keeps the amber antenna and the visor on every skin', () => {
    for (const skin of ['ROBOT_SKIN_RED', 'ROBOT_SKIN_GOLD'] as const) {
      const colors = stopColors(render(skin));
      expect(colors).toContain('#EF9F27');
      expect(colors).toContain('#042C53');
    }
  });

  it('adds the shine sweep only to the metallic skins', () => {
    expect(render('ROBOT_SKIN_RED').querySelector('.shine')).toBeNull();
    expect(render('ROBOT_SKIN_SILVER').querySelector('.shine')).not.toBeNull();
    expect(render('ROBOT_SKIN_GOLD').querySelector('.shine')).not.toBeNull();
  });

  it('gives every drawn robot its own gradient ids', () => {
    const first = render('ROBOT_SKIN_RED').querySelector('linearGradient')!.id;
    const second = render('ROBOT_SKIN_GOLD').querySelector('linearGradient')!.id;
    expect(first).not.toBe(second);
  });

  it('declares lift and sweep only for people who accept motion', () => {
    render('ROBOT_SKIN_GOLD');
    const css = [...document.head.querySelectorAll('style')]
      .map(style => style.textContent ?? '')
      .find(text => text.includes('robot-skin-sweep'));
    expect(css).toBeDefined();
    const media = css!.indexOf('@media (prefers-reduced-motion: no-preference)');
    expect(media).toBeGreaterThan(-1);
    expect(css!.slice(0, media)).not.toMatch(/animations*:/);
    expect(css!.slice(0, media)).not.toContain('translateY');
    expect(css!.slice(media)).toMatch(/animations*:[^;}]*robot-skin-sweep/);
  });
});
