import type { RegionalFormatService } from '../../../core/format';
import { I18nPort } from '../../../core/i18n';
import {
  BackendInventoryItem,
  BackendItemStatus,
} from '../../accounting/data-access/accounting-http/backend-accounting.dto';

const KNOWN_ITEM_TYPES = new Set(['SHIELD', 'BOOST_XP', 'BOOST_COINS', 'LIFE', 'LOOT_CHEST']);

const STATUS_TONES: Record<BackendItemStatus, InventoryStatusView['tone']> = {
  AVAILABLE: 'success',
  EQUIPPED: 'primary',
  RESERVED: 'gold',
  CONSUMED: 'neutral',
};

/** How an item status is shown: its label and badge tone. */
export interface InventoryStatusView {
  readonly label: string;
  readonly tone: 'success' | 'primary' | 'gold' | 'neutral';
}

/** One owned item of the course inventory, ready to render. */
export interface CourseInventoryItemView {
  readonly id: string;
  readonly name: string;
  readonly typeLabel: string;
  readonly status: InventoryStatusView;
  /** `DD/MM/YYYY` of the purchase, or `''` when unknown. */
  readonly acquiredOn: string;
}

/** Status order of the list: usable items first, consumed ones last. */
const STATUS_ORDER: Record<BackendItemStatus, number> = {
  AVAILABLE: 0,
  EQUIPPED: 1,
  RESERVED: 2,
  CONSUMED: 3,
};

/**
 * Maps the Accounting inventory of a course to the rows of the market
 * inventory: usable items first, then newest first within each status.
 * Item types are an open catalog, so an unknown type shows its raw code.
 * @param i18n translation port, read in the active language
 * @param items the Accounting inventory of the course
 * @returns the rows to render
 */
export function toCourseInventoryView(
  i18n: I18nPort,
  format: Pick<RegionalFormatService, 'date'>,
  items: readonly BackendInventoryItem[],
): CourseInventoryItemView[] {
  return [...items]
    .sort(
      (a, b) =>
        (STATUS_ORDER[a.status] ?? 9) - (STATUS_ORDER[b.status] ?? 9) ||
        (Date.parse(b.createdDatetime ?? '') || 0) - (Date.parse(a.createdDatetime ?? '') || 0),
    )
    .map(item => ({
      id: item.itemInstanceId,
      name: item.itemName,
      typeLabel: KNOWN_ITEM_TYPES.has(item.itemType)
        ? i18n.t(`marketplace.misc.inventory.type.${item.itemType}`)
        : item.itemType,
      status:
        item.status in STATUS_TONES
          ? {
              label: i18n.t(`marketplace.misc.inventory.status.${item.status}`),
              tone: STATUS_TONES[item.status],
            }
          : { label: item.status ?? '', tone: 'neutral' },
      acquiredOn: formatDay(item.createdDatetime, format),
    }));
}

/**
 * Purchase day as the user sees it (`DD/MM/YYYY`). A timestamp with a zone
 * (`Z` or an offset) is shown in the browser's local day, so a purchase at
 * 22:30 in UTC-3 does not show up as the next day; a timestamp without a zone
 * is assumed to be local and keeps its written day.
 *
 * Limitation: the Accounting contract does not document what `createdDatetime`
 * serializes (`Instant`/`OffsetDateTime` vs `LocalDateTime`). If the backend
 * sent a zoneless server time (UTC in a container), the zoneless branch would
 * show the server's day, not the user's.
 */
export function formatDay(
  dateTime: string | null | undefined,
  format: Pick<RegionalFormatService, 'date'>,
): string {
  if (!dateTime) {
    return '';
  }
  const match = /^(\d{4})-(\d{2})-(\d{2})/.exec(dateTime);
  if (!match) {
    return '';
  }
  if (/(Z|[+-]\d{2}:?\d{2})$/i.test(dateTime)) {
    const time = Date.parse(dateTime);
    if (!Number.isNaN(time)) {
      return format.date(new Date(time));
    }
  }
  return format.date(match[0], 'UTC');
}
