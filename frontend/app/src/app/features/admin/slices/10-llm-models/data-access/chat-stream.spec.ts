import { parseSse } from './chat-stream';

describe('parseSse', () => {
  it('keepsTheLineBreaksOfAMultiLineAnswer', () => {
    // Spring writes every newline of the provider text as its own `data:` field.
    const parsed = parseSse('event:delta\ndata:Hola\ndata:\ndata:mundo\n\nevent:done\ndata:\n\n');

    expect(parsed.events).toEqual([{ type: 'delta', text: 'Hola\n\nmundo' }, { type: 'done' }]);
    expect(parsed.rest).toBe('');
  });

  it('waitsForTheBlankLineThatEndsAnEvent', () => {
    const first = parseSse('event:delta\ndata:Ho');
    expect(first.events).toEqual([]);
    expect(first.rest).toBe('event:delta\ndata:Ho');

    const second = parseSse(`${first.rest}la\n\n`);
    expect(second.events).toEqual([{ type: 'delta', text: 'Hola' }]);
    expect(second.rest).toBe('');
  });

  it('readsCRLFLineEndings', () => {
    const parsed = parseSse('event:delta\r\ndata:Hola\r\n\r\nevent:done\r\ndata:\r\n\r\n');

    expect(parsed.events).toEqual([{ type: 'delta', text: 'Hola' }, { type: 'done' }]);
  });

  it('dropsTheOneSpaceTheFormatAllowsAfterData', () => {
    expect(parseSse('event:delta\ndata: Hola\n\n').events).toEqual([
      { type: 'delta', text: 'Hola' },
    ]);
    // Only one: a second space is part of the provider text.
    expect(parseSse('event:delta\ndata:  Hola\n\n').events).toEqual([
      { type: 'delta', text: ' Hola' },
    ]);
  });

  it('ignoresCommentsAndUnknownEvents', () => {
    const parsed = parseSse(': keep-alive\n\nevent:ping\ndata:1\n\nevent:delta\ndata:Hola\n\n');

    expect(parsed.events).toEqual([{ type: 'delta', text: 'Hola' }]);
  });

  it('keepsTheTextAfterABlankLineInsideADelta', () => {
    // The provider text is written verbatim in one `data:` field: a blank line inside it arrives
    // as a block with no `event:` field, and it is still part of the answer.
    const parsed = parseSse('event:delta\ndata:Hola\n\nmundo\n\nevent:done\ndata:\n\n');

    expect(parsed.events).toEqual([
      { type: 'delta', text: 'Hola' },
      { type: 'delta', text: '\n\nmundo' },
      { type: 'done' },
    ]);
  });

  it('keepsTheTextOfAContinuationVerbatim', () => {
    // A `:` line, a quoted `data:` line and a quoted `event:` line are answer, not protocol: the
    // continuation keeps them exactly as they arrived.
    const parsed = parseSse(
      [
        'event:delta',
        'data:Hola',
        '',
        'mundo',
        ': nota',
        'data: citado',
        'event: falso',
        '',
        'event:done',
        'data:',
        '',
        '',
      ].join('\n'),
    );

    expect(parsed.events).toEqual([
      { type: 'delta', text: 'Hola' },
      { type: 'delta', text: '\n\nmundo\n: nota\ndata: citado\nevent: falso' },
      { type: 'done' },
    ]);
  });

  it('keepsARunOfBlankLinesOfTheAnswer', () => {
    const three = parseSse('event:delta\ndata:a\n\n\nb\n\n');
    expect(three.events).toEqual([
      { type: 'delta', text: 'a' },
      { type: 'delta', text: '\n\n\nb' },
    ]);

    const four = parseSse('event:delta\ndata:a\n\n\n\nb\n\n');
    expect(four.events).toEqual([
      { type: 'delta', text: 'a' },
      { type: 'delta', text: '\n\n' },
      { type: 'delta', text: '\n\nb' },
    ]);
  });

  it('keepsTheTextThatContinuesADeltaFromThePreviousChunk', () => {
    const first = parseSse('event:delta\ndata:Hola\n\n');
    expect(first.lastType).toBe('delta');

    // A chunk boundary can fall right where the text had its blank line.
    const second = parseSse('mundo\n\n', first.lastType);

    expect(second.events).toEqual([{ type: 'delta', text: '\n\nmundo' }]);
  });

  it('keepsUnicodeSplitBetweenChunks', () => {
    const emoji = '🙂';
    const first = parseSse(`event:delta\ndata:a${emoji.slice(0, 1)}`);
    expect(first.events).toEqual([]);

    const second = parseSse(`${first.rest}${emoji.slice(1)}b\n\n`);

    expect(second.events).toEqual([{ type: 'delta', text: `a${emoji}b` }]);
  });

  it('doesNotTurnTextAfterTheEndOfTheStreamIntoAnAnswer', () => {
    const parsed = parseSse('event:done\ndata:\n\nmundo\n\n');

    expect(parsed.events).toEqual([{ type: 'done' }]);
  });

  it('readsTheTokenUsageOnlyWhenTheDoneEventCarriesIt', () => {
    expect(parseSse('event:done\ndata:\n\n').events).toEqual([{ type: 'done' }]);
    expect(parseSse('event:done\ndata:{"input_tokens":3,"output_tokens":2}\n\n').events).toEqual([
      { type: 'done', tokens: { inputTokens: 3, outputTokens: 2 } },
    ]);
  });
});
