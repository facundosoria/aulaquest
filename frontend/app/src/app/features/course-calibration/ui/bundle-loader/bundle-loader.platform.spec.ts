import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ExportService } from '../../../../core/services/export.service';
import { ToastService } from '../../../../core/services/toast.service';
import { CALIBRATION_SCOPE, PlatformFlow } from '../../data-access/authoring-scope';
import { CourseCalibrationBundleService } from '../../data-access/calibration-bundle-api';
import { fakePlatformFlow, fakePlatformScope } from '../../data-access/platform-flow.testing';
import { CourseChallengesCalibrationService } from '../../data-access/course-challenges-api';
import { fakeCourseChallenges } from '../../data-access/course-challenges-api.testing';
import { BundleLoaderComponent } from './bundle-loader.component';

const FILE_TEXT = JSON.stringify({ schema_version: 2, dimensions: [] });
const flush = (): Promise<void> => new Promise(resolve => setTimeout(resolve));

describe('BundleLoaderComponent for the platform', () => {
  let fixture: ComponentFixture<BundleLoaderComponent>;
  let page: BundleLoaderComponent;
  let flow: PlatformFlow;
  let course: { downloadPackage: ReturnType<typeof vi.fn>; validate: ReturnType<typeof vi.fn> };
  let exporter: { saveBlob: ReturnType<typeof vi.fn> };
  let navigate: ReturnType<typeof vi.spyOn>;

  const load = async (): Promise<void> => {
    page.pick([new File([FILE_TEXT], 'bundle.json', { type: 'application/json' })]);
    await flush();
    fixture.detectChanges();
  };

  beforeEach(() => {
    flow = fakePlatformFlow();
    course = { downloadPackage: vi.fn(), validate: vi.fn() };
    exporter = { saveBlob: vi.fn() };
    TestBed.configureTestingModule({
      imports: [BundleLoaderComponent],
      providers: [
        provideFakeI18n(),
        provideRouter([]),
        { provide: CALIBRATION_SCOPE, useValue: fakePlatformScope(flow) },
        { provide: CourseCalibrationBundleService, useValue: course },
        { provide: CourseChallengesCalibrationService, useValue: fakeCourseChallenges() },
        { provide: ExportService, useValue: exporter },
        { provide: ToastService, useValue: { success: vi.fn(), warning: vi.fn() } },
      ],
    });
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(BundleLoaderComponent);
    page = fixture.componentInstance;
    fixture.componentRef.setInput('scope', 'platform');
    fixture.detectChanges();
  });

  it('downloads the generic package of the platform, never the course one', () => {
    page.download();
    expect(flow.downloadPackage).toHaveBeenCalled();
    expect(course.downloadPackage).not.toHaveBeenCalled();
    // The platform has a single target: nothing to choose.
    expect(page.choosesTarget()).toBe(false);
    expect(exporter.saveBlob).toHaveBeenCalledWith(expect.any(Blob), 'calibration-package.zip');
  });

  it('checks the file through the platform and creates the template and golden set', async () => {
    await load();
    expect(flow.validateBundle).toHaveBeenCalledWith(JSON.parse(FILE_TEXT));
    expect(course.validate).not.toHaveBeenCalled();

    page.create();
    expect(flow.createBundle).toHaveBeenCalledWith(JSON.parse(FILE_TEXT), expect.any(String));
    expect(navigate).toHaveBeenCalledWith(['/admin/llm/golden-set', 'review', 't1'], {
      queryParams: { goldenSet: 'g1' },
    });
  });

  it('does not create when the check found errors', async () => {
    (flow.validateBundle as ReturnType<typeof vi.fn>).mockReturnValue(
      of({
        valid: false,
        errors: [{ path: '/dimensions/0/weight', message: 'falta' }],
        warnings: [],
      }),
    );
    await load();
    page.create();
    expect(flow.createBundle).not.toHaveBeenCalled();
  });
});
