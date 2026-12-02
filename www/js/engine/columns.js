// Reading order for a picture with columns. Lines come back from the reader top to bottom, so two columns of ingredients are interleaved row by row
// (soda, shortening, sugar, cinnamon, ...). A page reads the left column first and then the right one.
// A block of columns is only recognised when it is unmistakable: at least `minRows` consecutive rows that each hold two sizeable lines with a clear
// gap between them, the left lines all starting at the same x and the right lines all starting at the same x. Anything else (a table of amounts and
// percentages whose right-hand numbers do not line up, a full-width paragraph, a centred title) is left exactly where it was.
// Lines are { box:{x,y,w,h} } with boxes as 0-1 fractions of the picture; the same objects come back, reordered.

const yc = (b) => b.y + b.h / 2;
const median = (a) => { const s = [...a].sort((x, y) => x - y); return s.length ? s[Math.floor(s.length / 2)] : 0; };

export function columnOrder(lines, { minRows = 3, gap = 0.035, align = 0.03, minWidth = 0.06 } = {}) {
  const ls = [...lines].sort((a, b) => (yc(a.box) - yc(b.box)) || (a.box.x - b.box.x));
  const rows = [];
  for (const l of ls) {
    const r = rows[rows.length - 1];
    if (r && Math.abs(yc(l.box) - r.yc) <= 0.6 * Math.max(l.box.h, r.h)) { r.lines.push(l); r.yc = r.lines.reduce((n, x) => n + yc(x.box), 0) / r.lines.length; r.h = Math.max(r.h, l.box.h); }
    else rows.push({ lines: [l], yc: yc(l.box), h: l.box.h });
  }
  rows.forEach((r) => r.lines.sort((a, b) => a.box.x - b.box.x));
  const isPair = (r) => r.lines.length === 2 && r.lines[0].box.w >= minWidth && r.lines[1].box.w >= minWidth && (r.lines[1].box.x - (r.lines[0].box.x + r.lines[0].box.w)) >= gap;
  const out = [];
  let i = 0;
  while (i < rows.length) {
    if (!isPair(rows[i])) { out.push(...rows[i].lines); i++; continue; }
    const L0 = rows[i].lines[0].box.x, R0 = rows[i].lines[1].box.x;
    const left = [], right = []; let pairs = 0, j = i;
    for (; j < rows.length; j++) {
      const r = rows[j];
      if (j > i && (r.yc - rows[j - 1].yc) > 2.2 * Math.max(r.h, rows[j - 1].h)) break;       // a blank line or a heading ends the block
      if (isPair(r) && Math.abs(r.lines[0].box.x - L0) <= align && Math.abs(r.lines[1].box.x - R0) <= align) { left.push(r.lines[0]); right.push(r.lines[1]); pairs++; }
      else if (r.lines.length === 1 && Math.abs(r.lines[0].box.x - L0) <= align && r.lines[0].box.x + r.lines[0].box.w < R0 - gap / 2) left.push(r.lines[0]);   // the left column goes on alone
      else if (r.lines.length === 1 && Math.abs(r.lines[0].box.x - R0) <= align) right.push(r.lines[0]);                                                          // or the right one does
      else break;
    }
    if (pairs >= minRows) { out.push(...left, ...right); i = j; }
    else { out.push(...rows[i].lines); i++; }
  }
  return out;
}

/** True when the order of `after` differs from `before` (so the screen can say columns were found). */
export const reordered = (before, after) => before.length !== after.length || before.some((l, k) => l !== after[k]);
