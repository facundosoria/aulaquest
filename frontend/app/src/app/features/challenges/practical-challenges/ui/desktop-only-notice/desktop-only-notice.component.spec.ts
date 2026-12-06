import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { DesktopOnlyNoticeComponent } from './desktop-only-notice.component';

describe('DesktopOnlyNoticeComponent', () => {
  let fixture: ComponentFixture<DesktopOnlyNoticeComponent>;

  const nativeText = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [DesktopOnlyNoticeComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(DesktopOnlyNoticeComponent);
    fixture.detectChanges();
  });

  it('informs that access requires a computer', () => {
    const content = nativeText();
    expect(content).toContain('Requiere una computadora');
    expect(content).toContain('Abrí este intento desde una computadora');
  });

  it('never presents a resolution space or release tools', () => {
    const content = nativeText();
    expect(content).not.toMatch(/Espacio de resolución|Guardar borrador|editor/i);
  });

  const statusIcon = (): Element | null =>
    (fixture.nativeElement as HTMLElement).querySelector('generic-status-icon svg');

  it('renders the callout status icon', () => {
    expect(statusIcon()).not.toBeNull();
  });

  // @2026-p4-fe/ui 0.5.0: generic-status-icon renders its <svg> without aria-hidden.
  // Expected to fail until the kit fixes it; switch back to `it` once this starts failing.
  it.fails('marks the callout status icon as decorative', () => {
    expect(statusIcon()?.getAttribute('aria-hidden')).toBe('true');
  });
});
