import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { formatDiffValue, GenericDataDiff } from './data-diff';

describe('formatDiffValue', () => {
  it('formats an invalid Date instead of throwing', () => {
    expect(formatDiffValue(new Date(Number.NaN))).toBe('Invalid Date');
  });
});

describe('GenericDataDiff', () => {
  let fixture: ComponentFixture<GenericDataDiff>;
  let component: GenericDataDiff;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GenericDataDiff],
    }).compileComponents();

    fixture = TestBed.createComponent(GenericDataDiff);
    component = fixture.componentInstance;
  });

  it('computes object diffs showing modified, added, deleted and unchanged keys', () => {
    fixture.componentRef.setInput('caption', 'Auditoría de vidas');
    fixture.componentRef.setInput('before', {
      initialLives: 3,
      maxLives: 5,
      obsoleteParam: 'old',
    });
    fixture.componentRef.setInput('after', {
      initialLives: 4,
      maxLives: 5,
      newParam: 'new',
    });
    fixture.componentRef.setInput('fieldLabels', {
      initialLives: 'Vidas iniciales',
      maxLives: 'Vidas máximas',
    });
    fixture.detectChanges();

    const rows = component.allRows();
    expect(rows.length).toBe(4);

    const initialLivesRow = rows.find(r => r.field === 'initialLives')!;
    expect(initialLivesRow.status).toBe('modified');
    expect(initialLivesRow.changed).toBe(true);
    expect(initialLivesRow.fieldLabel).toBe('Vidas iniciales');

    const maxLivesRow = rows.find(r => r.field === 'maxLives')!;
    expect(maxLivesRow.status).toBe('unchanged');
    expect(maxLivesRow.changed).toBe(false);

    const newParamRow = rows.find(r => r.field === 'newParam')!;
    expect(newParamRow.status).toBe('added');
    expect(newParamRow.changed).toBe(true);

    const obsoleteParamRow = rows.find(r => r.field === 'obsoleteParam')!;
    expect(obsoleteParamRow.status).toBe('deleted');
    expect(obsoleteParamRow.changed).toBe(true);

    // DOM table verification
    const table = fixture.nativeElement.querySelector('table');
    expect(table).toBeTruthy();
    expect(table.querySelector('caption')?.textContent).toContain('Auditoría de vidas');
    expect(table.querySelectorAll('th[scope="col"]').length).toBe(4);
  });

  it('renders creation without before column and without spurious modified badges', () => {
    fixture.componentRef.setInput('caption', 'Nuevo registro');
    fixture.componentRef.setInput('before', null);
    fixture.componentRef.setInput('after', { lives: 3, name: 'Challenge 1' });
    fixture.detectChanges();

    expect(component.isCreation()).toBe(true);
    expect(fixture.nativeElement.querySelector('.tpi-th-before')).toBeNull();
    expect(fixture.nativeElement.querySelector('.tpi-diff-note')?.textContent).toContain(
      'Nuevo registro',
    );

    const rows = component.allRows();
    expect(rows.every(r => r.status === 'added' && !r.changed)).toBe(true);
  });

  it('filters unchanged fields when onlyDifferences is true', () => {
    fixture.componentRef.setInput('caption', 'Cambios');
    fixture.componentRef.setInput('before', { a: 1, b: 2 });
    fixture.componentRef.setInput('after', { a: 1, b: 3 });
    fixture.componentRef.setInput('onlyDifferences', true);
    fixture.detectChanges();

    expect(component.visibleRows().length).toBe(1);
    expect(component.visibleRows()[0].field).toBe('b');
  });

  it('renders scalar comparison when values are primitives', () => {
    fixture.componentRef.setInput('caption', 'Escalar');
    fixture.componentRef.setInput('before', 10);
    fixture.componentRef.setInput('after', 25);
    fixture.detectChanges();

    const rows = component.allRows();
    expect(rows.length).toBe(1);
    expect(rows[0].status).toBe('modified');
    expect(rows[0].beforeValue).toBe(10);
    expect(rows[0].afterValue).toBe(25);
  });

  it('renders split and inline modes correctly', () => {
    fixture.componentRef.setInput('caption', 'Split view');
    fixture.componentRef.setInput('before', { x: 1 });
    fixture.componentRef.setInput('after', { x: 2 });
    fixture.componentRef.setInput('mode', 'split');
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('.tpi-diff-split')).toBeTruthy();

    fixture.componentRef.setInput('mode', 'inline');
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('.tpi-diff-inline')).toBeTruthy();
  });

  it('uses the labels input for headings, badges and placeholders', () => {
    fixture.componentRef.setInput('caption', 'Audit');
    fixture.componentRef.setInput('before', { a: 1, b: 2 });
    fixture.componentRef.setInput('after', { a: 2, c: 3 });
    fixture.componentRef.setInput('labels', {
      field: 'Field',
      after: 'After',
      modified: 'Changed',
      added: 'New',
      deleted: 'Removed',
      noPreviousValue: 'No previous value',
    });
    fixture.detectChanges();

    const text = fixture.nativeElement.textContent as string;
    for (const expected of ['Field', 'After', 'Changed', 'New', 'Removed', 'No previous value']) {
      expect(text).toContain(expected);
    }
    expect(text).toContain('Antes');
  });
});
