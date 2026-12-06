import type { ItemKind } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../core/i18n';
import { AuctionLot } from './auction-manage.models';
import { auctionItemKind, auctionLotSummary } from './auction-manage-view';
import { ItemType } from './catalog-manage.models';
import { GoalBenefitType, GoalExternalBenefit, GoalRewardItem } from './course-goals-manage.models';
import { externalBenefitIconOf } from './goal-benefit-art';
import { ItemIcon, itemIconOf } from './item-icon';
import { describeOfferEffect, OfferEffectLine } from './offer-effect.text';

export type MarketBenefitType = GoalBenefitType;

/** A market item benefit (inventory reward or auction lot). */
export interface MarketBenefitItem {
  readonly type: 'ITEM';
  readonly name: string;
  readonly description?: string | null;
  readonly itemType?: ItemType | null;
  readonly itemKind: ItemKind;
  readonly itemIcon: ItemIcon;
  readonly summary: string;
  readonly lines: readonly OfferEffectLine[];
}

/** An external reward (grade bonus, assignment exemption, etc.) managed directly by the professor. */
export interface MarketBenefitExternal {
  readonly type: 'EXTERNAL';
  readonly title: string;
  readonly description?: string | null;
  readonly badgeLabel: string;
  /** Sprite drawn as the benefit's art: the picked one, or the trophy. */
  readonly icon: ItemKind;
}

export type MarketBenefit = MarketBenefitItem | MarketBenefitExternal;

/** Input accepted by `resolveGoalBenefit`. */
export interface GoalBenefitSource {
  readonly benefitType?: GoalBenefitType | null;
  readonly rewardItem?: GoalRewardItem | null;
  readonly externalBenefit?: GoalExternalBenefit | null;
}

/**
 * Resolves a collective goal's reward into a unified `MarketBenefit` model.
 * If the benefit is an ITEM, resolves its icon, name, description, summary and configuration lines.
 * If the benefit is EXTERNAL, resolves its title, description and translated external badge label.
 */
export function resolveGoalBenefit(
  i18n: I18nPort,
  goal: GoalBenefitSource | null | undefined,
): MarketBenefit | null {
  if (!goal?.benefitType) return null;

  if (goal.benefitType === 'EXTERNAL') {
    const ext = goal.externalBenefit;
    const rawTitle = ext?.title?.trim();
    const rawDesc = ext?.description?.trim();
    if (!rawTitle && !rawDesc) return null;

    let title = i18n.t('marketplace.goals.manage.benefitType.EXTERNAL');
    if (rawTitle) {
      title = rawTitle;
    }

    let description: string | null = null;
    if (rawDesc) {
      description = rawDesc;
    }

    return {
      type: 'EXTERNAL',
      title,
      description,
      badgeLabel: i18n.t('marketplace.goals.manage.benefitType.EXTERNAL'),
      icon: externalBenefitIconOf(ext),
    };
  }

  if (goal.benefitType === 'ITEM') {
    const item = goal.rewardItem;
    if (!item) return null;
    const itemType = item.itemType;
    const typeLabel = itemType ? i18n.t(`marketplace.professor.itemType.${itemType}`) : '';
    const customName = item.customName?.trim();
    let name = i18n.t('marketplace.professor.auctions.lot.unnamed');
    if (typeLabel) {
      name = typeLabel;
    }
    if (customName) {
      name = customName;
    }

    const customDesc = item.customDescription?.trim();
    let description: string | null = null;
    if (customDesc) {
      description = customDesc;
    }

    const itemKind = auctionItemKind(itemType);
    const itemIcon = itemIconOf(itemType, item, item.configuration);
    const summary = auctionLotSummary(i18n, {
      itemType: itemType ?? 'SHIELD',
      configuration: item.configuration,
    });
    const lines = describeOfferEffect(i18n, {
      itemType,
      configuration: item.configuration,
    });

    return {
      type: 'ITEM',
      name,
      description,
      itemType,
      itemKind,
      itemIcon,
      summary,
      lines,
    };
  }

  return null;
}

/**
 * Resolves an auction's lot into a unified `MarketBenefitItem` model.
 */
export function resolveAuctionBenefit(
  i18n: I18nPort,
  lot: AuctionLot | null | undefined,
): MarketBenefitItem | null {
  if (!lot) return null;
  const itemType = lot.itemType;
  const typeLabel = itemType ? i18n.t(`marketplace.professor.itemType.${itemType}`) : '';
  const lotName = lot.name?.trim();
  let name = i18n.t('marketplace.professor.auctions.lot.unnamed');
  if (typeLabel) {
    name = typeLabel;
  }
  if (lotName) {
    name = lotName;
  }

  const lotDesc = lot.description?.trim();
  let description: string | null = null;
  if (lotDesc) {
    description = lotDesc;
  }

  const itemKind = auctionItemKind(itemType);
  const itemIcon = itemIconOf(itemType, lot, lot.configuration);
  const summary = auctionLotSummary(i18n, lot);
  const lines = describeOfferEffect(i18n, {
    itemType,
    configuration: lot.configuration,
  });

  return {
    type: 'ITEM',
    name,
    description,
    itemType,
    itemKind,
    itemIcon,
    summary,
    lines,
  };
}
