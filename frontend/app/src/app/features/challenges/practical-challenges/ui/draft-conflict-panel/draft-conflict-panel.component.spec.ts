import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { WorkspaceFileDto } from '../../data-access/practical-challenges.models';
import { DraftConflictPanelComponent } from './draft-conflict-panel.component';

describe('DraftConflictPanelComponent', () => {
  let fixture: ComponentFixture<DraftConflictPanelComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const actionButtons = (): HTMLElement[] =>
    Array.from(host().querySelectorAll('.draft-conflict-actions generic-button'));

  const saved: WorkspaceFileDto[] = [
    { path: 'src/Main.java', content: 'class Main {}' },
    { path: 'src/Solver.java', content: 'class Solver {}' },
  ];

  const draft: WorkspaceFileDto[] = [
    { path: 'src/Main.java', content: 'class Main { /* draft */ }' },
    { path: 'src/Solver.java', content: 'class Solver {}' },
  ];

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [DraftConflictPanelComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(DraftConflictPanelComponent);
    fixture.componentRef.setInput('original', saved);
    fixture.componentRef.setInput('modified', draft);
    fixture.detectChanges();
  });

  it('renders inline, not as a modal, stating the conflict and the differing files', () => {
    expect(host().querySelector('generic-modal')).toBeNull();
    expect(host().querySelector('generic-callout')).not.toBeNull();
    expect(fixture.componentInstance.changes()).toEqual([
      { path: 'src/Main.java', kind: 'modified' },
    ]);
    expect(host().textContent).toContain('Tenés cambios sin guardar');
    expect(host().textContent).toContain('src/Main.java');
  });

  it('tags each differing file with the class its stylesheet colours by kind', () => {
    // The class is interpolated, so a rename on one side only (the css) would silently drop the colour.
    const item = host().querySelector('.draft-conflict-item');

    expect(item?.classList).toContain('draft-conflict-item-modified');
    expect(item?.classList).not.toContain('draft-conflict-item--modified');
  });

  it('marks discarding the draft as the dangerous action', () => {
    const [keep, discard] = actionButtons();

    expect(keep.textContent).toContain('Conservar borrador');
    expect(keep.querySelector('button')?.classList).toContain('tpi-btn-primary');
    expect(discard.textContent).toContain('Descartar borrador');
    expect(discard.querySelector('button')?.classList).toContain('tpi-btn-danger');
  });

  it('emits keep when the student keeps the draft', () => {
    let kept = false;
    fixture.componentInstance.keep.subscribe(() => (kept = true));

    actionButtons()[0].click();

    expect(kept).toBe(true);
  });

  it('emits discard when the student asks to discard the draft', () => {
    let discarded = false;
    fixture.componentInstance.discard.subscribe(() => (discarded = true));

    actionButtons()[1].click();

    expect(discarded).toBe(true);
  });
});
