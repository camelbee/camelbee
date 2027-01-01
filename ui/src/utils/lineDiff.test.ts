import { describe, expect, it } from 'vitest';
import { lineDiff } from './lineDiff';

const short = (before: string, after: string) =>
  lineDiff(before, after).map((l) => `${{ same: ' ', removed: '-', added: '+' }[l.type]}${l.text}`);

describe('lineDiff', () => {
  it('shows what goes and what comes', () => {
    expect(short('a\nb\nc', 'a\nB\nc')).toEqual([' a', '-b', '+B', ' c']);
    expect(short('a\nc', 'a\nb\nc')).toEqual([' a', '+b', ' c']);
    expect(short('a\nb\nc', 'c')).toEqual(['-a', '-b', ' c']);
    expect(short('a\nb', 'a\nb')).toEqual([' a', ' b']);
    expect(short('1\nx\n2\ny\n3', '1\n2\n3\nz')).toEqual([' 1', '-x', ' 2', '-y', ' 3', '+z']);
  });

  it('numbers removed lines as in the old file and added lines as in the new one', () => {
    expect(lineDiff('a\nb\nc', 'x\ny\na\nc').map((l) => [l.type, l.index])).toEqual([
      ['added', 0], ['added', 1], ['same', 0], ['removed', 1], ['same', 2],
    ]);
  });

  it('does not see other line ends as a change', () => {
    expect(short('a\r\nb\r\n', 'a\nb\n')).toEqual([' a', ' b', ' ']);
  });

  it('always leads from the one version to the other, also for a very large source', () => {
    const random = (n: number, seed: number) =>
      Array.from({ length: n }, (_, i) => String((i * seed + (i % 7) * 13) % 9)).join('\n');
    for (const [before, after] of [[random(60, 5), random(50, 7)], [random(2500, 5), random(2400, 4)]] as const) {
      const diff = lineDiff(before, after);
      expect(diff.filter((l) => l.type !== 'added').map((l) => l.text).join('\n')).toBe(before);
      expect(diff.filter((l) => l.type !== 'removed').map((l) => l.text).join('\n')).toBe(after);
    }
  });
});
