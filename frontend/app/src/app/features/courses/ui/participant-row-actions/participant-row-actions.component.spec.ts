import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ParticipantRowActionsComponent } from './participant-row-actions.component';

describe('ParticipantRowActionsComponent', () => {
  let fixture: ComponentFixture<ParticipantRowActionsComponent>;
  let component: ParticipantRowActionsComponent;
  let element: HTMLElement;

  function render(inputs: {
    editing?: boolean;
    inactive?: boolean;
    canWithdraw?: boolean;
    canEdit?: boolean;
    canViewProgress?: boolean;
  }): void {
    fixture.componentRef.setInput('name', 'Juan Riquelme');
    fixture.componentRef.setInput('editing', inputs.editing ?? false);
    fixture.componentRef.setInput('inactive', inputs.inactive ?? false);
    fixture.componentRef.setInput('canWithdraw', inputs.canWithdraw ?? false);
    fixture.componentRef.setInput('canEdit', inputs.canEdit ?? true);
    fixture.componentRef.setInput('canViewProgress', inputs.canViewProgress ?? false);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [ParticipantRowActionsComponent],
    }).compileComponents();

    fixture = TestBed.createComponent(ParticipantRowActionsComponent);
    component = fixture.componentInstance;
    element = fixture.nativeElement as HTMLElement;
  });

  it('offers edit and withdraw for an active participant the user outranks', () => {
    render({ canWithdraw: true });

    expect(component.items()).toEqual([
      { id: 'edit', label: 'Editar participante' },
      { id: 'withdraw', label: 'Dar de baja', disabled: false, danger: true },
    ]);
    expect(element.querySelector('generic-dropdown')).not.toBeNull();
    expect(element.querySelector('.no-actions-indicator')).toBeNull();
  });

  it('offers to close the edit while the row is being edited', () => {
    render({ editing: true, canWithdraw: true });

    expect(component.items()[0]).toEqual({ id: 'edit', label: 'Cerrar edición' });
  });

  it('keeps withdraw visible but disabled when the user does not outrank the participant', () => {
    render({ canWithdraw: false });

    const withdraw = component.items().find(item => item.id === 'withdraw');
    expect(withdraw?.disabled).toBe(true);
    expect(withdraw?.danger).toBe(true);
  });

  it('offers only reactivation for an inactive participant the user can manage', () => {
    render({ inactive: true, canWithdraw: true });

    expect(component.items()).toEqual([
      { id: 'reactivate', label: 'Volver a activar participante' },
    ]);
    expect(element.querySelector('generic-dropdown')).not.toBeNull();
  });

  it('shows a dash instead of a menu for an inactive participant without rights', () => {
    render({ inactive: true, canWithdraw: false });

    expect(component.items()).toEqual([]);
    expect(element.querySelector('generic-dropdown')).toBeNull();
    const indicator = element.querySelector('.no-actions-indicator');
    expect(indicator?.querySelector('[aria-hidden="true"]')?.textContent?.trim()).toBe('—');
    // The reason is read, not hidden in a native title.
    expect(indicator?.querySelector('.tpi-sr-only')?.textContent?.trim()).toBe(
      'Participante dado de baja',
    );
    expect(indicator?.hasAttribute('title')).toBe(false);
  });

  it('emits the output that matches the picked item', () => {
    render({ canWithdraw: true });
    const emitted: string[] = [];
    component.toggleEdit.subscribe(() => emitted.push('toggleEdit'));
    component.withdraw.subscribe(() => emitted.push('withdraw'));
    component.reactivate.subscribe(() => emitted.push('reactivate'));

    component.onSelect({ id: 'edit', label: '' });
    component.onSelect({ id: 'withdraw', label: '' });
    component.onSelect({ id: 'reactivate', label: '' });
    component.onSelect({ id: 'unknown', label: '' });

    expect(emitted).toEqual(['toggleEdit', 'withdraw', 'reactivate']);
  });

  describe('progress of a student', () => {
    const progress = { id: 'progress', label: 'Ver progreso' };

    it('does not offer it unless the table says the participant is a student', () => {
      render({ canWithdraw: true });

      expect(component.items().some(item => item.id === 'progress')).toBe(false);
    });

    it('offers it first, ahead of edit and withdraw', () => {
      render({ canWithdraw: true, canViewProgress: true });

      expect(component.items().map(item => item.id)).toEqual(['progress', 'edit', 'withdraw']);
      expect(component.items()[0]).toEqual(progress);
    });

    it('keeps it next to reactivation for a withdrawn student', () => {
      render({ inactive: true, canWithdraw: true, canViewProgress: true });

      expect(component.items().map(item => item.id)).toEqual(['progress', 'reactivate']);
    });

    it('is the only entry for a withdrawn student the user cannot manage', () => {
      render({ inactive: true, canWithdraw: false, canViewProgress: true });

      expect(component.items()).toEqual([progress]);
      expect(element.querySelector('generic-dropdown')).not.toBeNull();
      expect(element.querySelector('.no-actions-indicator')).toBeNull();
    });

    it('is the only entry for someone who may read but not edit', () => {
      render({ canEdit: false, canWithdraw: true, canViewProgress: true });

      expect(component.items()).toEqual([progress]);
    });

    it('offers nothing to someone who may neither edit nor read the progress', () => {
      render({ canEdit: false });

      expect(component.items()).toEqual([]);
      expect(element.querySelector('.no-actions-indicator')).not.toBeNull();
    });

    it('asks the table to open it when it is picked', () => {
      render({ canViewProgress: true });
      let opened = 0;
      component.viewProgress.subscribe(() => (opened += 1));

      component.onSelect({ id: 'progress', label: '' });

      expect(opened).toBe(1);
    });
  });
});
