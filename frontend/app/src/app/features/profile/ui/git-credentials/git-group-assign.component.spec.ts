import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { GitCredentialGroup } from '../../data-access/git-credentials.models';
import { GitGroupAssignComponent } from './git-group-assign.component';

describe('GitGroupAssignComponent', () => {
  let fixture: ComponentFixture<GitGroupAssignComponent>;
  let component: GitGroupAssignComponent;

  const sampleGroups: GitCredentialGroup[] = [
    {
      groupId: 'grp-1',
      name: 'Mi notebook',
      credentialCount: 2,
      activeCount: 2,
      expiredCount: 0,
      revokedCount: 0,
      pendingBootstrapCount: 0,
      createdAt: '2026-01-01T00:00:00Z',
      updatedAt: '2026-01-01T00:00:00Z',
    },
    {
      groupId: 'grp-2',
      name: 'PC del laboratorio',
      credentialCount: 1,
      activeCount: 1,
      expiredCount: 0,
      revokedCount: 0,
      pendingBootstrapCount: 0,
      createdAt: '2026-01-01T00:00:00Z',
      updatedAt: '2026-01-01T00:00:00Z',
    },
  ];

  function setup(
    inputs: Partial<{
      groups: GitCredentialGroup[];
      busy: boolean;
    }> = {},
  ): void {
    TestBed.configureTestingModule({
      imports: [GitGroupAssignComponent],
      providers: [provideSpanishI18n()],
    });

    fixture = TestBed.createComponent(GitGroupAssignComponent);
    component = fixture.componentInstance;

    fixture.componentRef.setInput('groups', inputs.groups ?? sampleGroups);
    if (inputs.busy !== undefined) {
      fixture.componentRef.setInput('busy', inputs.busy);
    }

    fixture.detectChanges();
  }

  it('renders trigger button with "Agrupar" label', () => {
    setup();
    const host = fixture.nativeElement as HTMLElement;
    const trigger = host.querySelector('.assign-trigger');
    expect(trigger).not.toBeNull();
    expect(trigger?.textContent).toContain('Agrupar');
  });

  it('opens popover and lists groups plus "Sin grupo"', () => {
    setup();
    component.open.set(true);
    fixture.detectChanges();

    const panel = document.querySelector('.assign-panel');
    expect(panel).not.toBeNull();
    const items = panel?.querySelectorAll('.assign-item');
    expect(items?.length).toBe(3); // 2 groups + Sin grupo
    expect(items?.[0].textContent).toContain('Mi notebook');
    expect(items?.[1].textContent).toContain('PC del laboratorio');
    expect(items?.[2].textContent).toContain('Sin grupo');
  });

  it('emits assign with groupId when a group is selected and closes popover', () => {
    setup();
    component.open.set(true);
    fixture.detectChanges();

    let assignedId: string | null = undefined as unknown as null;
    component.assign.subscribe(id => {
      assignedId = id;
    });

    component.selectGroup('grp-1');
    expect(assignedId).toBe('grp-1');
    expect(component.open()).toBe(false);
  });

  it('emits assign with null when "Sin grupo" is selected', () => {
    setup();
    component.open.set(true);
    fixture.detectChanges();

    let assignedId: string | null = 'not-null';
    component.assign.subscribe(id => {
      assignedId = id;
    });

    component.selectGroup(null);
    expect(assignedId).toBeNull();
    expect(component.open()).toBe(false);
  });

  it('emits createAndAssign when new group name is submitted and clears input', () => {
    setup();
    component.open.set(true);
    fixture.detectChanges();

    let createdName = '';
    component.createAndAssign.subscribe(name => {
      createdName = name;
    });

    component.newGroupName.set('  Nuevo Grupo  ');
    component.createGroup();

    expect(createdName).toBe('Nuevo Grupo');
    expect(component.newGroupName()).toBe('');
    expect(component.open()).toBe(false);
  });
});
