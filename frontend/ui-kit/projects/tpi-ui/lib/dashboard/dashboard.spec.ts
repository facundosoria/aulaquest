import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericDashboard } from './dashboard';

@Component({
  imports: [GenericDashboard],
  template: '<generic-dashboard><span class="chart">Chart</span></generic-dashboard>',
})
class DashboardHost {}

describe('GenericDashboard', () => {
  it('projects dashboard content into the chart region', () => {
    const fixture = TestBed.createComponent(DashboardHost);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.charts .chart')?.textContent).toBe('Chart');
  });
});
