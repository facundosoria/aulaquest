import { Provider } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericDrawer } from '@2026-p4-fe/ui';

import { provideEnglishI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { CreateWhitelistRequest } from '../../../admin/data-access/admin-users.model';
import { WhitelistRequestDrawerComponent } from './whitelist-request-drawer.component';

describe('WhitelistRequestDrawerComponent', () => {
  let fixture: ComponentFixture<WhitelistRequestDrawerComponent>;
  let host: HTMLElement;
  let submitted: CreateWhitelistRequest[];

  async function setup(i18n: Provider = provideSpanishI18n()): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [WhitelistRequestDrawerComponent],
      providers: [i18n],
    }).compileComponents();

    fixture = TestBed.createComponent(WhitelistRequestDrawerComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();

    submitted = [];
    fixture.componentInstance.submitted.subscribe(request => submitted.push(request));
  }

  const fields = (): ReturnType<typeof fixture.debugElement.queryAll> =>
    fixture.debugElement.queryAll(By.css('generic-input, generic-textarea'));

  function fill(email: string, reason: string): void {
    const [emailField, reasonField] = fields();
    emailField.triggerEventHandler('valueChange', email);
    reasonField.triggerEventHandler('valueChange', reason);
    fixture.detectChanges();
  }

  function submit(): void {
    fixture.debugElement.query(By.css('form')).triggerEventHandler('ngSubmit', null);
    fixture.detectChanges();
  }

  it('emits the request when the form is valid', async () => {
    await setup();
    fill('usuario14@example.com', 'cátedra');
    submit();

    expect(submitted).toEqual([{ email: 'usuario14@example.com', reason: 'cátedra' }]);
  });

  it('shows the invalid email and empty reason errors in English and emits nothing', async () => {
    await setup(provideEnglishI18n());
    fill('not-an-email', '');
    submit();

    const [email, reason] = fields();
    expect((email.componentInstance as { error(): string }).error()).toContain('valid email');
    expect((reason.componentInstance as { error(): string }).error()).toContain('why');
    expect(submitted).toEqual([]);
  });

  it('closes without sending anything when the user cancels', async () => {
    await setup();
    fill('usuario14@example.com', 'cátedra');

    const cancel = Array.from(host.querySelectorAll<HTMLButtonElement>('button')).find(
      button => button.textContent?.trim() === 'Cancelar',
    );
    cancel?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.open()).toBe(false);
    expect(submitted).toEqual([]);
  });

  it('cannot be closed while the request is being sent', async () => {
    await setup();
    fixture.componentRef.setInput('saving', true);
    fixture.detectChanges();

    const drawer = fixture.debugElement.query(By.directive(GenericDrawer))
      .componentInstance as GenericDrawer;
    expect(drawer.dismissable()).toBe(false);

    const cancel = Array.from(host.querySelectorAll<HTMLButtonElement>('button')).find(
      button => button.textContent?.trim() === 'Cancelar',
    );
    expect(cancel?.disabled).toBe(true);
    cancel?.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(true);

    fixture.componentRef.setInput('saving', false);
    fixture.detectChanges();
    expect(drawer.dismissable()).toBe(true);
  });

  it('starts the next request from an empty form after closing', async () => {
    await setup();
    fill('usuario14@example.com', 'cátedra');

    fixture.componentRef.setInput('open', false);
    fixture.detectChanges();
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    submit();

    expect(submitted).toEqual([]);
  });

  it('makes the send button the primary action, with the ghost cancel on its left', async () => {
    await setup();

    const cancel = host.querySelector<HTMLButtonElement>('.request-actions button[type="button"]');
    const send = host.querySelector<HTMLButtonElement>('.request-actions button[type="submit"]');

    expect(send?.classList.contains('tpi-btn-primary')).toBe(true);
    expect(send?.classList.contains('tpi-btn-secondary')).toBe(false);
    expect(cancel?.classList.contains('tpi-btn-ghost')).toBe(true);
    expect(cancel?.compareDocumentPosition(send!)).toBe(Node.DOCUMENT_POSITION_FOLLOWING);
  });

  it('shows the failure the host reports and disables the send button while saving', async () => {
    await setup();
    fixture.componentRef.setInput('errorMessage', 'Ese correo ya está registrado.');
    fixture.componentRef.setInput('saving', true);
    fixture.detectChanges();

    const callout = host.querySelector('generic-callout[tone="danger"]');
    expect(callout?.textContent).toContain('Ese correo ya está registrado.');
    expect(callout?.textContent).toContain('No se pudo enviar la solicitud');
    const send = host.querySelector<HTMLButtonElement>('button[type="submit"]');
    expect(send?.disabled).toBe(true);
    expect(send?.textContent?.trim()).toBe('Enviando…');
  });
});
