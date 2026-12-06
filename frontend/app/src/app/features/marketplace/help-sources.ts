import type { HelpSources } from '../../core/ui/help-hint/help-hint.models';
import type { MARKET_CATALOG_HELP_TOPICS, MARKETPLACE_HELP_TOPICS } from './help-topics';

const OWNER = 'defined by the module team, 2026-11-01';

export const MARKETPLACE_HELP_SOURCES: Readonly<
  Record<keyof typeof MARKETPLACE_HELP_TOPICS, HelpSources>
> = {
  reservedCoins: [
    '2026-PIV-TPI-FE:src/app/features/marketplace/ui/course-market-header/course-market-header.component.ts',
    '2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.header.wallet.tooltip)',
    OWNER,
  ],
  auctions: [
    '2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.studentAuctions.subtitle)',
    OWNER,
  ],
  communityGoals: [
    '2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.dashboard.communityDescription)',
    OWNER,
  ],
  chests: [
    '2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.dashboard.chestsDescription)',
    OWNER,
  ],
  manageOffers: [
    '2026-PIV-TPI-FE:src/app/features/marketplace/pages/publish-offer-page/publish-offer-page.component.ts',
    '2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.manage.form.priceLabel)',
    OWNER,
  ],
  manageAuctions: [
    '2026-PIV-TPI-FE:src/app/features/marketplace/pages/auction-form-page/auction-form-page.component.ts',
    '2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.auctions.manage.form.startingPriceLabel)',
    OWNER,
  ],
  manageGoals: [
    '2026-PIV-TPI-FE:src/app/features/marketplace/pages/publish-goal-page/publish-goal-page.component.ts',
    '2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.goals.manage.createSubtitle)',
    OWNER,
  ],
  offerPick: ['2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.help.offerPick.step1)', OWNER],
  offerGeneral: [
    '2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.help.offerGeneral.step1)',
    OWNER,
  ],
  offerPricing: [
    '2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.help.offerPricing.step1)',
    OWNER,
  ],
  offerDuration: [
    '2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.help.offerDuration.step1)',
    OWNER,
  ],
  auctionType: [
    '2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.help.auctionType.step1)',
    OWNER,
  ],
  auctionInfo: [
    '2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.help.auctionInfo.step1)',
    OWNER,
  ],
  auctionRules: [
    '2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.help.auctionRules.step1)',
    OWNER,
  ],
  auctionRebid: [
    '2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.help.auctionRebid.step1)',
    'tpi-market:src/main/java/ar/edu/utn/frc/tup/p4/dtos/auction/AuctionLaunchDto.java (allow_rebid_after_withdrawal)',
    'defined by the module team, 2026-11-10',
  ],
  auctionLaunch: [
    '2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.help.auctionLaunch.step1)',
    OWNER,
  ],
  goalInfo: ['2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.help.goalInfo.step1)', OWNER],
  goalBenefit: [
    '2026-PIV-TPI-FE:src/assets/i18n/es.json (marketplace.help.goalBenefit.step1)',
    OWNER,
  ],
};

/** Who proposed the texts; Mercado, which owns the concept, still has to approve them. */
const PROPOSED = 'proposed by the module team (Group 12, Accounting), 2026-11-01';

/** Evidence behind each help; only the spec reads this file, so it stays out of the bundle. */
export const MARKET_CATALOG_HELP_SOURCES: Readonly<
  Record<keyof typeof MARKET_CATALOG_HELP_TOPICS, HelpSources>
> = {
  catalog: [
    '2026-PIV-TPI-FE:src/app/features/marketplace/data-access/catalog-manage.service.ts (mapOffer)',
    PROPOSED,
  ],
  catalogSpent: [
    '2026-PIV-TPI-FE:src/app/features/accounting/pages/staff-economy-page/staff-economy.service.ts (storeSalesResource: total_coins_spent of tpi-market sales/summary)',
    PROPOSED,
  ],
};
