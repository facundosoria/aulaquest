import { describe, expect, it } from 'vitest';

import { ResourceWizardHandoffService } from './resource-wizard-handoff.service';

describe('ResourceWizardHandoffService', () => {
  it('hands the data over once: a later page does not find what an earlier one left', () => {
    const service = new ResourceWizardHandoffService();
    service.put({ unitRows: [], edit: null });

    expect(service.take()).toEqual({ unitRows: [], edit: null });
    expect(service.take()).toBeNull();
  });

  it('gives nothing when the page opens by its address', () => {
    expect(new ResourceWizardHandoffService().take()).toBeNull();
  });
});
