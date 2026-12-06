import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { describe, expect, it } from 'vitest';

import { GenericBadge } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { BadgeCatalog } from '../../data-access/badges/badges.models';
import { GENERIC_ICONS } from '../badge-icons/generic-icons';
import { BadgeCatalogCardComponent } from './badge-catalog-card.component';

const SYSTEM_BADGE: BadgeCatalog = {
  badgeId: 'b-1',
  code: 'FIRST_STEPS',
  name: 'Primeros pasos',
  description: 'Completaste tu primer nodo obligatorio.',
  type: 'CROSS_CUTTING',
  origin: 'SYSTEM',
  criterion: 'SPECIFIC_MANDATORY_NODE',
};

const TEACHER_BADGE: BadgeCatalog = {
  badgeId: 'b-2',
  code: 'GENERIC_STAR',
  name: 'Coleccionista',
  description: 'Insignia por nodo — se otorga al completar el nodo elegido.',
  type: 'PER_NODE',
  origin: 'TEACHER',
  nodeId: 'n-1',
};

describe('BadgeCatalogCardComponent', () => {
  function render(
    badge: BadgeCatalog,
    canManage: boolean,
  ): { fixture: ComponentFixture<BadgeCatalogCardComponent>; el: HTMLElement } {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(BadgeCatalogCardComponent);
    fixture.componentRef.setInput('badge', badge);
    fixture.componentRef.setInput('pixelIcon', GENERIC_ICONS['generic_star']);
    fixture.componentRef.setInput('canManage', canManage);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it("names the type and the origin in the teacher's words, not the backend's", () => {
    const { el } = render(TEACHER_BADGE, true);
    // Only the tags: the description is the badge's own text and may say "por nodo" in lower case.
    const tags = [...el.querySelectorAll('generic-badge')].map(b => b.textContent?.trim() ?? '');
    expect(tags).toContain('Nodos y tiempos');
    expect(tags).toContain('Del curso');
    expect(tags).not.toContain('Por nodo');
  });

  it('says which node earns a badge of a node when the name of the node is known', () => {
    const { fixture, el } = render(TEACHER_BADGE, true);
    expect(el.querySelector('.description')?.textContent).toContain('nodo elegido');

    fixture.componentRef.setInput('node', { name: 'Variables y tipos', unit: 'Unidad 1' });
    fixture.detectChanges();

    const text = el.querySelector('.description')?.textContent ?? '';
    expect(text).toContain('Variables y tipos');
    expect(text).toContain('Unidad 1');
    expect(text).not.toContain('nodo elegido');
  });

  it('explains what each tag means', () => {
    const { fixture } = render(TEACHER_BADGE, true);
    // The kit keeps the explanation out of the text (it shows on hover and focus): read the input.
    const explanations = fixture.debugElement
      .queryAll(By.directive(GenericBadge))
      .map(badge => (badge.componentInstance as GenericBadge).explanation());
    expect(explanations).toContain(
      'Se gana por los nodos que completa: uno concreto, uno opcional, ser el primero o una sección en un día.',
    );
    expect(explanations).toContain(
      'La creó el equipo docente de este curso. Se puede editar y eliminar.',
    );
  });

  it('opens the detail when the title is clicked, whoever looks', () => {
    for (const canManage of [true, false]) {
      TestBed.resetTestingModule();
      const { fixture, el } = render(TEACHER_BADGE, canManage);
      const emitted: BadgeCatalog[] = [];
      fixture.componentInstance.open.subscribe(b => emitted.push(b));

      el.querySelector<HTMLElement>('button.open')!.click();

      expect(emitted).toEqual([TEACHER_BADGE]);
    }
  });

  it('names the card button with the badge it opens', () => {
    const { el } = render(TEACHER_BADGE, true);

    expect(el.querySelector('button.open')?.getAttribute('aria-label')).toContain(
      'Ver el detalle de',
    );
  });

  it('offers a teacher to hide a system badge and tells the parent when asked', () => {
    const { fixture, el } = render(SYSTEM_BADGE, true);
    const emitted: BadgeCatalog[] = [];
    fixture.componentInstance.toggleHidden.subscribe(b => emitted.push(b));

    expect(el.querySelector('.catalog-card-hide')?.textContent).toContain('Ocultar');
    el.querySelector<HTMLElement>('.catalog-card-hide button')!.click();

    expect(emitted).toEqual([SYSTEM_BADGE]);
  });

  it('marks a hidden system badge and offers to show it again', () => {
    const { el } = render({ ...SYSTEM_BADGE, hidden: true }, true);

    expect(el.querySelector('.catalog-card-hide')?.textContent).toContain('Volver a mostrar');
    expect(el.textContent).toContain('Oculta');
  });

  it('offers no way to hide a badge to someone who cannot manage the catalog', () => {
    const { el } = render(SYSTEM_BADGE, false);

    expect(el.querySelector('.catalog-card-hide')).toBeNull();
  });

  it('marks a system badge as such and offers no edit or delete on it, even to a teacher', () => {
    const { fixture, el } = render(SYSTEM_BADGE, true);
    const explanations = fixture.debugElement
      .queryAll(By.directive(GenericBadge))
      .map(badge => (badge.componentInstance as GenericBadge).explanation());
    expect(explanations.join(' ')).toContain('No se puede editar ni eliminar.');
    expect(el.textContent).toContain('De la plataforma');
    expect(el.textContent).toContain('Nodos y tiempos');
    expect(el.querySelectorAll('.catalog-card-edit')).toHaveLength(0);
    expect(el.querySelectorAll('.catalog-card-delete')).toHaveLength(0);
  });

  it('is labelled by its own name so a screen reader announces one article per badge', () => {
    const { el } = render(TEACHER_BADGE, true);
    const article = el.querySelector('article');
    const labelledBy = article?.getAttribute('aria-labelledby');
    expect(labelledBy).toBe('badge-title-b-2');
    expect(el.querySelector(`#${labelledBy}`)?.textContent).toContain('Coleccionista');
  });

  it('emits the badge when a teacher edits or removes their own', () => {
    const { fixture, el } = render(TEACHER_BADGE, true);
    const edited: BadgeCatalog[] = [];
    const removed: BadgeCatalog[] = [];
    fixture.componentInstance.edit.subscribe(b => edited.push(b));
    fixture.componentInstance.remove.subscribe(b => removed.push(b));

    el.querySelector<HTMLButtonElement>('.catalog-card-edit button')?.click();
    el.querySelector<HTMLButtonElement>('.catalog-card-delete button')?.click();

    expect(edited).toEqual([TEACHER_BADGE]);
    expect(removed).toEqual([TEACHER_BADGE]);
  });

  it('shows no actions to someone who cannot manage the catalog', () => {
    const { el } = render(TEACHER_BADGE, false);
    expect(el.querySelectorAll('.catalog-card-edit, .catalog-card-delete')).toHaveLength(0);
  });
});
