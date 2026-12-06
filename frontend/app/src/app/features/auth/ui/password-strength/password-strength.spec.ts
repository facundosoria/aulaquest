import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { PasswordStrength } from './password-strength';

describe('PasswordStrength', () => {
  let fixture: ComponentFixture<PasswordStrength>;

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const label = (): string | undefined =>
    root().querySelector('.strength-label')?.textContent?.trim();
  const warning = (): string | undefined =>
    root().querySelector('.strength-warning')?.textContent?.replace(/\s+/g, ' ').trim();

  async function typePassword(value: string): Promise<void> {
    fixture.componentRef.setInput('password', value);
    await fixture.whenStable();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [PasswordStrength],
      providers: [provideFakeI18n()],
    });
    fixture = TestBed.createComponent(PasswordStrength);
  });

  it('shows nothing while the password is empty', async () => {
    await typePassword('');
    expect(root().querySelector('.strength')).toBeNull();
    expect(warning()).toBeUndefined();
  });

  it('rates a robust password as very strong, without a warning', async () => {
    await typePassword('Tr0ub4dor&3xK9');
    expect(label()).toBe('auth.passwordStrength.veryStrong');
    expect(warning()).toBeUndefined();
  });

  it('rates Juan123456789 as very weak and warns about the sequence', async () => {
    await typePassword('Juan123456789');
    expect(label()).toBe('auth.passwordStrength.veryWeak');
    expect(root().querySelector('[role="progressbar"]')?.getAttribute('aria-valuenow')).toBe('0');
    expect(warning()).toContain('auth.passwordStrength.predictable.sequence');
    expect(warning()).toContain('auth.passwordStrength.predictable.keepAnyway');
  });

  it('warns about repeated characters and keyboard runs', async () => {
    await typePassword('Juan11111111');
    expect(warning()).toContain('auth.passwordStrength.predictable.repeat');
    await typePassword('Qwertyuiop12');
    expect(warning()).toContain('auth.passwordStrength.predictable.keyboard');
  });

  it("warns about common words, repeated chunks and the user's own details", async () => {
    await typePassword('Password123456');
    expect(warning()).toContain('auth.passwordStrength.predictable.common');
    await typePassword('Hunter2Hunter2');
    expect(warning()).toContain('auth.passwordStrength.predictable.block');
    fixture.componentRef.setInput('userInputs', ['Tomas', 'Garcia']);
    await typePassword('Tomas.Garcia2003');
    expect(warning()).toContain('auth.passwordStrength.predictable.personal');
  });

  it('removes the warning once the password stops being predictable', async () => {
    await typePassword('Juan123456789');
    await typePassword('Tr0ub4dor&3xK9');
    expect(warning()).toBeUndefined();
  });

  it('announces the warning politely and never renders a blocking element', async () => {
    await typePassword('Juan123456789');
    expect(root().querySelector('[aria-live="polite"] .strength-warning')).not.toBeNull();
    expect(root().querySelector('button, input')).toBeNull();
  });
});
