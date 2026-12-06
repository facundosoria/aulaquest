import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

import { TurnOffConfirmComponent } from './turn-off-confirm.component';

describe('TurnOffConfirmComponent', () => {
  async function render(): Promise<{
    host: HTMLElement;
    confirmed: ReturnType<typeof vi.fn>;
    cancelled: ReturnType<typeof vi.fn>;
  }> {
    await TestBed.configureTestingModule({
      imports: [TurnOffConfirmComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(TurnOffConfirmComponent);
    fixture.componentRef.setInput('name', 'Torre A');
    fixture.componentRef.setInput('requirerNames', ['Cofre B', 'Torre C']);
    const confirmed = vi.fn();
    const cancelled = vi.fn();
    fixture.componentInstance.confirmed.subscribe(confirmed);
    fixture.componentInstance.cancelled.subscribe(cancelled);
    fixture.detectChanges();
    return { host: fixture.nativeElement as HTMLElement, confirmed, cancelled };
  }

  it('names the node and its requirers and cancels safely', async () => {
    const { host, confirmed, cancelled } = await render();

    expect(host.textContent).toContain('Torre A');
    expect(
      Array.from(host.querySelectorAll('.requirers li'), item => item.textContent?.trim()),
    ).toEqual(['Cofre B', 'Torre C']);
    expect(host.querySelector('generic-confirm-modal')).not.toBeNull();
    const buttons = host.querySelectorAll('generic-button');
    (buttons[0] as HTMLElement).click();
    expect(cancelled).toHaveBeenCalledOnce();
    expect(confirmed).not.toHaveBeenCalled();
  });

  it('confirms removing the requirements', async () => {
    const { host, confirmed, cancelled } = await render();
    const buttons = host.querySelectorAll('generic-button');
    (buttons[1] as HTMLElement).click();
    expect(confirmed).toHaveBeenCalledOnce();
    expect(cancelled).not.toHaveBeenCalled();
  });
});
