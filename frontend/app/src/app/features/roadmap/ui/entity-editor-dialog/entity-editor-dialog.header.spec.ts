import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { NodeType } from '../../data-access/roadmap/roadmap.models';
import { EntityEditorDialogComponent, type EditorKind } from './entity-editor-dialog.component';

describe('EntityEditorDialogComponent — header names the record being edited', () => {
  async function open(
    kind: EditorKind,
    nodeType: NodeType = 'theory',
    isNew = true,
  ): Promise<ComponentFixture<EntityEditorDialogComponent>> {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n()],
    });
    const fixture = TestBed.createComponent(EntityEditorDialogComponent);
    fixture.componentRef.setInput('kind', kind);
    fixture.componentRef.setInput('isNew', isNew);
    fixture.componentRef.setInput('initialNodeType', nodeType);
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  function badge(fixture: ComponentFixture<EntityEditorDialogComponent>): string {
    const el = fixture.nativeElement as HTMLElement;
    return el.querySelector('.editor-head-main generic-badge')?.textContent?.trim() ?? '';
  }

  function trail(fixture: ComponentFixture<EntityEditorDialogComponent>): string[] {
    return fixture.componentInstance.breadcrumbItems().map(item => item.label);
  }

  it('calls a new reading «Contenido», not a challenge node', async () => {
    const fixture = await open('node', 'theory');

    expect(trail(fixture)).toEqual(['Editor de recorrido', 'Contenido']);
    expect(badge(fixture)).toBe('Contenido');
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Nodo de desafío');
  });

  it.each<[NodeType, string]>([
    ['theoretical-challenge', 'Desafío teórico'],
    ['practical-challenge', 'Desafío práctico'],
    ['boss', 'Examen final'],
    ['milestone', 'Hito'],
  ])('calls a %s node «%s»', async (type, label) => {
    const fixture = await open('node', type);

    expect(trail(fixture)).toEqual(['Editor de recorrido', label]);
    expect(badge(fixture)).toBe(label);
  });

  it.each<[EditorKind, string]>([
    ['section', 'Unidad'],
    ['module', 'Subsección'],
    ['attachment', 'Adjunto'],
  ])('calls a %s «%s», not a challenge node', async (kind, label) => {
    const fixture = await open(kind);

    expect(trail(fixture)).toEqual(['Editor de recorrido', label]);
    expect(badge(fixture)).toBe(label);
  });

  it('keeps the unsaved-changes badge once something was typed', async () => {
    // A new node has nothing to compare with; one that already exists does.
    const fixture = await open('node', 'theory', false);

    fixture.componentInstance.title.set('Lectura nueva');
    fixture.detectChanges();

    expect(badge(fixture)).toBe('Cambios sin guardar');
    expect(trail(fixture)).toEqual(['Editor de recorrido', 'Contenido']);
  });
});
