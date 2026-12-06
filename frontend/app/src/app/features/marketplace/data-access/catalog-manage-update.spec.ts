import { CourseCatalogManageOffer } from './catalog-manage.models';
import { togglePayload } from './catalog-manage-update';

const OFFER: CourseCatalogManageOffer = {
  id: 7,
  courseId: 'c-1',
  templateId: 'tpl-shield',
  itemType: 'SHIELD',
  customName: 'Escudo Rúnico',
  customDescription: 'Protege',
  coinPrice: 350,
  totalStock: 10,
  unitsSold: 2,
  icon: { shape: 1, variant: 'default' },
  active: true,
  configuration: {
    itemType: 'SHIELD',
    charges: 2,
    applicableChallenges: 'ALL',
    usableInExams: true,
  },
};

describe('togglePayload', () => {
  it('keeps the offer as it is and only sets active, leaving the intact stock out', () => {
    expect(togglePayload(OFFER, false)).toEqual({
      customName: 'Escudo Rúnico',
      customDescription: 'Protege',
      coinPrice: 350,
      active: false,
    });
  });

  it('does not re-send unlimited stock: an omitted stock stays as it is', () => {
    expect(togglePayload({ ...OFFER, totalStock: undefined }, true)).toEqual({
      customName: 'Escudo Rúnico',
      customDescription: 'Protege',
      coinPrice: 350,
      active: true,
    });
  });

  it('toggles a legacy offer above the 500 cap without sending its stock', () => {
    const payload = togglePayload({ ...OFFER, totalStock: 600 }, false);

    expect('totalStock' in payload).toBe(false);
    expect('unlimitedStock' in payload).toBe(false);
  });

  it('leaves the description out of the way when the offer has none', () => {
    const payload = togglePayload({ ...OFFER, customDescription: undefined }, false);

    expect(payload.customDescription).toBeUndefined();
    expect(payload.active).toBe(false);
  });
});
