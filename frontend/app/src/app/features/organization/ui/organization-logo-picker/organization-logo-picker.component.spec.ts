import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { OrganizationLogoPickerComponent } from './organization-logo-picker.component';

describe('OrganizationLogoPickerComponent', () => {
  let fixture: ComponentFixture<OrganizationLogoPickerComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [OrganizationLogoPickerComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(OrganizationLogoPickerComponent);
    fixture.componentRef.setInput('name', 'Engineering');
    fixture.detectChanges();
  });

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => root().textContent ?? '';
  const removeButton = (): HTMLElement | null =>
    Array.from(root().querySelectorAll<HTMLElement>('generic-button')).find(b =>
      b.textContent?.includes('Quitar'),
    ) ?? null;

  it('offers to choose a logo and no removal while there is none', () => {
    expect(text()).toContain('Elegir logo');
    expect(removeButton()).toBeNull();
  });

  it('offers to replace and remove once there is a logo', () => {
    fixture.componentRef.setInput('logoUrl', '/api/users/public/organizations/eng/logo/1');
    fixture.detectChanges();

    expect(text()).toContain('Reemplazar logo');
    expect(removeButton()).not.toBeNull();
    expect(root().querySelector('img.organization-logo')?.getAttribute('src')).toBe(
      '/api/users/public/organizations/eng/logo/1',
    );
  });

  it('names the field "Logo" with a help beside it, and no loose lines of text below', () => {
    const row = root().querySelector('.title-row');

    expect(row?.querySelector('.title')?.textContent?.trim()).toBe('Logo');
    expect(row?.querySelector('app-help-hint')).not.toBeNull();
    expect(root().querySelector('.hint')).toBeNull();
    expect(root().querySelector('.note')).toBeNull();
  });

  it('explains the format and size in the help, and adds the note of the page when given', () => {
    const steps = (): readonly string[] =>
      (
        fixture.debugElement.query(By.directive(HelpHintComponent))
          .componentInstance as HelpHintComponent
      ).steps();

    expect(steps()).toEqual([
      'Opcional. Imagen JPG, PNG o WebP de hasta 20 MB; se reduce antes de subirla.',
    ]);

    fixture.componentRef.setInput('savedNote', 'organization.platform.brand.logoSavedHint');
    fixture.detectChanges();

    expect(steps()).toEqual([
      'Opcional. Imagen JPG, PNG o WebP de hasta 20 MB; se reduce antes de subirla.',
      'El logo se guarda al instante: Cancelar no lo revierte.',
    ]);
  });

  it('shows the preview first, then the actions with "Reemplazar" at the far right', () => {
    fixture.componentRef.setInput('logoUrl', '/logo/1');
    fixture.detectChanges();
    const preview = root().querySelector('app-organization-brand-preview')!;
    const actions = root().querySelector('.actions')!;

    expect(
      preview.compareDocumentPosition(actions) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    const order = Array.from(actions.children).map(child => child.tagName.toLowerCase());
    expect(order).toEqual(['generic-button', 'generic-import-button']);
  });

  it('emits the picked file', () => {
    const picked: File[] = [];
    fixture.componentInstance.fileSelected.subscribe(f => picked.push(f));
    const file = new File(['x'], 'logo.png', { type: 'image/png' });

    (fixture.componentInstance as unknown as { pick: (files: File[]) => void }).pick([file]);

    expect(picked).toEqual([file]);
  });

  it('emits removal', () => {
    fixture.componentRef.setInput('logoUrl', '/logo/1');
    fixture.detectChanges();
    let removed = 0;
    fixture.componentInstance.removed.subscribe(() => removed++);

    removeButton()?.dispatchEvent(new Event('click', { bubbles: true }));

    expect(removed).toBe(1);
  });

  it('swaps the label, disables the picker and hides removal while uploading', () => {
    fixture.componentRef.setInput('logoUrl', '/logo/1');
    fixture.componentRef.setInput('uploading', true);
    fixture.detectChanges();

    expect(text()).toContain('Subiendo logo');
    expect(removeButton()).toBeNull();
    expect(root().querySelector<HTMLInputElement>('generic-import-button input')?.disabled).toBe(
      true,
    );
  });

  it('announces the upload and its completion in a live region', () => {
    const live = (): string =>
      root().querySelector('[role="status"].tpi-sr-only')?.textContent ?? '';
    fixture.componentRef.setInput('uploading', true);
    fixture.detectChanges();
    expect(live()).toContain('Subiendo logo');

    fixture.componentRef.setInput('logoUrl', '/logo/2');
    fixture.componentRef.setInput('uploading', false);
    fixture.detectChanges();
    expect(live()).toContain('El logo quedó actualizado');
  });

  it('announces a ready logo instead of an update while the organization is not created yet', () => {
    fixture.componentRef.setInput('deferred', true);
    fixture.componentRef.setInput('uploading', true);
    fixture.detectChanges();
    fixture.componentRef.setInput('logoUrl', 'blob:logo');
    fixture.componentRef.setInput('uploading', false);
    fixture.detectChanges();

    const live = root().querySelector('[role="status"].tpi-sr-only')?.textContent ?? '';
    expect(live).toContain('El logo está listo');
    expect(live).not.toContain('quedó actualizado');
  });

  it('announces a removal, not an update, when the change leaves no logo', () => {
    const live = (): string =>
      root().querySelector('[role="status"].tpi-sr-only')?.textContent ?? '';
    fixture.componentRef.setInput('logoUrl', '/logo/1');
    fixture.componentRef.setInput('uploading', true);
    fixture.detectChanges();
    fixture.componentRef.setInput('logoUrl', '');
    fixture.componentRef.setInput('uploading', false);
    fixture.detectChanges();

    expect(live()).toContain('El logo se quitó');
    expect(live()).not.toContain('quedó actualizado');
  });

  it('announces a removal when the logo goes from set to empty without an upload', () => {
    fixture.componentRef.setInput('logoUrl', '/logo/1');
    fixture.detectChanges();
    fixture.componentRef.setInput('logoUrl', '');
    fixture.detectChanges();

    expect(root().querySelector('[role="status"].tpi-sr-only')?.textContent).toContain(
      'El logo se quitó',
    );
  });

  it('does not announce completion when the upload failed', () => {
    fixture.componentRef.setInput('uploading', true);
    fixture.detectChanges();
    fixture.componentRef.setInput('error', 'organization.platform.brand.logoErrorFailed');
    fixture.componentRef.setInput('uploading', false);
    fixture.detectChanges();

    expect(root().querySelector('[role="status"].tpi-sr-only')?.textContent).not.toContain(
      'quedó actualizado',
    );
  });

  it('shows the error in a danger callout', () => {
    fixture.componentRef.setInput('error', 'organization.platform.brand.logoErrorType');
    fixture.detectChanges();

    const alert = root().querySelector('[role="alert"]');
    expect(alert?.textContent).toContain('JPG, PNG o WebP');
  });
});
