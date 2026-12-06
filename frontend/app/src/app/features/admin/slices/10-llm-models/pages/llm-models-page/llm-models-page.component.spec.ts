import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router } from '@angular/router';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../../core/services/toast.service';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import {
  FakeHttpResource,
  fakeHttpResource,
} from '../../../09-llm-providers/data-access/fake-resource.testing';
import { LlmProvidersService } from '../../../09-llm-providers/data-access/llm-providers.service';
import { FunctionModelsService } from '../../data-access/function-models.service';
import { LlmModelsPageComponent } from './llm-models-page.component';

describe('LlmModelsPageComponent', () => {
  it('usesThePlatformScopeAndSendsTheCandidateToCalibration', () => {
    const resource = (): FakeHttpResource<readonly never[]> =>
      fakeHttpResource<readonly never[]>([]);
    const single = (): FakeHttpResource<undefined> => fakeHttpResource(undefined);
    const navigate = vi.fn((..._args: unknown[]) => Promise.resolve(true));
    const route = {};
    TestBed.configureTestingModule({
      imports: [LlmModelsPageComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: LlmProvidersService,
          useValue: { cardsResource: resource, protocolsResource: resource, testExisting: vi.fn() },
        },
        {
          provide: FunctionModelsService,
          useValue: {
            tutorResource: single,
            chainResource: single,
            singleResource: single,
            chatModerationChainResource: single,
            activeEvaluatorResource: single,
            evaluatorCandidateResource: single,
            evaluatorPlacesResource: resource,
            overridesResource: resource,
            policiesResource: resource,
            coursePoliciesResource: resource,
            courseAssignmentsResource: resource,
            courseDeploymentsResource: resource,
          },
        },
        {
          provide: AdminCourseCatalogService,
          useValue: { entries: () => [], ensureLoaded: vi.fn() },
        },
        { provide: PermissionsService, useValue: { can: (): boolean => false } },
        { provide: ToastService, useValue: {} },
        { provide: Router, useValue: { navigate, url: '/admin/llm/models' } },
        { provide: ActivatedRoute, useValue: route },
      ],
    });
    const fixture = TestBed.createComponent(LlmModelsPageComponent);
    fixture.detectChanges();

    expect(fixture.componentInstance.scope).toEqual({ kind: 'global' });
    fixture.componentInstance.goToCalibration();
    expect(navigate).toHaveBeenCalledWith(['../golden-set/launch'], { relativeTo: route });
  });
});
