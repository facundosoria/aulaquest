import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { OrganizationScopedStorageService } from './organization-scoped-storage.service';
import { resetOnOrganizationScopeChange } from './organization-scope-reset';

describe('resetOnOrganizationScopeChange', () => {
  const setup = () => {
    const scope = signal('tpi:o:org-a:u:ana:');
    const reset = vi.fn();

    @Component({ selector: 'app-scope-probe', template: '' })
    class ScopeProbeComponent {
      constructor() {
        resetOnOrganizationScopeChange(reset);
      }
    }

    TestBed.configureTestingModule({
      providers: [
        { provide: OrganizationScopedStorageService, useValue: { scope: scope.asReadonly() } },
      ],
    });
    const fixture = TestBed.createComponent(ScopeProbeComponent);
    fixture.detectChanges();
    return { scope, reset, fixture };
  };

  it('does not reset on the first value', () => {
    const { reset } = setup();
    expect(reset).not.toHaveBeenCalled();
  });

  it('resets once when the organization changes', () => {
    const { scope, reset, fixture } = setup();
    scope.set('tpi:o:org-b:u:ana:');
    fixture.detectChanges();
    TestBed.tick();
    expect(reset).toHaveBeenCalledTimes(1);
  });

  it('resets when the account changes inside the same organization', () => {
    const { scope, reset, fixture } = setup();
    scope.set('tpi:o:org-a:u:luis:');
    fixture.detectChanges();
    TestBed.tick();
    expect(reset).toHaveBeenCalledTimes(1);
  });

  it('does not reset when the same scope is set again', () => {
    const { scope, reset, fixture } = setup();
    scope.set('tpi:o:org-a:u:ana:');
    fixture.detectChanges();
    TestBed.tick();
    expect(reset).not.toHaveBeenCalled();
  });
});
