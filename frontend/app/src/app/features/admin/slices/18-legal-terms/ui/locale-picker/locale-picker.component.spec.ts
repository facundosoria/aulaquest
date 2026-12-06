import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import { LocalePickerComponent } from './locale-picker.component';

describe('LocalePickerComponent', () => {
  function render(): HTMLElement {
    TestBed.configureTestingModule({ providers: [provideFakeI18n()] });
    const fixture = TestBed.createComponent(LocalePickerComponent);
    fixture.componentRef.setInput('options', [
      { value: 'es', label: 'ESPAÑOL' },
      { value: 'en', label: 'INGLÉS' },
    ]);
    fixture.componentRef.setInput('value', 'es');
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the label next to the select and hides it from screen readers', () => {
    const root = render();

    const label = root.querySelector('.locale-inline-label');
    expect(label?.textContent).toContain('admin.legalTerms.locale');
    expect(label?.getAttribute('aria-hidden')).toBe('true');
    expect(root.querySelector('generic-select')).toBeTruthy();
  });
});
