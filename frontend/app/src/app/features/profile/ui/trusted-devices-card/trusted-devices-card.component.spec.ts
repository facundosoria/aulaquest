import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { TrustedDevice, TrustedDevicesList } from '../../data-access/trusted-devices.api';
import { TrustedDevicesCardComponent } from './trusted-devices-card.component';

const device = (id: string, overrides: Partial<TrustedDevice> = {}): TrustedDevice => ({
  id,
  name: null,
  device: 'Windows',
  browser: 'Chrome',
  ipAddress: '10.0.0.1',
  country: 'Argentina',
  city: 'Córdoba',
  createdAt: '2026-10-01T10:00:00Z',
  lastUsedAt: '2026-10-02T10:00:00Z',
  current: false,
  ...overrides,
});

const LIST: TrustedDevicesList = {
  maxDevices: 5,
  trimmed: 0,
  items: [device('d1', { current: true }), device('d2', { device: 'Android', browser: 'Firefox' })],
};

describe('TrustedDevicesCardComponent', () => {
  let fixture: ComponentFixture<TrustedDevicesCardComponent>;
  let host: HTMLElement;

  function create(list: TrustedDevicesList | null, inputs: Record<string, unknown> = {}): void {
    TestBed.configureTestingModule({
      imports: [TrustedDevicesCardComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(TrustedDevicesCardComponent);
    fixture.componentRef.setInput('list', list);
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  const button = (label: string): HTMLButtonElement | undefined =>
    Array.from(host.querySelectorAll('button')).find(item => item.textContent?.includes(label));

  const click = (label: string): void => {
    button(label)?.click();
    fixture.detectChanges();
  };

  const deviceButton = (index: number): HTMLButtonElement =>
    host.querySelectorAll<HTMLButtonElement>(
      '.device .row-actions generic-button:last-child button',
    )[index];

  const confirmButton = (): HTMLButtonElement =>
    Array.from(host.querySelectorAll<HTMLButtonElement>('generic-confirm-modal footer button')).at(
      -1,
    )!;

  const renameButton = (id: string): HTMLButtonElement =>
    host.querySelector<HTMLButtonElement>(`[data-rename="${id}"] button`)!;

  const field = (): HTMLInputElement => host.querySelector<HTMLInputElement>('form.edit input')!;

  const typeName = (value: string): void => {
    field().value = value;
    field().dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };

  const submitName = (): void => {
    host.querySelector('form.edit')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.resetTestingModule();
  });

  it('shows a spinner while the first read is pending', () => {
    create(null);

    expect(host.querySelector('generic-spinner')).not.toBeNull();
    expect(host.querySelector('[aria-busy="true"]')).not.toBeNull();
  });

  it('offers a retry when the first read failed', () => {
    create(null, { loadFailed: true });
    const retry = vi.fn();
    fixture.componentInstance.retry.subscribe(retry);

    click('Reintentar');

    expect(host.textContent).toContain('No pudimos cargar tus dispositivos');
    expect(retry).toHaveBeenCalledOnce();
  });

  it('lists the devices, marks this one and states the maximum', () => {
    create(LIST);

    expect(host.querySelectorAll('.device')).toHaveLength(2);
    expect(host.textContent).toContain('Este dispositivo');
    expect(host.textContent).toContain('Android · Firefox');
    expect(host.textContent).toContain('Máximo 5 dispositivos');
    expect(host.querySelector('.srow.stacked')).not.toBeNull();
  });

  it('shows the plain empty text, with no bulk action nor maximum, when there are no devices', () => {
    create({ maxDevices: 5, trimmed: 0, items: [] });

    expect(host.textContent).toContain('No tenés dispositivos de confianza');
    expect(host.textContent).not.toContain('Máximo');
    expect(host.querySelector('.srow.stacked')).toBeNull();
    expect(button('Revocar todos')).toBeUndefined();
  });

  it('says the administrator turned the function off', () => {
    create({ maxDevices: 0, trimmed: 0, items: [] });

    expect(host.textContent).toContain('desactivada por el administrador');
    expect(host.textContent).not.toContain('Máximo');
  });

  it('explains how many old devices were removed when the maximum went down', () => {
    create({ maxDevices: 2, trimmed: 3, items: LIST.items });

    expect(host.textContent).toContain('Se quitaron 3 dispositivos antiguos');
    expect(host.textContent).toContain('ahora es 2');
  });

  it('asks before revoking one device and emits only after confirming', () => {
    create(LIST);
    const revoked = vi.fn();
    fixture.componentInstance.revokeOne.subscribe(revoked);

    deviceButton(1).click();
    fixture.detectChanges();

    expect(revoked).not.toHaveBeenCalled();
    expect(host.textContent).toContain('¿Revocar este dispositivo?');
    expect(host.textContent).toContain('Android · Firefox');

    click('Cancelar');
    expect(revoked).not.toHaveBeenCalled();

    deviceButton(1).click();
    fixture.detectChanges();
    confirmButton().click();
    fixture.detectChanges();

    expect(revoked).toHaveBeenCalledWith(expect.objectContaining({ id: 'd2' }));
  });

  it('asks before revoking all, counting them and including this device', () => {
    create(LIST);
    const revokedAll = vi.fn();
    fixture.componentInstance.revokeAll.subscribe(revokedAll);

    click('Revocar todos');

    expect(revokedAll).not.toHaveBeenCalled();
    expect(host.textContent).toContain('¿Revocar todos los dispositivos?');
    expect(host.textContent).toContain('2 dispositivos de confianza, incluido este equipo');

    confirmButton().click();
    fixture.detectChanges();

    expect(revokedAll).toHaveBeenCalledOnce();
  });

  it('uses the same single paragraph when the device to revoke is the current one', () => {
    create(LIST);

    deviceButton(0).click();
    fixture.detectChanges();

    const body = host.querySelectorAll('generic-confirm-modal p');
    expect(body).toHaveLength(1);
    expect(host.textContent).toContain('te vamos a pedir el código de verificación');
  });

  it('uses the singular when one device is trimmed or the only one is revoked', () => {
    create({ maxDevices: 1, trimmed: 1, items: [device('d1', { current: true })] });
    expect(host.textContent).toContain('Se quitó 1 dispositivo antiguo');

    click('Revocar todos');
    expect(host.textContent).toContain('tu único dispositivo de confianza');
  });

  it('blocks revoking while a request is running', () => {
    create(LIST, { busy: true });

    expect(button('Revocar todos')?.disabled).toBe(true);
    expect(deviceButton(0).disabled).toBe(true);
  });

  const detailsTrigger = (row: number): HTMLButtonElement =>
    host.querySelectorAll<HTMLButtonElement>('.device generic-popover button')[row];

  const openDetails = async (row: number): Promise<string> => {
    detailsTrigger(row).click();
    fixture.detectChanges();
    await fixture.whenStable();
    return document.body.querySelector('[role="dialog"]')?.textContent ?? '';
  };

  const named = (): TrustedDevicesList => ({
    maxDevices: 5,
    trimmed: 0,
    items: [
      device('d1', { name: 'Notebook de casa' }),
      device('d2', { device: 'Android', browser: 'Firefox', city: null, country: null }),
    ],
  });

  it('keeps the title, the badge and the actions in the row and the facts in a popover', () => {
    create(LIST);
    const row = host.querySelectorAll('.device')[0];

    expect(row.querySelector('strong')?.textContent).toBe('Windows · Chrome');
    expect(row.textContent).toContain('Este dispositivo');
    expect(row.textContent).toContain('Renombrar');
    expect(row.textContent).toContain('Revocar');
    expect(row.textContent).not.toContain('Agregado el');
    expect(row.textContent).not.toContain('Último ingreso');
  });

  it('labels the details button with the device name, and the custom name wins', () => {
    create(named());

    expect(detailsTrigger(0).getAttribute('aria-label')).toBe('Detalles de Notebook de casa');
    expect(detailsTrigger(1).getAttribute('aria-label')).toBe('Detalles de Android · Firefox');
    expect(detailsTrigger(0).tagName).toBe('BUTTON');
  });

  it('puts the custom name in the title and the system and browser inside the popover', async () => {
    create(named());

    expect(host.querySelectorAll('.device')[0].querySelector('strong')?.textContent).toBe(
      'Notebook de casa',
    );
    const text = await openDetails(0);

    expect(text).toContain('Windows · Chrome');
    expect(text).toContain('Agregado el');
    expect(text).toContain('Último ingreso');
    expect(text).toContain('Córdoba, Argentina');
    expect(text).toContain('IP: 10.0.0.1');
    expect(text).not.toMatch(/[·]\s*(IP|$)/);
    expect(document.body.querySelector('[role="dialog"] time')?.getAttribute('datetime')).toBe(
      '2026-10-02T10:00:00Z',
    );
  });

  it('without a custom name the popover only has the dates and the ip', async () => {
    create(named());

    const text = await openDetails(1);

    expect(text).not.toContain('Android · Firefox');
    expect(text).toContain('Agregado el');
    expect(text).toContain('Último ingreso');
    expect(text).toContain('IP: 10.0.0.1');
    expect(text).not.toContain('Córdoba');
    expect(text).not.toContain('·');
  });

  it('closes the popover with Escape', async () => {
    create(named());
    await openDetails(0);
    expect(document.body.querySelector('[role="dialog"]')).not.toBeNull();

    document.activeElement?.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }),
    );
    fixture.detectChanges();
    await fixture.whenStable();

    expect(document.body.querySelector('[role="dialog"]')).toBeNull();
  });

  it('opens the editor in the same row, prefilled, without a modal', () => {
    create({ maxDevices: 5, trimmed: 0, items: [device('d1', { name: 'Notebook de casa' })] });

    renameButton('d1').click();
    fixture.detectChanges();

    expect(field().value).toBe('Notebook de casa');
    expect(host.textContent).toContain('Nombre del dispositivo');
    expect(host.querySelector('.device form.edit')).not.toBeNull();
    expect(host.querySelector('[role="alertdialog"]')).toBeNull();
    expect(field().getAttribute('maxlength')).toBe('40');
  });

  it('puts the ghost cancel on the left of the primary save in the row editor', () => {
    create(LIST);
    renameButton('d2').click();
    fixture.detectChanges();

    const actions = Array.from(host.querySelectorAll<HTMLButtonElement>('.edit-actions button'));
    const save = actions.find(item => item.textContent?.includes('Guardar'));
    const cancel = actions.find(item => item.textContent?.includes('Cancelar'));

    expect(actions).toHaveLength(2);
    expect(save?.classList.contains('tpi-btn-primary')).toBe(true);
    expect(cancel?.classList.contains('tpi-btn-ghost')).toBe(true);
    expect(cancel?.compareDocumentPosition(save!)).toBe(Node.DOCUMENT_POSITION_FOLLOWING);
  });

  it('gives the rename button an accessible name with the device', () => {
    create({ maxDevices: 5, trimmed: 0, items: [device('d1', { name: 'Notebook de casa' })] });

    expect(renameButton('d1').textContent).toContain('Renombrar');
    expect(renameButton('d1').textContent).toContain('Notebook de casa');
  });

  it('emits the trimmed name when saving', () => {
    create(LIST);
    const renamed = vi.fn();
    fixture.componentInstance.rename.subscribe(renamed);
    renameButton('d2').click();
    fixture.detectChanges();

    typeName('  Notebook de casa  ');
    submitName();

    expect(renamed).toHaveBeenCalledWith({
      device: LIST.items[1],
      name: 'Notebook de casa',
    });
  });

  it('emits a null name when saving an empty or blank field', () => {
    const OLD = device('d1', { name: 'Viejo' });
    create({ maxDevices: 5, trimmed: 0, items: [OLD] });
    const renamed = vi.fn();
    fixture.componentInstance.rename.subscribe(renamed);
    renameButton('d1').click();
    fixture.detectChanges();

    typeName('   ');
    submitName();

    expect(renamed).toHaveBeenCalledWith({
      device: OLD,
      name: null,
    });
  });

  it('does not emit a name longer than 40 characters and says why', () => {
    create(LIST);
    const renamed = vi.fn();
    fixture.componentInstance.rename.subscribe(renamed);
    renameButton('d2').click();
    fixture.detectChanges();

    typeName('a'.repeat(41));
    submitName();

    expect(renamed).not.toHaveBeenCalled();
    expect(host.textContent).toContain('hasta 40 caracteres');
  });

  it('shows the validation error the backend returned next to the field', () => {
    create(LIST, { renameError: 'profile.trustedDevices.nameInvalid' });
    renameButton('d2').click();
    fixture.detectChanges();

    expect(host.textContent).toContain('Ese nombre no es válido');
  });

  it('cancels with the button and with Escape, emitting nothing', () => {
    create(LIST);
    const renamed = vi.fn();
    fixture.componentInstance.rename.subscribe(renamed);

    renameButton('d2').click();
    fixture.detectChanges();
    click('Cancelar');
    expect(host.querySelector('form.edit')).toBeNull();

    renameButton('d2').click();
    fixture.detectChanges();
    field().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(host.querySelector('form.edit')).toBeNull();
    expect(renamed).not.toHaveBeenCalled();
  });

  it('disables the editor and swaps the button text while saving', () => {
    create(LIST, { renameBusy: true });
    fixture.componentRef.setInput('editingId', 'd2');
    fixture.detectChanges();

    expect(host.textContent).toContain('Guardando…');
    const buttons = Array.from(host.querySelectorAll<HTMLButtonElement>('form.edit button'));
    expect(buttons.every(item => item.disabled)).toBe(true);
    expect(deviceButton(0).disabled).toBe(true);
  });

  it('puts the focus on the field when the editor opens and back on the button when it closes', async () => {
    create(LIST);
    document.body.appendChild(host);

    renameButton('d2').click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(document.activeElement).toBe(field());

    click('Cancelar');
    await fixture.whenStable();
    expect(document.activeElement).toBe(renameButton('d2'));

    host.remove();
  });
});
