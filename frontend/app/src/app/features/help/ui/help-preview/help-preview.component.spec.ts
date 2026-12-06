import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { HelpGuide } from '../../data-access/help-guides';
import { HelpPreviewComponent } from './help-preview.component';

describe('HelpPreviewComponent', () => {
  let fixture: ComponentFixture<HelpPreviewComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HelpPreviewComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(HelpPreviewComponent);
  });

  it.each<HelpGuide['preview']>([
    'course',
    'invitation',
    'grades',
    'challenge',
    'user',
    'role',
    'report',
  ])('keeps the %s example inert and hidden from assistive technology', kind => {
    fixture.componentRef.setInput('kind', kind);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const example = host.querySelector('.preview');
    expect(example?.hasAttribute('inert')).toBe(true);
    expect(example?.getAttribute('aria-hidden')).toBe('true');
    expect(example?.children.length).toBeGreaterThan(0);
    expect(host.querySelector('figcaption')?.textContent).toContain('datos ficticios');
  });
});
