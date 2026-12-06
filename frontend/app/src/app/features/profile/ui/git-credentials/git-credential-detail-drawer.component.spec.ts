import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { GitCredential, GitCredentialGroup } from '../../data-access/git-credentials.models';
import { GitGroupPickerComponent } from './git-group-picker.component';
import { GitCredentialDetailDrawerComponent } from './git-credential-detail-drawer.component';

describe('GitCredentialDetailDrawerComponent', () => {
  let fixture: ComponentFixture<GitCredentialDetailDrawerComponent>;

  function credential(): GitCredential {
    return {
      authorizationId: 'auth-1',
      deviceLabel: 'Equipo personal',
      tokenPrefix: 'prefix',
      challengeId: 'challenge-1',
      challengeTitle: 'Práctica',
      challengeAccessible: true,
      group: { groupId: 'group-a', name: 'Grupo A', deleted: false },
      accessMode: 'READ_WRITE',
      status: 'ACTIVE',
      createdAt: '2026-11-01T12:00:00Z',
      lastUsedAt: null,
      expiresAt: null,
      revokedAt: null,
      historyComplete: true,
    };
  }

  function group(groupId: string, name: string): GitCredentialGroup {
    return {
      groupId,
      name,
      createdAt: '2026-11-01T12:00:00Z',
      updatedAt: '2026-11-01T12:00:00Z',
      credentialCount: 0,
      activeCount: 0,
      expiredCount: 0,
      revokedCount: 0,
      pendingBootstrapCount: 0,
    };
  }

  it('keeps the selected group label paired with its ID when the selection leaves the page', () => {
    TestBed.configureTestingModule({
      imports: [GitCredentialDetailDrawerComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(GitCredentialDetailDrawerComponent);
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('credential', credential());
    fixture.componentRef.setInput('canWrite', true);
    fixture.componentRef.setInput('groups', [group('group-b', 'Grupo B')]);
    fixture.detectChanges();

    const drawer = fixture.componentInstance;
    drawer.setEditGroup('group-b');
    fixture.componentRef.setInput('groups', []);
    fixture.detectChanges();

    const picker = fixture.debugElement.query(By.directive(GitGroupPickerComponent))
      .componentInstance as GitGroupPickerComponent;
    expect(picker.options()).toContainEqual({ value: 'group-b', label: 'Grupo B' });
    const saved: unknown[] = [];
    drawer.saveChange.subscribe(value => saved.push(value));
    drawer.save();
    expect(saved).toEqual([{ groupId: 'group-b' }]);
  });

  function renderDrawer(canWrite: boolean): HTMLElement {
    TestBed.configureTestingModule({
      imports: [GitCredentialDetailDrawerComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(GitCredentialDetailDrawerComponent);
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('credential', credential());
    fixture.componentRef.setInput('canWrite', canWrite);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function fieldInputs(root: HTMLElement): HTMLInputElement[] {
    return [...root.querySelectorAll<HTMLInputElement>('generic-input input')];
  }

  it('edits only name and group, shows the rest as text and never the prefix', () => {
    const root = renderDrawer(true);

    expect(fieldInputs(root).map(input => input.value)).toEqual(['Equipo personal']);
    expect(root.querySelector('app-git-group-picker generic-search-field')).toBeNull();
    expect(root.querySelector('generic-data-list')?.textContent).toContain('Práctica');
    expect(root.textContent).not.toContain('prefix');
    expect(root.textContent).not.toContain('Prefijo');
  });

  it('shows name and group as text without write permission and hides the save action', () => {
    const root = renderDrawer(false);

    expect(fieldInputs(root)).toEqual([]);
    expect(root.querySelector('app-git-group-picker')).toBeNull();
    const list = root.querySelector('generic-data-list')?.textContent ?? '';
    expect(list).toContain('Equipo personal');
    expect(list).toContain('Grupo A');
    expect(root.querySelector('generic-button.save')).toBeNull();
  });

  it('emits viewHistory from its footer action', () => {
    const root = renderDrawer(true);
    const emitted: unknown[] = [];
    fixture.componentInstance.viewHistory.subscribe(() => emitted.push(true));

    const button = [...root.querySelectorAll<HTMLButtonElement>('button')].find(
      element => element.textContent?.trim() === 'Ver historial',
    );
    button?.click();

    expect(emitted).toEqual([true]);
  });
});
