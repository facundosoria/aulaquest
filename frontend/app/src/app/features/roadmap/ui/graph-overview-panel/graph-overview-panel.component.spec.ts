import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { GraphOverviewPanelComponent } from './graph-overview-panel.component';

describe('GraphOverviewPanelComponent', () => {
  function render(): ComponentFixture<GraphOverviewPanelComponent> {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(GraphOverviewPanelComponent);
    fixture.componentRef.setInput('kicker', 'Roadmap principal · Todas las comisiones');
    fixture.componentRef.setInput('heading', 'Base de Datos');
    fixture.componentRef.setInput('counts', { nodes: 8, relations: 4, sections: 6 });
    fixture.componentRef.setInput('reviewItems', [
      { id: 's1', kind: 'section', name: 'Unidad vacía', reason: 'empty' },
      { id: 'n1', kind: 'node', name: 'Nodo inicial', reason: 'unconnected' },
    ]);
    fixture.detectChanges();
    return fixture;
  }

  const buttons = (fixture: ComponentFixture<unknown>): HTMLButtonElement[] =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button'));

  it('renders the context, counts, review items and working keyboard shortcuts', () => {
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    const text = host.textContent ?? '';
    for (const value of [
      'Roadmap principal · Todas las comisiones',
      'Base de Datos',
      '8',
      '4',
      '6',
      'Unidad vacía',
      'Nodo inicial',
      'Acercar',
      'Alejar',
      'Ajustar a la vista',
      'Cancelar o deseleccionar',
    ]) {
      expect(text).toContain(value);
    }
    const keys = Array.from(host.querySelectorAll('.shortcuts kbd')).map(el =>
      el.textContent?.trim(),
    );
    expect(keys).toEqual(['+', '-', '0', 'Esc']);
    expect(text).not.toContain('Nuevo nodo');
    expect(text).not.toContain('Enter');
  });

  it('offers «Agregar» on an empty section and «Ver» on an unconnected node', () => {
    const fixture = render();
    const added: string[] = [];
    const selected: unknown[] = [];
    fixture.componentInstance.reviewItemAdd.subscribe(id => added.push(id));
    fixture.componentInstance.reviewItemSelected.subscribe(item => selected.push(item));
    const [add, view] = buttons(fixture);
    expect(add.textContent).toContain('Agregar');
    expect(view.textContent).toContain('Ver');
    add.click();
    view.click();
    expect(added).toEqual(['s1']);
    expect(selected).toEqual([{ id: 'n1', kind: 'node' }]);
  });

  it('hides the review list when there is nothing to review', () => {
    const fixture = render();
    fixture.componentRef.setInput('reviewItems', []);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Para revisar');
  });
});
