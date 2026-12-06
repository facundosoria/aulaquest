import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';

import { I18nPort } from '../../../../core/i18n';
import { provideSwitchableI18n } from '../../../../core/i18n/i18n-testing';
import { OtpInput } from './otp-input';

describe('OtpInput', () => {
  afterEach(() => {
    TestBed.resetTestingModule();
  });

  function boxLabels(element: HTMLElement): (string | null)[] {
    return Array.from(element.querySelectorAll('input')).map(box => box.getAttribute('aria-label'));
  }

  it('names each box by its position out of the six, in the active language', async () => {
    // GIVEN
    TestBed.configureTestingModule({ imports: [OtpInput], providers: [provideSwitchableI18n()] });
    const fixture = TestBed.createComponent(OtpInput);
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;
    const spanish = boxLabels(element);

    // WHEN
    await TestBed.inject(I18nPort).setLang('en');
    fixture.detectChanges();

    // THEN
    expect(spanish).toEqual([1, 2, 3, 4, 5, 6].map(position => `Dígito ${position} de 6`));
    expect(boxLabels(element)[0]).toBe('Digit 1 of 6');
    expect(element.querySelector('[role="group"]')?.getAttribute('aria-label')).toBe(
      'Verification code',
    );
  });
});
