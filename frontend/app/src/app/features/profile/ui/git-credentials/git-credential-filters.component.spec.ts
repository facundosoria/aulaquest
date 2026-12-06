import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { GitCredentialFiltersComponent } from './git-credential-filters.component';

describe('GitCredentialFiltersComponent', () => {
  let fixture: ComponentFixture<GitCredentialFiltersComponent>;
  let component: GitCredentialFiltersComponent;

  function setup(
    inputs: Partial<{
      status: string;
      mode: string;
      challenge: string;
      group: string;
      hasActiveFilters: boolean;
    }> = {},
  ): void {
    TestBed.configureTestingModule({
      imports: [GitCredentialFiltersComponent],
      providers: [provideSpanishI18n()],
    });

    fixture = TestBed.createComponent(GitCredentialFiltersComponent);
    component = fixture.componentInstance;

    if (inputs.status !== undefined) {
      fixture.componentRef.setInput('status', inputs.status);
    }
    if (inputs.mode !== undefined) {
      fixture.componentRef.setInput('mode', inputs.mode);
    }
    if (inputs.challenge !== undefined) {
      fixture.componentRef.setInput('challenge', inputs.challenge);
    }
    if (inputs.group !== undefined) {
      fixture.componentRef.setInput('group', inputs.group);
    }
    if (inputs.hasActiveFilters !== undefined) {
      fixture.componentRef.setInput('hasActiveFilters', inputs.hasActiveFilters);
    }

    fixture.detectChanges();
  }

  it('renders the popover trigger button with filters label', () => {
    setup();
    const host = fixture.nativeElement as HTMLElement;
    const trigger = host.querySelector('.filters-trigger');
    expect(trigger).not.toBeNull();
    expect(trigger?.textContent).toContain('Filtros');
  });

  it('opens the popover and renders filters controls', () => {
    setup();
    component.open.set(true);
    fixture.detectChanges();

    const panel = document.querySelector('.filters-panel');
    expect(panel).not.toBeNull();
    expect(panel?.querySelectorAll('generic-select').length).toBe(4);
    expect(panel?.querySelector('app-git-group-picker')).not.toBeNull();
  });

  it('shows clear filters button only when hasActiveFilters is true and emits clear on click', () => {
    setup({ hasActiveFilters: false });
    component.open.set(true);
    fixture.detectChanges();

    let panel = document.querySelector('.filters-panel');
    expect(panel?.querySelector('.filters-actions')).toBeNull();

    fixture.componentRef.setInput('hasActiveFilters', true);
    fixture.detectChanges();

    panel = document.querySelector('.filters-panel');
    const clearBtn = panel
      ? panel.querySelector<HTMLElement>('.filters-actions generic-button')
      : null;
    expect(clearBtn).not.toBeNull();

    let cleared = false;
    component.clear.subscribe(() => {
      cleared = true;
    });

    clearBtn!.click();
    expect(cleared).toBe(true);
  });
});
