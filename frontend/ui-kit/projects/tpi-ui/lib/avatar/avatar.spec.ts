import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericAvatar, GenericAvatarSize } from './avatar';

/** Box each size renders at, mirroring the `--size` values declared in `avatar.css`. */
const SIZES: Record<GenericAvatarSize, string> = {
  xs: '24px',
  sm: '28px',
  md: '34px',
  lg: '56px',
  xl: '72px',
  '2xl': '112px',
};

describe('GenericAvatar', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericAvatar);
    fixture.componentRef.setInput('name', 'Tamara Leiva');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;
    const avatar = host.querySelector('.avatar') as HTMLElement;
    return { fixture, host, avatar };
  }

  it('should render the initials of the first two words when there is no src', () => {
    const { host } = setup();
    const initials = host.querySelector('.tpi-initials');
    expect(initials?.textContent?.trim()).toBe('TL');
    expect(initials?.getAttribute('role')).toBe('img');
    expect(initials?.getAttribute('aria-label')).toBe('Tamara Leiva');
  });

  it('should render the image instead of the initials when src is set', () => {
    const { host } = setup({ src: 'https://example.com/a.png' });
    expect(host.querySelector('.img')).not.toBeNull();
    expect(host.querySelector('.tpi-initials')).toBeNull();
  });

  it('should fall back to the initials when the image fails to load and retry a new src', () => {
    const { fixture, host } = setup({ src: 'https://example.com/a.png' });
    (host.querySelector('.img') as HTMLImageElement).dispatchEvent(new Event('error'));
    fixture.detectChanges();
    expect(host.querySelector('.img')).toBeNull();
    expect(host.querySelector('.tpi-initials')?.textContent?.trim()).toBe('TL');

    fixture.componentRef.setInput('src', 'https://example.com/b.png');
    fixture.detectChanges();
    expect(host.querySelector('.img')?.getAttribute('src')).toBe('https://example.com/b.png');
  });

  it('should default to the md size', () => {
    expect(setup().avatar.className).toContain('size-md');
  });

  it('should apply the size-2xl class for the 2xl size', () => {
    expect(setup({ size: '2xl' }).avatar.className).toContain('size-2xl');
  });

  it('should render the 2xl avatar at 112px', () => {
    const { avatar } = setup({ size: '2xl' });
    expect(getComputedStyle(avatar).getPropertyValue('--size').trim()).toBe('112px');
  });

  it('should render and scale the initials for the 2xl size', () => {
    const { host } = setup({ size: '2xl' });
    const initials = host.querySelector('.tpi-initials') as HTMLElement;
    expect(initials.textContent?.trim()).toBe('TL');
    expect(getComputedStyle(initials).fontSize).toBe('32px');
  });

  it('should keep every size in the scale mapped to its own box', () => {
    for (const [size, box] of Object.entries(SIZES)) {
      const { avatar } = setup({ size });
      expect(avatar.className, size).toContain(`size-${size}`);
      expect(getComputedStyle(avatar).getPropertyValue('--size').trim(), size).toBe(box);
    }
  });

  it('should expose the ring as a class and map legacy tone names', () => {
    expect(setup({ ring: 'gold' }).avatar.className).toContain('ring-gold');
    expect(setup({ ring: 'cyan' }).avatar.className).toContain('ring-primary');
    expect(setup().avatar.className).toContain('ring-none');
  });

  it('should render the level badge only when level is set', () => {
    expect(setup().host.querySelector('.level')).toBeNull();
    expect(setup({ level: 12 }).host.querySelector('.level')?.textContent).toContain('12');
  });
});
