import { ComponentRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import {
  PlatformApprovalRate,
  PlatformRiskDistribution,
} from '../../data-access/academic-summary.models';
import { AcademicKpiSummaryComponent } from './academic-kpi-summary.component';

describe('AcademicKpiSummaryComponent', () => {
  let fixture: ComponentFixture<AcademicKpiSummaryComponent>;
  let componentRef: ComponentRef<AcademicKpiSummaryComponent>;

  const mockApproval: PlatformApprovalRate = {
    status: 'AVAILABLE',
    pct: 82.5,
    resolvedChallenges: 120,
  };

  const mockRisk: PlatformRiskDistribution = {
    status: 'AVAILABLE',
    enrollments: 120,
    levels: { RED: 10, YELLOW: 30, GREEN: 80 },
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AcademicKpiSummaryComponent],
      providers: [provideFakeI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(AcademicKpiSummaryComponent);
    componentRef = fixture.componentRef;
    componentRef.setInput('approvalRate', mockApproval);
    componentRef.setInput('riskDistribution', mockRisk);
    fixture.detectChanges();
  });

  it('renders approval percentage and risk distribution counts', () => {
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('82.5%');
    expect(host.textContent).toContain('120');
    expect(host.textContent).toContain('10');
    expect(host.textContent).toContain('30');
    expect(host.textContent).toContain('80');
  });

  it('handles null approval and risk gracefully without breaking', () => {
    componentRef.setInput('approvalRate', null);
    componentRef.setInput('riskDistribution', null);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelectorAll('generic-stat').length).toBe(2);
  });
});
