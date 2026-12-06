import { EVIDENCE_EVENT_CATALOG, EVIDENCE_GROUPS } from '../evidence-catalog';
import {
  EVIDENCE_GROUP_COLORS,
  evidenceCompositionOptions,
  evidenceEventColor,
} from './evidence-dashboard-options';

/** Structural view of the pie series the options builder emits. */
interface PieSeries {
  readonly type: string;
  readonly radius: readonly string[];
  readonly center: readonly string[];
  readonly padAngle: number;
  readonly minAngle: number;
  readonly label: { readonly show: boolean };
  readonly labelLine: { readonly show: boolean };
  readonly itemStyle: {
    readonly borderRadius: number;
    readonly borderColor: string;
    readonly borderWidth: number;
  };
  readonly emphasis: {
    readonly scale: boolean;
    readonly focus: string;
    readonly label: { readonly show: boolean };
  };
  readonly data: readonly {
    readonly name: string;
    readonly itemStyle: { readonly color: string };
    readonly emphasis: { readonly itemStyle: { readonly color: string; readonly opacity: number } };
  }[];
}

const pieOf = (items: Parameters<typeof evidenceCompositionOptions>[0]): PieSeries =>
  (evidenceCompositionOptions(items).series as unknown as PieSeries[])[0];

describe('Evidence composition colors', () => {
  it('uses one stable token per catalog group for every supported event type', () => {
    expect(new Set(Object.values(EVIDENCE_GROUP_COLORS)).size).toBe(EVIDENCE_GROUPS.length);
    const mismatches = Object.entries(EVIDENCE_EVENT_CATALOG)
      .filter(([type, entry]) => evidenceEventColor(type) !== EVIDENCE_GROUP_COLORS[entry.group])
      .map(([type]) => type);
    expect(mismatches).toEqual([]);
  });

  it('uses the simple doughnut with tooltip-only names and stable hover fills', () => {
    const color = EVIDENCE_GROUP_COLORS.ai;
    const pie = pieOf([
      {
        name: 'Tutor request',
        value: 3,
        color,
        selection: { type: 'AI_REQUEST' },
        tooltip: '3 records',
      },
    ]);
    expect(pie.type).toBe('pie');
    expect(pie.radius).toEqual(['48%', '84%']);
    expect(pie.center).toEqual(['50%', '50%']);
    expect(pie.padAngle).toBe(0);
    expect(pie.minAngle).toBe(0);
    expect(pie.label).toEqual({ show: false });
    expect(pie.labelLine).toEqual({ show: false });
    expect(pie.itemStyle).toEqual({
      borderRadius: 0,
      borderColor: 'var(--tpi-surface)',
      borderWidth: 1,
    });
    expect(pie.emphasis.scale).toBe(false);
    expect(pie.emphasis.focus).toBe('none');
    expect(pie.emphasis.label).toEqual({ show: false });
    expect(pie.data[0].itemStyle).toEqual({ color });
    expect(pie.data[0].emphasis.itemStyle.color).toBe(color);
    expect(pie.data[0].emphasis.itemStyle.opacity).toBe(1);
  });

  it('retains sub-one-percent types without merging them, inflating angles or adding angular gaps', () => {
    const items = [1, 999].map((value, index) => ({
      name: `Type ${index}`,
      value,
      color: EVIDENCE_GROUP_COLORS.ai,
      selection: { type: `TYPE_${index}` },
      tooltip: `${value} records`,
    }));
    const pie = pieOf(items);
    expect(pie.padAngle).toBe(0);
    expect(pie.minAngle).toBe(0);
    expect(pie.data.map(datum => datum.name)).toEqual(['Type 0', 'Type 1']);
  });

  it('retains an empty distribution without inventing categories', () => {
    const pie = pieOf([]);
    expect(pie.padAngle).toBe(0);
    expect(pie.data).toEqual([]);
  });
});
