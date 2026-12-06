import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { elementOf, textOf } from '../../../../testing/dom.testing';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { TermsOfServiceDocument } from '../../../../core/models/auth.model';
import { TermsSectionChangeComponent } from './terms-section-change.component';

function doc(versionCode: string, student: string, professor: string): TermsOfServiceDocument {
  return {
    versionCode,
    effectiveFrom: '2026-01-01T00:00:00Z',
    enforcementDate: null,
    changeSummary: 'Resumen.',
    sections: { STUDENT: student, PROFESSOR: professor, GESTOR: 'g', ADMIN: 'a' },
    upcoming: null,
  };
}

async function create(
  role: 'STUDENT' | 'PROFESSOR',
  from?: TermsOfServiceDocument,
  to?: TermsOfServiceDocument,
): Promise<ComponentFixture<TermsSectionChangeComponent>> {
  await TestBed.configureTestingModule({
    imports: [TermsSectionChangeComponent],
    providers: [provideFakeI18n()],
  }).compileComponents();
  const fixture = TestBed.createComponent(TermsSectionChangeComponent);
  fixture.componentRef.setInput('role', role);
  fixture.componentRef.setInput('from', from);
  fixture.componentRef.setInput('to', to);
  fixture.detectChanges();
  return fixture;
}

describe('TermsSectionChangeComponent', () => {
  const older = doc('v1', 'Texto de alumnos.', 'Texto de profes.');

  it('says the section did not change when only another role moved', async () => {
    const fixture = await create(
      'PROFESSOR',
      older,
      doc('v2', 'Alumnos distinto.', 'Texto de profes.'),
    );
    expect(textOf(fixture)).toContain('termsSectionChange.same');
    expect(elementOf(fixture).querySelector('.section-change')).toBeTruthy();
  });

  it("says it changed when the role's own text moved", async () => {
    const fixture = await create(
      'STUDENT',
      older,
      doc('v2', 'Alumnos distinto.', 'Texto de profes.'),
    );
    expect(textOf(fixture)).toContain('termsSectionChange.changed');
  });

  it('does not count a different line wrapping as a change', async () => {
    const fixture = await create(
      'STUDENT',
      older,
      doc('v2', 'Texto  de\nalumnos.  ', 'Texto de profes.'),
    );
    expect(textOf(fixture)).toContain('termsSectionChange.same');
  });

  it('shows nothing until both versions are known', async () => {
    const fixture = await create('STUDENT', undefined, older);
    expect(elementOf(fixture).querySelector('.section-change')).toBeNull();
  });
});
