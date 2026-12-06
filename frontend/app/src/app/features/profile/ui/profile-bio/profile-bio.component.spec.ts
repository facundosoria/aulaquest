import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ProfileBioComponent } from './profile-bio.component';

describe('ProfileBioComponent', () => {
  let fixture: ComponentFixture<ProfileBioComponent>;
  let saved: string[];

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent ?? '';
  const buttonWith = (label: string): HTMLButtonElement | undefined =>
    Array.from(host().querySelectorAll('button')).find(button =>
      button.textContent?.includes(label),
    );

  function render(inputs: Record<string, unknown> = {}): void {
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ProfileBioComponent],
      providers: [
        provideFakeI18n({
          'profile.bio.empty': 'Sin descripción',
          'profile.bio.add': 'Agregar descripción',
          'profile.bio.edit': 'Editar descripción',
          'profile.bio.save': 'Guardar',
          'profile.bio.cancel': 'Cancelar',
          'profile.bio.more': 'Ver más',
          'profile.bio.label': 'Tu descripción',
        }),
      ],
    });
    fixture = TestBed.createComponent(ProfileBioComponent);
    saved = [];
    fixture.componentInstance.save.subscribe(value => saved.push(value));
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('invites to add a description when there is none', () => {
    render();

    expect(text()).toContain('Sin descripción');
    expect(buttonWith('Agregar descripción')).toBeDefined();
  });

  it('opens the editor with the saved text and emits the trimmed draft', () => {
    render({ description: 'Me gusta Angular' });

    buttonWith('Editar descripción')?.click();
    fixture.detectChanges();

    const field = host().querySelector('textarea');
    expect(field?.value).toBe('Me gusta Angular');

    field!.value = '  Me gusta Angular y Java  ';
    field!.dispatchEvent(new Event('input'));
    host().querySelector('form')?.dispatchEvent(new Event('submit'));

    expect(saved).toEqual(['Me gusta Angular y Java']);
  });

  it('closes the editor on cancel without saving', () => {
    render({ description: 'Hola' });

    buttonWith('Editar descripción')?.click();
    fixture.detectChanges();
    buttonWith('Cancelar')?.click();
    fixture.detectChanges();

    expect(host().querySelector('textarea')).toBeNull();
    expect(fixture.componentInstance.editing()).toBe(false);
    expect(saved).toEqual([]);
  });

  it('shows the save error under the field', () => {
    render({ description: 'Hola', editing: true, error: 'No pudimos guardar' });

    expect(text()).toContain('No pudimos guardar');
  });

  it('offers "Ver más" only when the clamp hides part of the bio', () => {
    render({ description: 'Una descripción larga' });
    expect(buttonWith('Ver más')).toBeUndefined();

    // jsdom has no layout: fake a paragraph taller than its two clamped lines.
    const paragraph = host().querySelector<HTMLElement>('.bio-text')!;
    Object.defineProperty(paragraph, 'scrollHeight', { value: 96 });
    Object.defineProperty(paragraph, 'clientHeight', { value: 48 });
    window.dispatchEvent(new Event('resize'));
    fixture.detectChanges();

    expect(buttonWith('Ver más')).toBeDefined();
  });
});
