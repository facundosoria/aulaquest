import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { fakeHttpResource } from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { LlmProvidersService } from '../../../admin/slices/09-llm-providers/data-access/llm-providers.service';
import { AiKeysPageComponent } from './ai-keys-page.component';
import { AiConsumptionService } from '../../../admin/slices/17-ai-consumption/data-access/ai-consumption.service';

describe('AiKeysPageComponent', () => {
  it('showsMyPersonalKeysInMyAccount', () => {
    const cardsResource = vi.fn((_scope: () => unknown) => fakeHttpResource<readonly never[]>([]));
    TestBed.configureTestingModule({
      imports: [AiKeysPageComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: LlmProvidersService,
          useValue: {
            cardsResource,
            protocolsResource: vi.fn(() => fakeHttpResource<readonly never[]>([])),
            statusResource: vi.fn(() => fakeHttpResource(undefined)),
            testExisting: vi.fn(),
          },
        },
        { provide: ToastService, useValue: {} },
        { provide: AiConsumptionService, useValue: { changeKeyFunds: vi.fn() } },
      ],
    });
    const fixture = TestBed.createComponent(AiKeysPageComponent);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.textContent).toContain('Mis keys de IA');
    expect(host.textContent).toContain('Solo vos las ves');
    expect(host.querySelector('app-llm-providers-panel')).not.toBeNull();
    expect(cardsResource.mock.calls[0][0]()).toEqual({ kind: 'mine' });
  });
});
