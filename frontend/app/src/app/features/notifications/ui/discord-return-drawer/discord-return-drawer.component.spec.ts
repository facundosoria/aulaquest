import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { DiscordReturnDrawerComponent } from './discord-return-drawer.component';

describe('DiscordReturnDrawerComponent', () => {
  let fixture: ComponentFixture<DiscordReturnDrawerComponent>;

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const confirmButton = (): HTMLButtonElement =>
    root().querySelector<HTMLButtonElement>('button[type="submit"]')!;

  async function render(inputs: Record<string, unknown> = {}): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [DiscordReturnDrawerComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(DiscordReturnDrawerComponent);
    fixture.componentRef.setInput('open', true);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  }

  it('shows the expiry of the link as a date and time, not as the raw ISO text', async () => {
    await render({ expiresAt: '2026-10-31T12:00:00Z' });

    const text = root().textContent ?? '';
    expect(text).toContain('El enlace vence:');
    expect(text).toContain('31/10/2026');
    expect(text).not.toContain('2026-10-31T12:00:00Z');
  });

  it('keeps an expiry it cannot read as it came, instead of showing an invalid date', async () => {
    await render({ expiresAt: 'mañana' });

    expect(root().textContent).toContain('mañana');
  });

  it('shows no unlabeled spinner while it confirms, and says so in the button', async () => {
    await render({ busy: true });

    expect(root().querySelector('generic-spinner')).toBeNull();
    expect(confirmButton().disabled).toBe(true);
    expect(confirmButton().textContent).toContain('Confirmando');
  });

  it('keeps Confirm enabled with an empty field and explains what is missing when pressed', async () => {
    await render();
    const confirmed = vi.fn();
    fixture.componentInstance.confirmed.subscribe(confirmed);

    expect(confirmButton().disabled).toBe(false);
    confirmButton().click();
    fixture.detectChanges();

    expect(confirmed).not.toHaveBeenCalled();
    expect(root().querySelector('[role="alert"]')?.textContent).toContain('Pegá la URL');
  });

  it('sends the pasted URL trimmed and clears the missing-field message while typing', async () => {
    await render();
    const confirmed = vi.fn();
    fixture.componentInstance.confirmed.subscribe(confirmed);
    confirmButton().click();
    fixture.detectChanges();

    const field = root().querySelector<HTMLInputElement>('input')!;
    field.value = '  https://x.test?state=1  ';
    field.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
    expect(root().querySelector('[role="alert"]')).toBeNull();

    fixture.componentInstance.submit();
    expect(confirmed).toHaveBeenCalledWith('https://x.test?state=1');
  });
});
