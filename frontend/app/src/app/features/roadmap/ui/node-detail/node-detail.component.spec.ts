import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { NodeDetail } from '../../data-access/roadmap/roadmap.models';
import { NodeDetailComponent } from './node-detail.component';

describe('NodeDetailComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ providers: [provideSpanishI18n()] }));

  function render(detail: NodeDetail): string {
    const fixture: ComponentFixture<NodeDetailComponent> =
      TestBed.createComponent(NodeDetailComponent);
    fixture.componentRef.setInput('detail', detail);
    fixture.detectChanges();
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  const unlocked: NodeDetail = {
    id: 'n-1',
    status: 'unlocked',
    title: 'Variables y tipos',
    type: 'theory',
    isMandatory: true,
    readByMe: false,
  };

  it('writes the title and a pending status in text (CA1, CA3)', () => {
    const text = render(unlocked);

    expect(text).toContain('Variables y tipos');
    expect(text).toContain('Pendiente');
    expect(text).toContain('Obligatorio');
    expect(text).not.toContain('Leído');
  });

  it('writes "Leído" once the student marked it', () => {
    const text = render({ ...unlocked, readByMe: true });

    expect(text).toContain('Leído');
    expect(text).not.toContain('Pendiente');
  });

  it('shows the material name without its extension or copy suffix', () => {
    const text = render({
      ...unlocked,
      title: 'TUP_4C_MSII_GUIA_U1_Agile_HistoriaUsuarios (4).pdf',
    });

    expect(text).toContain('TUP_4C_MSII_GUIA_U1_Agile_HistoriaUsuarios');
    expect(text).not.toContain('(4).pdf');
  });

  it('only says the node exists when it is locked (CA2)', () => {
    const text = render({ id: 'n-1', status: 'locked' });

    expect(text).toContain('Este contenido existe, pero está bloqueado.');
    expect(text).not.toContain('Título');
  });
});
