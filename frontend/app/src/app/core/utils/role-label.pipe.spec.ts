import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { I18nPort } from '../i18n';
import { FakeI18nPort, provideSpanishI18n } from '../i18n/i18n-testing';
import { RoleLabelPipe } from './role-label.pipe';

describe('RoleLabelPipe', () => {
  let pipe: RoleLabelPipe;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n(), RoleLabelPipe] });
    pipe = TestBed.inject(RoleLabelPipe);
  });

  it('maps known roles to their translated labels', () => {
    expect(pipe.transform('ADMIN')).toBe('Administrador');
    expect(pipe.transform('PROFESSOR')).toBe('Profesor');
    expect(pipe.transform('GESTOR')).toBe('Gestor');
    expect(pipe.transform('STUDENT')).toBe('Alumno');
  });

  it('follows the active dictionary instead of a fixed language', () => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        { provide: I18nPort, useValue: new FakeI18nPort({ 'navbar.roles.STUDENT': 'Student' }) },
        RoleLabelPipe,
      ],
    });

    expect(TestBed.inject(RoleLabelPipe).transform('STUDENT')).toBe('Student');
  });

  it('returns unknown values unchanged and empty for nullish', () => {
    expect(pipe.transform('OTHER')).toBe('OTHER');
    expect(pipe.transform(null)).toBe('');
  });
});
