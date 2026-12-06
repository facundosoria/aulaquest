import { beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';

import { LaunchPixelsComponent } from './launch-pixels.component';

describe('LaunchPixelsComponent', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [LaunchPixelsComponent] });
  });

  function host(): HTMLElement {
    const fixture = TestBed.createComponent(LaunchPixelsComponent);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('draws a row of eight pixels', () => {
    expect(host().querySelectorAll('.pix-cell')).toHaveLength(8);
  });

  it('is hidden from screen readers, since the text beside it says what is awaited', () => {
    expect(host().getAttribute('aria-hidden')).toBe('true');
  });

  it('carries no text of its own', () => {
    expect(host().textContent?.trim()).toBe('');
  });
});
