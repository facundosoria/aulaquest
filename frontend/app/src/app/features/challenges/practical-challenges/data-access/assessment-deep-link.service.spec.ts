import { DOCUMENT } from '@angular/common';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { MockInstance } from 'vitest';

import { AssessmentDeepLinkService } from './assessment-deep-link.service';

describe('AssessmentDeepLinkService', () => {
  let service: AssessmentDeepLinkService;
  let click: MockInstance<() => void>;
  let clickedHref: string | null;

  beforeEach(() => {
    TestBed.configureTestingModule({});
    service = TestBed.inject(AssessmentDeepLinkService);
    clickedHref = null;
    click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (
      this: HTMLAnchorElement,
    ): void {
      clickedHref = this.href;
    });
  });

  afterEach(() => {
    click.mockRestore();
    TestBed.resetTestingModule();
  });

  it('hands the review link to the operating system', () => {
    const opened = service.open('tpi-assessment://review?code=7KQX-M2XP');

    expect(opened).toBe(true);
    expect(click).toHaveBeenCalledTimes(1);
    expect(clickedHref).toBe('tpi-assessment://review?code=7KQX-M2XP');
  });

  it('leaves no helper link behind in the page', () => {
    service.open('tpi-assessment://review?code=7KQX-M2XP');

    expect(TestBed.inject(DOCUMENT).querySelectorAll('a')).toHaveLength(0);
  });

  it('does nothing for an empty link', () => {
    expect(service.open('   ')).toBe(false);
    expect(click).not.toHaveBeenCalled();
  });

  it('refuses a link that is not the review deep link of the desktop app', () => {
    expect(service.open('javascript:alert(1)')).toBe(false);
    expect(service.open('https://evil.example/review?code=7KQX-M2XP')).toBe(false);
    expect(service.open('tpi-assessment://pair?code=7KQX-M2XP')).toBe(false);
    expect(service.open('tpi-assessment://review?code=bad')).toBe(false);
    expect(click).not.toHaveBeenCalled();
  });

  it('reports that it could not attempt the navigation instead of failing', () => {
    click.mockImplementation(() => {
      throw new Error('no handler');
    });

    expect(service.open('tpi-assessment://review?code=7KQX-M2XP')).toBe(false);
  });
});
