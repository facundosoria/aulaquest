import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericPagination } from '@2026-p4-fe/ui';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CohortGroupMembersManagerComponent } from './cohort-group-members-manager.component';

describe('CohortGroupMembersManagerComponent', () => {
  let fixture: ComponentFixture<CohortGroupMembersManagerComponent>;
  let component: CohortGroupMembersManagerComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [CohortGroupMembersManagerComponent],
    }).compileComponents();

    fixture = TestBed.createComponent(CohortGroupMembersManagerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('group', {
      id: 'group-1',
      courseCohortId: 'cohort-1',
      name: 'el equipo del módulo',
    });
    fixture.componentRef.setInput('availableGroups', [
      {
        id: 'group-1',
        courseCohortId: 'cohort-1',
        name: 'el equipo del módulo',
      },
      {
        id: 'group-2',
        courseCohortId: 'cohort-1',
        name: 'el equipo del módulo',
      },
    ]);
    fixture.componentRef.setInput('participants', [
      {
        id: 'member-1',
        fullName: 'Ada Miembro',
        email: 'ada@example.com',
        status: 'VALIDATED',
        groups: [{ id: 'group-1', courseCohortId: 'cohort-1', name: 'el equipo del módulo' }],
      },
      {
        id: 'candidate-1',
        fullName: 'Grace Disponible',
        email: 'grace@example.com',
        status: 'VALIDATED',
        groups: [],
      },
      {
        id: 'pending-1',
        fullName: 'Linus Pendiente',
        email: 'linus@example.com',
        status: 'PENDING',
        groups: [],
      },
    ]);
    fixture.componentRef.setInput('canWrite', true);
    fixture.detectChanges();
  });

  describe('pagination', () => {
    const compiled = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const press = (label: string): void => {
      compiled().querySelector<HTMLButtonElement>(`button[aria-label="${label}"]`)!.click();
      fixture.detectChanges();
    };

    beforeEach(() => {
      fixture.componentRef.setInput('totalPages', 3);
      fixture.componentRef.setInput('totalElements', 250);
      fixture.componentRef.setInput('pageSize', 100);
      fixture.detectChanges();
    });

    it('shows the shared pagination only when the list does not fit the smallest page', () => {
      expect(compiled().querySelector('generic-pagination')).not.toBeNull();

      fixture.componentRef.setInput('totalPages', 1);
      fixture.componentRef.setInput('totalElements', 15);
      fixture.detectChanges();

      expect(compiled().querySelector('generic-pagination')).toBeNull();

      fixture.componentRef.setInput('totalElements', 21);
      fixture.detectChanges();

      expect(compiled().querySelector('generic-pagination')).not.toBeNull();
    });

    it('emits the zero-based page the user picks', () => {
      const picked: number[] = [];
      component.pageChange.subscribe(index => picked.push(index));

      press('Página siguiente');

      expect(picked).toEqual([1]);
    });

    it('emits the new page size when pageSizeChange fires', () => {
      const picked: number[] = [];
      component.pageSizeChange.subscribe(size => picked.push(size));

      const pagination = fixture.debugElement.query(By.directive(GenericPagination));
      expect(pagination).not.toBeNull();
      pagination.triggerEventHandler('pageSizeChange', 20);
      expect(picked).toEqual([20]);
    });

    it('disables the pager while a membership change is in flight', () => {
      const next = (): HTMLButtonElement =>
        compiled().querySelector<HTMLButtonElement>('button[aria-label="Página siguiente"]')!;
      // A button inside a disabled fieldset is disabled through :disabled, not its own property.
      expect(next().matches(':disabled')).toBe(false);

      fixture.componentRef.setInput('busy', true);
      fixture.detectChanges();

      expect(next().matches(':disabled')).toBe(true);
    });
  });

  describe('workspace', () => {
    const compiled = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const actionButton = (selector: string): HTMLButtonElement =>
      compiled().querySelector<HTMLButtonElement>(`${selector} button`)!;

    it('shows the group name and its member count in the header', () => {
      expect(compiled().querySelector('.manager-title')?.textContent?.trim()).toBe('el equipo del módulo');
      expect(compiled().querySelector('.manager-count')?.textContent?.trim()).toBe('1 integrante');

      fixture.componentRef.setInput('memberCount', 8);
      fixture.detectChanges();

      expect(compiled().querySelector('.manager-count')?.textContent?.trim()).toBe('8 integrantes');
    });

    it('shows one general search with the full placeholder', () => {
      expect(compiled().querySelectorAll('generic-search-field').length).toBe(1);
      expect(
        compiled().querySelector('generic-search-field input')?.getAttribute('placeholder'),
      ).toBe('Buscar por nombre, apellido o email...');
    });

    it('labels Añadir and Quitar without a count and disabled when nothing is selected', () => {
      expect(actionButton('.add-action').textContent?.trim()).toBe('← Añadir');
      expect(actionButton('.remove-action').textContent?.trim()).toBe('Quitar →');
      expect(actionButton('.add-action').disabled).toBe(true);
      expect(actionButton('.remove-action').disabled).toBe(true);
      expect(compiled().querySelector('.transfer-actions')?.textContent).not.toContain('(0)');
    });

    it('adds the selection count to Añadir and Quitar and enables them', () => {
      component.toggleCandidate('candidate-1', true);
      component.toggleMember('member-1', true);
      fixture.detectChanges();

      expect(actionButton('.add-action').textContent?.trim()).toBe('← Añadir (1)');
      expect(actionButton('.remove-action').textContent?.trim()).toBe('Quitar (1) →');
      expect(actionButton('.add-action').disabled).toBe(false);
      expect(actionButton('.remove-action').disabled).toBe(false);
    });
  });

  it('separates current members from active available students only', () => {
    expect(component.memberOptions().map(option => option.value)).toEqual(['member-1']);
    expect(component.candidateOptions().map(option => option.value)).toEqual(['candidate-1']);
    expect(component.candidateOptions()[0].disabled).toBe(false);
  });

  it('shows nested participant details with group information or sin grupo', () => {
    fixture.componentRef.setInput('participants', [
      {
        id: 'candidate-2',
        user: { firstNames: 'Cora', lastNames: 'River', email: 'cora@example.com' },
        status: 'VALIDATED',
        groups: [],
      },
      {
        id: 'candidate-3',
        user: { firstNames: 'Lucas', lastNames: 'Casamayor', email: 'lucas@example.com' },
        status: 'ACTIVE',
        groups: [{ id: 'group-2', courseCohortId: 'cohort-1', name: 'el equipo del módulo' }],
      },
    ]);
    fixture.detectChanges();

    expect(component.candidateOptions()).toEqual([
      {
        value: 'candidate-2',
        label: 'Cora River',
        description: 'cora@example.com',
        disabled: false,
      },
      {
        value: 'candidate-3',
        label: 'Lucas Casamayor',
        description: 'lucas@example.com • Ya en: el equipo del módulo',
        disabled: false,
      },
    ]);
  });

  it('toggles selection for all members and candidates', () => {
    expect(component.allMembersSelected()).toBe(false);
    expect(component.allCandidatesSelected()).toBe(false);

    component.toggleAllMembers(true);
    expect(component.selectedMemberIds().has('member-1')).toBe(true);
    expect(component.allMembersSelected()).toBe(true);

    component.toggleAllMembers(false);
    expect(component.selectedMemberIds().size).toBe(0);
    expect(component.allMembersSelected()).toBe(false);

    component.toggleAllCandidates(true);
    expect(component.selectedCandidateIds().has('candidate-1')).toBe(true);
    expect(component.allCandidatesSelected()).toBe(true);

    component.toggleAllCandidates(false);
    expect(component.selectedCandidateIds().size).toBe(0);
    expect(component.allCandidatesSelected()).toBe(false);
  });

  it('keeps selected candidate', () => {
    component.toggleCandidate('candidate-1', true);

    expect(component.selectedCandidateIds()).toEqual(new Set(['candidate-1']));
  });

  it('emits all selected enrollment ids for add and remove actions', () => {
    const added = vi.fn<(participantIds: readonly string[]) => void>();
    const removed = vi.fn<(participantIds: readonly string[]) => void>();
    component.addParticipants.subscribe(added);
    component.removeParticipants.subscribe(removed);

    component.selectedCandidateIds.set(new Set(['candidate-1']));
    component.addSelected();
    component.selectedMemberIds.set(new Set(['member-1']));
    component.removeSelected();

    expect(added).toHaveBeenCalledTimes(1);
    expect(added).toHaveBeenCalledWith(['candidate-1']);
    expect(removed).toHaveBeenCalledTimes(1);
    expect(removed).toHaveBeenCalledWith(['member-1']);
  });

  it('emits search query when user types or clears', () => {
    const searchEmitted: string[] = [];
    component.searchChange.subscribe(term => searchEmitted.push(term));

    component.onSearchInput('Grace');
    component.clearSearch();

    expect(searchEmitted).toEqual(['Grace', '']);
  });

  describe('removing members', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const dialog = (): Element | null =>
      host().querySelector('generic-confirm-modal [role="alertdialog"]');

    it('asks before removing the selected members and emits only on confirm', () => {
      const removed = vi.fn<(participantIds: readonly string[]) => void>();
      component.removeParticipants.subscribe(removed);
      component.selectedMemberIds.set(new Set(['member-1']));
      fixture.detectChanges();

      host().querySelector<HTMLButtonElement>('.remove-action')!.click();
      fixture.detectChanges();

      expect(dialog()).not.toBeNull();
      expect(dialog()!.textContent).toContain('Quitar del grupo');
      expect(removed).not.toHaveBeenCalled();

      const buttons = Array.from(dialog()!.querySelectorAll<HTMLButtonElement>('button'));
      buttons[buttons.length - 1].click();
      fixture.detectChanges();

      expect(removed).toHaveBeenCalledTimes(1);
      expect(removed).toHaveBeenCalledWith(['member-1']);
      expect(dialog()).toBeNull();
    });

    it('keeps the members when the removal is cancelled', () => {
      const removed = vi.fn<(participantIds: readonly string[]) => void>();
      component.removeParticipants.subscribe(removed);
      component.selectedMemberIds.set(new Set(['member-1']));
      fixture.detectChanges();

      host().querySelector<HTMLButtonElement>('.remove-action')!.click();
      fixture.detectChanges();
      dialog()!.querySelector<HTMLButtonElement>('button')!.click();
      fixture.detectChanges();

      expect(removed).not.toHaveBeenCalled();
      expect(dialog()).toBeNull();
    });
  });
});
