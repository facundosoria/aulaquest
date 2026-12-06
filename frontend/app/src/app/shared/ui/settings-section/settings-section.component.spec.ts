import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { SettingsRowComponent } from './settings-row.component';
import { SettingsSectionComponent } from './settings-section.component';

@Component({
  imports: [SettingsSectionComponent, SettingsRowComponent],
  template: `
    <app-settings-section title="Cuenta" description="Datos de acceso">
      <app-settings-row
        label="Correo"
        description="a@b.com"
        status="Segura"
        actionLabel="Cambiar"
        [editable]="true"
        (save)="saved = saved + 1"
      >
        <input editor aria-label="Correo nuevo" />
      </app-settings-row>
      <app-settings-row label="Nombre" actionLabel="Editar" [editable]="true">
        <input editor aria-label="Nombre nuevo" />
      </app-settings-row>
      <app-settings-row
        label="Avisos"
        [switchable]="true"
        [checked]="true"
        error="No se pudo guardar"
        (switchChange)="toggled = $event"
      />
    </app-settings-section>
  `,
})
class Host {
  saved = 0;
  toggled: boolean | null = null;
}

describe('SettingsSectionComponent', () => {
  const setup = (): {
    fixture: ComponentFixture<Host>;
    root: HTMLElement;
    click: (text: string) => void;
  } => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const buttons = (): HTMLButtonElement[] => Array.from(root.querySelectorAll('button'));
    const byText = (text: string): HTMLButtonElement =>
      buttons().find(button => button.textContent?.trim() === text)!;
    const click = (text: string): void => {
      byText(text).click();
      fixture.detectChanges();
    };
    return { fixture, root, click };
  };

  it('shows title, description and the rows with their state', () => {
    const { root } = setup();
    expect(root.querySelector('section')?.getAttribute('aria-label')).toBe('Cuenta');
    expect(root.textContent).toContain('Datos de acceso');
    expect(root.textContent).toContain('a@b.com');
    expect(root.textContent).toContain('Segura');
  });

  it('opens the editor downwards and closes it with Cancelar', () => {
    const { root, click } = setup();
    expect(root.querySelector('[aria-label="Correo nuevo"]')).toBeNull();
    click('Cambiar');
    expect(root.querySelector('[aria-label="Correo nuevo"]')).toBeTruthy();
    click('Cancelar');
    expect(root.querySelector('[aria-label="Correo nuevo"]')).toBeNull();
  });

  it('keeps only one row open at a time', () => {
    const { root, click } = setup();
    click('Cambiar');
    click('Editar');
    expect(root.querySelector('[aria-label="Correo nuevo"]')).toBeNull();
    expect(root.querySelector('[aria-label="Nombre nuevo"]')).toBeTruthy();
  });

  it('emits save from the open editor', () => {
    const { fixture, click } = setup();
    click('Cambiar');
    click('Guardar');
    expect(fixture.componentInstance.saved).toBe(1);
  });

  it('shows the error of a switch row as an alert', () => {
    const { root } = setup();
    expect(root.querySelector('[role="alert"]')?.textContent).toContain('No se pudo guardar');
  });
});
