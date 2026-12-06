import { TestBed } from '@angular/core/testing';

import { colorBlindSafe } from './vision-color';
import { VisionColorPipe } from './vision-color.pipe';
import { VisionService } from './vision.service';

describe('colorBlindSafe', () => {
  it('maps each preset course color to a safe tone by hue', () => {
    expect(colorBlindSafe('#3A86FF')).toBe('var(--accent-primary-fill)'); // blue
    expect(colorBlindSafe('#9B5DE5')).toBe('var(--accent-primary-fill)'); // violet
    expect(colorBlindSafe('#00E5FF')).toBe('var(--accent-primary-fill)'); // cyan
    expect(colorBlindSafe('#2A9D8F')).toBe('var(--accent-success-fill)'); // teal
    expect(colorBlindSafe('#43AA8B')).toBe('var(--accent-success-fill)'); // green
    expect(colorBlindSafe('#E9C46A')).toBe('var(--accent-gold-fill)'); // yellow
    expect(colorBlindSafe('#F4A261')).toBe('var(--accent-gold-fill)'); // orange
    expect(colorBlindSafe('#E76F51')).toBe('var(--accent-danger-fill)'); // coral
    expect(colorBlindSafe('#F15BB5')).toBe('var(--accent-danger-fill)'); // pink
  });

  it('keeps grays, empty values and values that are not a hex color', () => {
    expect(colorBlindSafe('#6C757D')).toBe('#6C757D');
    expect(colorBlindSafe('')).toBeNull();
    expect(colorBlindSafe(null)).toBeNull();
    expect(colorBlindSafe('var(--tpi-secondary)')).toBe('var(--tpi-secondary)');
  });
});

describe('VisionColorPipe', () => {
  beforeEach(() => localStorage.removeItem('tpi-vision'));
  afterEach(() => TestBed.inject(VisionService).set('default'));

  it('passes the color through by default and maps it in color blind mode', () => {
    const pipe = TestBed.runInInjectionContext(() => new VisionColorPipe());
    const vision = TestBed.inject(VisionService);

    expect(pipe.transform('#43AA8B')).toBe('#43AA8B');
    expect(pipe.transform('')).toBeNull();
    expect(pipe.transform(null)).toBeNull();

    vision.set('colorblind');
    expect(pipe.transform('#43AA8B')).toBe('var(--accent-success-fill)');
  });
});
