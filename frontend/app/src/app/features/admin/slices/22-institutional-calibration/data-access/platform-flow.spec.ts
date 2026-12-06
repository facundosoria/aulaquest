import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { PermissionsService } from '../../../../../core/services/permissions.service';
import { CALIBRATION_SCOPE } from '../../../../course-calibration/data-access/authoring-scope';
import {
  fakeHttpResource,
  fakeResource,
} from '../../09-llm-providers/data-access/fake-resource.testing';
import { InstitutionalGoldenSetsService } from '../../12-golden-set-cases/data-access/institutional-golden-sets.service';
import { CalibrationProfileService } from '../../12-golden-set-profile/data-access/calibration-profile.service';
import { CalibrationRunsService } from '../../13-golden-set-runs/data-access/calibration-runs.service';
import { RubricTemplatesService } from '../../21-rubric-templates/data-access/rubric-templates.service';
import { PlatformCalibrationBundleService } from './platform-calibration-bundle.service';
import { platformCalibrationScope } from './platform-authoring-scope';

function mount() {
  const bundle = {
    downloadPackage: vi.fn(() => of(new Blob(['zip']))),
    validate: vi.fn(() => of({ valid: true, errors: [], warnings: [] })),
    create: vi.fn(() => of({ rubric_template_id: 't1', golden_set_id: 'g1', warnings: [] })),
  };
  const order: string[] = [];
  const templates = {
    templatesResource: () => fakeResource({ items: [] }),
    templateResource: vi.fn(() => fakeResource({ id: 't1' })),
    publish: vi.fn(() => {
      order.push('template');
      return of(undefined);
    }),
  };
  const goldenSets = {
    goldenSetsResource: () => fakeResource({ items: [] }),
    detailResource: vi.fn(() => fakeResource({ id: 'g1' })),
    publish: vi.fn(() => {
      order.push('goldenSet');
      return of(undefined);
    }),
  };
  const runs = {
    candidatesResource: () => fakeHttpResource<unknown>({ items: [] }),
    calibrationTargetResource: () => fakeHttpResource<unknown>(null),
    activeEvaluatorResource: () => fakeHttpResource<unknown>(null),
    runsResource: () => fakeHttpResource<unknown>({ items: [] }),
    runResource: vi.fn(() =>
      fakeHttpResource<unknown>({ id: 'r1', state: 'RUNNING', progress: 10 }),
    ),
  };
  TestBed.configureTestingModule({
    providers: [
      platformCalibrationScope(),
      { provide: PlatformCalibrationBundleService, useValue: bundle },
      { provide: RubricTemplatesService, useValue: templates },
      { provide: InstitutionalGoldenSetsService, useValue: goldenSets },
      { provide: CalibrationRunsService, useValue: runs },
      {
        provide: CalibrationProfileService,
        useValue: { profileResource: () => fakeHttpResource<unknown>(null) },
      },
      { provide: PermissionsService, useValue: { can: () => true } },
    ],
  });
  const flow = TestBed.runInInjectionContext(() => TestBed.inject(CALIBRATION_SCOPE).flow);
  return { flow: flow!, bundle, templates, goldenSets, runs, order };
}

describe('the platform flow of the shared calibration pages', () => {
  it('is part of the platform scope', () => {
    expect(mount().flow).toBeDefined();
  });

  it('downloads, checks and loads the bundle through the admin service', () => {
    const { flow, bundle } = mount();
    flow.downloadPackage().subscribe();
    flow.validateBundle({ a: 1 }).subscribe();
    flow.createBundle({ a: 1 }, 'k1').subscribe();
    expect(bundle.downloadPackage).toHaveBeenCalled();
    expect(bundle.validate).toHaveBeenCalledWith({ a: 1 });
    expect(bundle.create).toHaveBeenCalledWith({ a: 1 }, 'k1');
  });

  it('reads the template and the golden set that the review shows', () => {
    const { flow, templates, goldenSets } = mount();
    const id = (): string => 't1';
    flow.rubric(id);
    flow.goldenSet(id);
    expect(templates.templateResource).toHaveBeenCalledWith(id);
    expect(goldenSets.detailResource).toHaveBeenCalledWith(id);
  });

  it('links the review, the launch, the run and the history inside the admin', () => {
    const { flow } = mount();
    expect(flow.reviewLink('t1', 'g1')).toEqual({
      commands: ['/admin/llm/golden-set', 'review', 't1'],
      queryParams: { goldenSet: 'g1' },
    });
    expect(flow.calibrateLink('t1', 'g1')).toEqual({
      commands: ['/admin/llm/golden-set', 'launch'],
      queryParams: { rubric: 't1' },
    });
    expect(flow.runLink('r1')).toEqual(['/admin/llm/golden-set', 'runs', 'r1']);
    expect(flow.historyLink()).toEqual(['/admin/llm/golden-set', 'history']);
  });

  it('publishes the template first and then the golden set, only the ones that are drafts', () => {
    const { flow, order } = mount();
    flow.publishDrafts({ id: 't1', state: 'DRAFT' }, { id: 'g1', state: 'DRAFT' }).subscribe();
    expect(order).toEqual(['template', 'goldenSet']);

    order.length = 0;
    flow.publishDrafts({ id: 't1', state: 'PUBLISHED' }, { id: 'g1', state: 'DRAFT' }).subscribe();
    expect(order).toEqual(['goldenSet']);

    order.length = 0;
    flow
      .publishDrafts({ id: 't1', state: 'PUBLISHED' }, { id: 'g1', state: 'PUBLISHED' })
      .subscribe();
    expect(order).toEqual([]);
  });

  it('follows one run of the platform as the shared run page reads it', () => {
    const { flow, runs } = mount();
    const resource = TestBed.runInInjectionContext(() => flow.run(() => 'r1'));
    expect(runs.runResource).toHaveBeenCalled();
    expect(resource.value()).toMatchObject({ id: 'r1', state: 'RUNNING' });
    resource.reload();
  });
});
