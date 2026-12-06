import { ChangeDetectionStrategy, Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, describe, expect, it, vi } from 'vitest';

import { windowFitHeight } from './window-fit';

/** A page that fills the window below where it starts. */
@Component({
  selector: 'app-fit-host',
  template: '',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
class FitHostComponent {
  readonly height = windowFitHeight();
}

describe('windowFitHeight', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    document.body.querySelectorAll('.layout').forEach(element => element.remove());
  });

  /** Renders the page inside a layout that keeps some padding under it, 200 px from the top. */
  const render = (zoom = 1): { page: FitHostComponent; element: HTMLElement } => {
    const layout = document.createElement('main');
    layout.className = 'layout';
    layout.style.paddingBottom = '32px';
    document.body.append(layout);
    const fixture = TestBed.createComponent(FitHostComponent);
    layout.append(fixture.nativeElement as HTMLElement);
    // CSS zoom on the page only, as the browser reports it; the layout stays at 100%.
    Object.defineProperty(fixture.nativeElement, 'currentCSSZoom', { value: zoom });
    vi.spyOn(fixture.nativeElement as HTMLElement, 'getBoundingClientRect').mockReturnValue(
      new DOMRect(0, 200, 800, 100),
    );
    fixture.detectChanges();
    TestBed.tick();
    return { page: fixture.componentInstance, element: fixture.nativeElement as HTMLElement };
  };

  it('takes what the window leaves below the page, minus the spacing the layout keeps under it', () => {
    vi.spyOn(window, 'innerHeight', 'get').mockReturnValue(900);

    const { page } = render();

    expect(page.height()).toBe(900 - 200 - 32);
  });

  it('gives the height in the zoomed page own pixels, so the zoomed page still ends at the window edge', () => {
    vi.spyOn(window, 'innerHeight', 'get').mockReturnValue(900);

    const { page } = render(0.85);

    expect(page.height()).toBeCloseTo((900 - 200 - 32) / 0.85, 5);
  });

  it('measures again when the window is resized', () => {
    const innerHeight = vi.spyOn(window, 'innerHeight', 'get').mockReturnValue(900);
    const { page } = render();

    innerHeight.mockReturnValue(700);
    window.dispatchEvent(new Event('resize'));

    expect(page.height()).toBe(700 - 200 - 32);
  });
});
