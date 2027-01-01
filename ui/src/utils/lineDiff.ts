export interface DiffLine {
  type: 'same' | 'removed' | 'added';
  text: string;
  /** The number in the old file, or for an added line in the new one, counted from 0. */
  index: number;
}

/** Above this the exact comparison takes too long for a browser. */
const MAX_CELLS = 4_000_000;

/** What changes between two versions of a source, line by line. */
export function lineDiff(before: string, after: string): DiffLine[] {
  // a file from Windows differs in every line end otherwise
  const a = before.split(/\r?\n/);
  const b = after.split(/\r?\n/);

  let start = 0;
  while (start < a.length && start < b.length && a[start] === b[start]) start++;
  let end = 0;
  while (end < a.length - start && end < b.length - start && a[a.length - 1 - end] === b[b.length - 1 - end]) end++;

  const rows = a.length - start - end;
  const columns = b.length - start - end;
  const lines: DiffLine[] = [];
  for (let i = 0; i < start; i++) lines.push({ type: 'same', text: a[i]!, index: i });

  let i = 0;
  let j = 0;
  if (rows * columns <= MAX_CELLS) {
    // common[i][j]: how many lines the rest of both have in common
    const width = columns + 1;
    const common = new Uint32Array((rows + 1) * width);
    for (let r = rows - 1; r >= 0; r--) {
      for (let c = columns - 1; c >= 0; c--) {
        common[r * width + c] = a[start + r] === b[start + c]
          ? common[(r + 1) * width + c + 1]! + 1
          : Math.max(common[(r + 1) * width + c]!, common[r * width + c + 1]!);
      }
    }
    while (i < rows && j < columns) {
      if (a[start + i] === b[start + j]) {
        lines.push({ type: 'same', text: a[start + i]!, index: start + i });
        i++;
        j++;
      } else if (common[(i + 1) * width + j]! >= common[i * width + j + 1]!) {
        lines.push({ type: 'removed', text: a[start + i]!, index: start + i });
        i++;
      } else {
        lines.push({ type: 'added', text: b[start + j]!, index: start + j });
        j++;
      }
    }
  }
  for (; i < rows; i++) lines.push({ type: 'removed', text: a[start + i]!, index: start + i });
  for (; j < columns; j++) lines.push({ type: 'added', text: b[start + j]!, index: start + j });
  for (let k = a.length - end; k < a.length; k++) lines.push({ type: 'same', text: a[k]!, index: k });
  return lines;
}
