import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { PhotoLoadState } from './photo-load-state';

/** Image loader the test drives by hand: every probe waits until it is answered. */
class FakeImage {
  static probes: FakeImage[] = [];
  onload: (() => void) | null = null;
  onerror: (() => void) | null = null;
  private url = '';
  set src(url: string) {
    this.url = url;
    FakeImage.probes.push(this);
  }
  get src(): string {
    return this.url;
  }
}

const answer = (url: string, outcome: 'load' | 'error'): void => {
  const probe = FakeImage.probes.find(p => p.src === url);
  if (!probe) throw new Error(`no probe for ${url}`);
  (outcome === 'load' ? probe.onload : probe.onerror)?.();
};

describe('PhotoLoadState', () => {
  let photos: PhotoLoadState;

  beforeEach(() => {
    FakeImage.probes = [];
    vi.stubGlobal('Image', FakeImage);
    photos = new PhotoLoadState();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('gives no url while it loads, and the url once it loaded', () => {
    photos.preload('https://cdn.test/a.png');
    expect(photos.srcFor('https://cdn.test/a.png')).toBeUndefined();
    answer('https://cdn.test/a.png', 'load');
    expect(photos.srcFor('https://cdn.test/a.png')).toBe('https://cdn.test/a.png');
  });

  it('keeps giving no url for one that failed', () => {
    photos.preload('https://cdn.test/expired.png');
    answer('https://cdn.test/expired.png', 'error');
    expect(photos.srcFor('https://cdn.test/expired.png')).toBeUndefined();
  });

  it('probes a url once, whether it is still loading or already answered', () => {
    photos.preload('https://cdn.test/a.png');
    photos.preload('https://cdn.test/a.png');
    expect(FakeImage.probes).toHaveLength(1);
    answer('https://cdn.test/a.png', 'load');
    photos.preload('https://cdn.test/a.png');
    expect(FakeImage.probes).toHaveLength(1);
  });

  it('probes a renewed url on its own after the old one failed', () => {
    photos.preload('https://cdn.test/a.png?sig=old');
    answer('https://cdn.test/a.png?sig=old', 'error');

    photos.preload('https://cdn.test/a.png?sig=new');
    answer('https://cdn.test/a.png?sig=new', 'load');

    expect(photos.srcFor('https://cdn.test/a.png?sig=new')).toBe('https://cdn.test/a.png?sig=new');
  });

  it('does not let a late answer about an old url mark the renewed one', () => {
    photos.preload('https://cdn.test/a.png?sig=old');
    photos.preload('https://cdn.test/a.png?sig=new');
    answer('https://cdn.test/a.png?sig=new', 'load');
    answer('https://cdn.test/a.png?sig=old', 'error');

    expect(photos.srcFor('https://cdn.test/a.png?sig=new')).toBe('https://cdn.test/a.png?sig=new');
    expect(photos.srcFor('https://cdn.test/a.png?sig=old')).toBeUndefined();
  });

  it('ignores an absent url', () => {
    photos.preload(null);
    photos.preload(undefined);
    photos.preload('');
    expect(FakeImage.probes).toHaveLength(0);
    expect(photos.srcFor(null)).toBeUndefined();
    expect(photos.srcFor(undefined)).toBeUndefined();
  });

  it('shows the initials, and does not throw, where there is no Image', () => {
    vi.stubGlobal('Image', undefined);
    expect(() => photos.preload('https://cdn.test/a.png')).not.toThrow();
    expect(photos.srcFor('https://cdn.test/a.png')).toBeUndefined();
  });
});
