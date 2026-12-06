import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../i18n/i18n-testing';
import { DesktopGateComponent } from './desktop-gate.component';

describe('DesktopGateComponent', () => {
  let element: HTMLElement;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      imports: [DesktopGateComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    });
    const fixture = TestBed.createComponent(DesktopGateComponent);
    await fixture.whenStable();
    element = fixture.nativeElement as HTMLElement;
  });

  it('announces the notice to screen readers', () => {
    expect(element.querySelector('[role="alert"]')).not.toBeNull();
  });

  it('says that the section needs a computer', () => {
    expect(element.textContent).toContain('Esta sección requiere una computadora');
  });

  it('offers a way out, because the world views have no navbar', () => {
    expect(element.querySelector('a')?.getAttribute('href')).toBe('/courses');
  });
});
