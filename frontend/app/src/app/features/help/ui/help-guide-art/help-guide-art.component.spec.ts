import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { HelpGuideArtComponent } from './help-guide-art.component';

describe('HelpGuideArtComponent', () => {
  let fixture: ComponentFixture<HelpGuideArtComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [HelpGuideArtComponent] });
    fixture = TestBed.createComponent(HelpGuideArtComponent);
  });

  it('is decorative: hidden from assistive technology and tinted by its tone', () => {
    fixture.componentRef.setInput('tone', 'danger');
    fixture.detectChanges();
    expect(host().getAttribute('aria-hidden')).toBe('true');
    expect(host().getAttribute('data-tone')).toBe('danger');
  });

  it('draws the scheme with an icon badge when the guide has art', () => {
    fixture.componentRef.setInput('scheme', 'community-search-feed.svg');
    fixture.componentRef.setInput('icon', 'search');
    fixture.detectChanges();
    const scheme = host().querySelector('img');
    expect(scheme?.getAttribute('src')).toBe('assets/help/schemes/community-search-feed.svg');
    expect(scheme?.getAttribute('alt')).toBe('');
    expect(host().querySelector('.badge generic-icon')).not.toBeNull();
  });

  it('draws only the large icon when there is no art', () => {
    fixture.componentRef.setInput('icon', 'book');
    fixture.detectChanges();
    expect(host().querySelector('img')).toBeNull();
    expect(host().querySelector('.badge')).toBeNull();
    expect(host().querySelector('generic-icon')).not.toBeNull();
  });

  it('defaults to the info tone', () => {
    fixture.detectChanges();
    expect(host().getAttribute('data-tone')).toBe('info');
  });
});
