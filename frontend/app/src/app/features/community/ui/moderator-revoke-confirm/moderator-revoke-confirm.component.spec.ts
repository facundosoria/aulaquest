import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ModeratorRevokeConfirmComponent } from './moderator-revoke-confirm.component';

describe('ModeratorRevokeConfirmComponent', () => {
  let fixture: ComponentFixture<ModeratorRevokeConfirmComponent>;
  let host: HTMLElement;
  let confirmed: string[];
  let cancelled: number;
  let edited: number;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ModeratorRevokeConfirmComponent],
      providers: [
        provideFakeI18n({
          'community.moderators.revoke.title': 'Revocar a {{ name }}',
          'community.moderators.revoke.unknownStudent': 'este estudiante',
        }),
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ModeratorRevokeConfirmComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('studentName', 'Ana Perez');
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();

    confirmed = [];
    cancelled = 0;
    edited = 0;
    fixture.componentInstance.confirmed.subscribe(reason => confirmed.push(reason));
    fixture.componentInstance.cancelled.subscribe(() => cancelled++);
    fixture.componentInstance.edited.subscribe(() => edited++);
  });

  const dialog = (): HTMLElement | null => host.querySelector<HTMLElement>('[role="alertdialog"]');
  const textarea = (): HTMLTextAreaElement =>
    host.querySelector<HTMLTextAreaElement>('generic-textarea textarea')!;
  const text = (): string => host.textContent ?? '';

  function button(key: string): HTMLElement {
    const found = Array.from(host.querySelectorAll<HTMLElement>('generic-button')).find(
      candidate => candidate.textContent?.trim() === key,
    );
    if (!found) throw new Error(`Button "${key}" not rendered`);
    return found;
  }

  function type(value: string): void {
    textarea().value = value;
    textarea().dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function confirm(): void {
    const label = fixture.componentInstance.saving()
      ? 'community.moderators.revoke.confirming'
      : 'community.moderators.revoke.confirm';
    button(label).click();
    fixture.detectChanges();
  }

  it('renders a destructive alertdialog naming the student, with a visible required label', () => {
    expect(dialog()).not.toBeNull();
    expect(text()).toContain('Revocar a Ana Perez');
    expect(text()).toContain('community.moderators.revoke.reasonLabel');
    expect(text()).toContain('community.moderators.revoke.requiredText');
    expect(button('community.moderators.revoke.confirm')).not.toBeNull();
  });

  it('keeps the SAME dialog node open, with the error and focus, after a blank confirm', async () => {
    const before = dialog()!;
    const removed: Node[] = [];
    const observer = new MutationObserver(records =>
      records.forEach(record => removed.push(...Array.from(record.removedNodes))),
    );
    observer.observe(host, { childList: true, subtree: true });

    confirm();
    await fixture.whenStable();
    observer.disconnect();

    expect(fixture.componentInstance.open()).toBe(true);
    expect(dialog()).toBe(before);
    expect(removed).not.toContain(before);
    expect(confirmed).toEqual([]);
    expect(text()).toContain('community.moderators.revoke.errors.reasonRequired');
    expect(textarea().getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement).toBe(textarea());
  });

  it('recomputes the error from the current value after the first attempt', () => {
    confirm();
    expect(text()).toContain('community.moderators.revoke.errors.reasonRequired');

    type('abuse');

    expect(text()).not.toContain('community.moderators.revoke.errors.reasonRequired');
  });

  it('emits the trimmed reason once and leaves closing to the page', () => {
    const before = dialog()!;
    type('  abuse of power  ');

    confirm();

    expect(confirmed).toEqual(['abuse of power']);
    expect(fixture.componentInstance.open()).toBe(true);
    expect(dialog()).toBe(before);
    expect(textarea().value).toBe('  abuse of power  ');
  });

  it('does not emit while saving and keeps the dialog open', () => {
    type('abuse');
    fixture.componentRef.setInput('saving', true);
    fixture.detectChanges();
    const before = dialog()!;

    confirm();
    confirm();

    expect(confirmed).toEqual([]);
    expect(dialog()).toBe(before);
    expect(fixture.componentInstance.open()).toBe(true);
  });

  it('closes, emits cancelled and resets the text on cancel', () => {
    type('draft');

    button('community.moderators.revoke.cancel').click();
    fixture.detectChanges();

    expect(cancelled).toBe(1);
    expect(dialog()).toBeNull();
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    expect(textarea().value).toBe('');
  });

  it('closes and emits cancelled on Escape', () => {
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();

    expect(cancelled).toBe(1);
    expect(dialog()).toBeNull();
  });

  it('shows the server error until the user edits, keeping the typed text', () => {
    type('abuse');
    fixture.componentRef.setInput('serverErrors', {
      revocationReason: 'community.errors.field.revocationReason',
    });
    fixture.detectChanges();
    expect(text()).toContain('community.errors.field.revocationReason');
    expect(textarea().value).toBe('abuse');
    const before = edited;

    type('abuse again');

    expect(edited).toBeGreaterThan(before);
    expect(text()).not.toContain('community.errors.field.revocationReason');
  });

  it('focuses the reason when the server rejects it and the save ends', async () => {
    type('abuse');
    fixture.componentRef.setInput('saving', true);
    fixture.detectChanges();
    (document.activeElement as HTMLElement | null)?.blur();

    fixture.componentRef.setInput('serverErrors', {
      revocationReason: 'community.errors.field.revocationReason',
    });
    fixture.componentRef.setInput('saving', false);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(document.activeElement).toBe(textarea());
  });

  it('does not move the focus when the save ends without a server error', async () => {
    type('abuse');
    fixture.componentRef.setInput('saving', true);
    fixture.detectChanges();
    (document.activeElement as HTMLElement | null)?.blur();

    fixture.componentRef.setInput('saving', false);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(document.activeElement).not.toBe(textarea());
  });

  it('shows the action error in a danger callout', () => {
    fixture.componentRef.setInput('actionError', 'community.errors.revoke.server');
    fixture.detectChanges();

    expect(host.querySelector('generic-callout')?.textContent).toContain(
      'community.errors.revoke.server',
    );
  });

  it('falls back to a translated name when the student is unknown', () => {
    fixture.componentRef.setInput('studentName', null);
    fixture.detectChanges();

    expect(text()).toContain('Revocar a este estudiante');
  });
});
