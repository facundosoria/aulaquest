import { Component, input, output } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { RepositorySelectionDrawerComponent } from './repository-selection-drawer.component';
import { RepositorySelectionPageComponent } from './repository-selection-page.component';

/** Stands in for the real panel, which needs the whole repository data layer. */
@Component({
  selector: 'app-repository-selection-page',
  template: '',
  providers: [{ provide: RepositorySelectionPageComponent, useExisting: PanelStub }],
})
class PanelStub {
  readonly embedded = input(false);
  readonly sectionId = input<string>();
  readonly cohortId = input<string>();
  readonly nodeUnitId = input<string>();
  readonly finished = output<void>();
  readonly requestClose = vi.fn();
}

describe('RepositorySelectionDrawerComponent', () => {
  let fixture: ComponentFixture<RepositorySelectionDrawerComponent>;

  function panel(): PanelStub {
    return fixture.debugElement.query(By.directive(PanelStub)).componentInstance as PanelStub;
  }

  beforeEach(async () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    TestBed.overrideComponent(RepositorySelectionDrawerComponent, {
      remove: { imports: [RepositorySelectionPageComponent] },
      add: { imports: [PanelStub] },
    });
    fixture = TestBed.createComponent(RepositorySelectionDrawerComponent);
    fixture.componentRef.setInput('sectionId', 'section-1');
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();
    await fixture.whenStable();
  });

  afterEach(() => fixture.destroy());

  it('hosts the panel in embedded mode with the section and the course', () => {
    const stub = panel();

    expect(stub.embedded()).toBe(true);
    expect(stub.sectionId()).toBe('section-1');
    expect(stub.cohortId()).toBe('cohort-1');
  });

  it('lets the panel decide when the drawer is asked to close', () => {
    const finished = vi.fn();
    fixture.componentInstance.finished.subscribe(finished);

    fixture.componentInstance.requestClose();

    expect(panel().requestClose).toHaveBeenCalledOnce();
    expect(finished).not.toHaveBeenCalled();
  });

  it('says finished once the panel is done', () => {
    const finished = vi.fn();
    fixture.componentInstance.finished.subscribe(finished);

    panel().finished.emit();

    expect(finished).toHaveBeenCalledOnce();
  });
});
