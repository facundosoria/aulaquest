import { describe, expect, it } from 'vitest';

import {
  CHAT_EMOJI_CODE_POINTS,
  CHAT_EMOJI_GROUPS,
  CHAT_EMOJIS,
  displayEmoji,
} from './chat-emoji.catalog';

/**
 * The agreed list, character by character as the backend has it (PR #276). It is copied here on
 * purpose: it is the contract between the two halves of the feature, so a change on either side
 * has to be made on both and this literal is what catches the difference.
 */
const AGREED =
  '😀😃😄😁😆😅😂🤣😊😇🙂🙃😉😌😍🥰😘😗😙😚😋😛😜🤪😝🤗🤭🤔🤨😐😑😶😏😒🙄😬😔😪😴😷🤒🤕🤢🥵🥶🥴😵🤯🤠🥳😎🤓🧐😕😟🙁😮😲😳🥺😢😭😱😖😞😓😩😫🥱😤😡😠🤬👍👎👏🙌🙏🤝✌🤞🤟🤘👌👋🤙💪👀✋❤🧡💛💚💙💜🖤🤍💔💯🔥✨🎉⭐';

describe('chat emoji catalog', () => {
  it('has the 103 agreed emojis, in the agreed order and once each', () => {
    expect([...AGREED]).toHaveLength(103);
    expect(new Set([...AGREED]).size).toBe(103);
    expect([...CHAT_EMOJIS].join('')).toBe(AGREED);
  });

  it('splits the list in the four groups the picker shows', () => {
    expect(CHAT_EMOJI_GROUPS.map(group => [group.id, group.emojis.length])).toEqual([
      ['faces', 60],
      ['sad', 13],
      ['gestures', 16],
      ['hearts', 14],
    ]);
  });

  it('keeps the four groups in the order of the agreed list', () => {
    expect(CHAT_EMOJI_GROUPS.map(group => group.emojis[0]).join('')).toBe('😀😢👍❤');
  });

  it('holds the 103 allowed code points', () => {
    expect(CHAT_EMOJI_CODE_POINTS.size).toBe(103);
  });

  it('adds the emoji variation selector only where the glyph needs it to render in colour', () => {
    expect(displayEmoji('\u2764')).toBe('\u2764\uFE0F');
    expect(displayEmoji('\u270C')).toBe('\u270C\uFE0F');
    expect(displayEmoji('😀')).toBe('😀');
    expect(displayEmoji('✋')).toBe('✋');
  });
});
