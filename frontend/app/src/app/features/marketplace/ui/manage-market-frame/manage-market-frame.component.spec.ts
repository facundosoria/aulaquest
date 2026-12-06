import { ChangeDetectionStrategy, Component, viewChild } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { elementOf } from '../../../../testing/dom.testing';
import { ManageMarketFrameComponent } from './manage-market-frame.component';

describe('ManageMarketFrameComponent', () => {
  let fixture: ComponentFixture<ManageMarketFrameComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ManageMarketFrameComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(ManageMarketFrameComponent);
    fixture.componentRef.setInput('filtersLabel', 'Filtros');
    fixture.componentRef.setInput('resultsLabel', 'Resultados');
    fixture.detectChanges();
  });

  afterEach(() => TestBed.resetTestingModule());

  function panelButton(label: string): HTMLButtonElement | undefined {
    return Array.from(
      document.body.querySelectorAll<HTMLButtonElement>('.filters-panel button'),
    ).find(button => button.textContent?.trim() === label);
  }

  function open(): void {
    fixture.componentInstance.filtersOpen.set(true);
    fixture.detectChanges();
  }

  it('keeps the filters in a popover, closed until the button is used', () => {
    expect(elementOf(fixture).textContent).toContain('Filtros');
    expect(document.body.querySelector('.filters-panel')).toBeNull();

    open();

    expect(document.body.querySelector('.filters-panel')).not.toBeNull();
  });

  it('shows how many filters are on, and none when there are none', () => {
    expect(elementOf(fixture).querySelector('generic-badge')).toBeNull();

    fixture.componentRef.setInput('activeFilters', 2);
    fixture.detectChanges();

    expect(elementOf(fixture).querySelector('generic-badge')?.textContent?.trim()).toBe('2');
  });

  it('asks to clear the filters only while one is on', () => {
    let cleared = 0;
    fixture.componentInstance.filtersCleared.subscribe(() => cleared++);
    open();
    expect(panelButton('Limpiar filtros')?.disabled).toBe(true);

    fixture.componentRef.setInput('activeFilters', 1);
    fixture.detectChanges();
    panelButton('Limpiar filtros')?.click();

    expect(cleared).toBe(1);
  });

  it('closes the popover with "Listo" and keeps the filters it holds', () => {
    fixture.componentRef.setInput('activeFilters', 1);
    open();

    panelButton('Listo')?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.filtersOpen()).toBe(false);
    expect(elementOf(fixture).querySelector('generic-badge')?.textContent?.trim()).toBe('1');
  });

  it('puts the keyboard on the picked filter when the popover opens (#14228)', async () => {
    const host = TestBed.createComponent(FrameWithRadiosComponent);
    host.detectChanges();

    host.componentInstance.frame().filtersOpen.set(true);
    host.detectChanges();
    await host.whenStable();
    host.detectChanges();

    expect((document.activeElement as HTMLInputElement | null)?.value).toBe('b');
  });
});

/** The frame with a group of radios in its filters, as the screens that use it put them. */
@Component({
  selector: 'app-frame-with-radios',
  imports: [ManageMarketFrameComponent],
  template: `
    <app-manage-market-frame filtersLabel="Filtros" resultsLabel="Resultados">
      <ng-container filters>
        <input type="radio" name="type" value="a" aria-label="A" />
        <input type="radio" name="type" value="b" aria-label="B" checked />
      </ng-container>
    </app-manage-market-frame>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
class FrameWithRadiosComponent {
  readonly frame = viewChild.required(ManageMarketFrameComponent);
}
