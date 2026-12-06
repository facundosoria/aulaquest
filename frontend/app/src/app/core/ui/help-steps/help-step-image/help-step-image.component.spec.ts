import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../i18n/i18n-testing';
import { HelpStepImageService, HelpStepImageState } from '../help-step-image.service';
import { HelpStepImageComponent } from './help-step-image.component';

describe('HelpStepImageComponent', () => {
  it('shows loading, zones, and an accessible failure', () => {
    const sources = signal<ReadonlyMap<string, HelpStepImageState>>(
      new Map([['one', { status: 'loading' }]]),
    );
    TestBed.configureTestingModule({
      providers: [
        provideFakeI18n(),
        { provide: HelpStepImageService, useValue: { sources, preload: vi.fn() } },
      ],
    });
    const fixture = TestBed.createComponent(HelpStepImageComponent);
    const image = {
      id: 'one',
      alt: 'Account menu',
      width: 800,
      height: 500,
      zones: [{ x: 10, y: 10, width: 20, height: 20 }],
    };
    fixture.componentRef.setInput('image', image);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-skeleton')).not.toBeNull();
    sources.set(new Map([['one', { status: 'ready', url: 'blob:test' }]]));
    fixture.detectChanges();
    expect(host.querySelectorAll('.zone').length).toBe(1);
    fixture.componentRef.setInput('image', { ...image, zones: [] });
    fixture.detectChanges();
    expect(host.querySelectorAll('.zone').length).toBe(0);
    sources.set(new Map([['one', { status: 'failed' }]]));
    fixture.detectChanges();
    expect(host.querySelector('img')).toBeNull();
    expect(host.textContent).toContain('Account menu');
  });

  describe('downloads', () => {
    const image = { id: 'one', alt: 'Menu', width: 800, height: 500, zones: [] };

    function setup(initial: ReadonlyMap<string, HelpStepImageState>): {
      sources: ReturnType<typeof signal<ReadonlyMap<string, HelpStepImageState>>>;
      preload: ReturnType<typeof vi.fn>;
      render: (id?: string) => void;
    } {
      const sources = signal<ReadonlyMap<string, HelpStepImageState>>(initial);
      const preload = vi.fn();
      TestBed.configureTestingModule({
        providers: [
          provideFakeI18n(),
          { provide: HelpStepImageService, useValue: { sources, preload } },
        ],
      });
      const fixture = TestBed.createComponent(HelpStepImageComponent);
      const render = (id = 'one'): void => {
        fixture.componentRef.setInput('image', { ...image, id });
        fixture.detectChanges();
      };
      return { sources, preload, render };
    }

    it('downloads an image it starts showing, and not one already loaded', () => {
      const { preload, render } = setup(new Map([['two', { status: 'ready', url: 'blob:2' }]]));
      render();
      expect(preload).toHaveBeenCalledExactlyOnceWith('one');
      render('two');
      expect(preload).toHaveBeenCalledTimes(1);
    });

    it('downloads again when the service forgets the image it shows', () => {
      const { sources, preload, render } = setup(
        new Map([['one', { status: 'ready', url: 'blob:1' }]]),
      );
      render();
      expect(preload).not.toHaveBeenCalled();
      sources.set(new Map());
      TestBed.tick();
      expect(preload).toHaveBeenCalledExactlyOnceWith('one');
    });

    it('retries a failure when it starts showing the image, but not in a loop', () => {
      const { sources, preload, render } = setup(new Map([['one', { status: 'failed' }]]));
      render();
      expect(preload).toHaveBeenCalledExactlyOnceWith('one');
      sources.set(new Map([['one', { status: 'loading' }]]));
      TestBed.tick();
      sources.set(new Map([['one', { status: 'failed' }]]));
      TestBed.tick();
      expect(preload).toHaveBeenCalledTimes(1);
    });

    it('does not follow the state of other images', () => {
      const { sources, preload, render } = setup(
        new Map([['one', { status: 'ready', url: 'blob:1' }]]),
      );
      render();
      sources.set(
        new Map<string, HelpStepImageState>([
          ['one', { status: 'ready', url: 'blob:1' }],
          ['other', { status: 'loading' }],
        ]),
      );
      TestBed.tick();
      expect(preload).not.toHaveBeenCalled();
    });
  });
});
