// A plain-text report of how a picture was read, for testing: what size the app received, what each of the two reads returned, which one was
// used for each line, the other readings Apple considered, and any word the reader could not place. Pure logic; it stays on the phone unless the
// person shares it. Frames are the ones the import builds: { width, height, lines (merged), reads: { raw, clahe }, mergeStats }.

const pct = (n, d) => (d ? Math.round((100 * n) / d) : 0);
const clip = (t, n = 90) => { const s = String(t ?? '').replace(/\s+/g, ' ').trim(); return s.length > n ? s.slice(0, n - 1) + '…' : s; };
const kb = (b) => (b ? `${Math.round(b / 1024)} KB` : 'size unknown');

export function readingReport(frames, { label = 'picture' } = {}) {
  const out = ['Touch Recipe reading report (made on this phone; nothing is sent unless you share it)', ''];
  (frames || []).forEach((f, i) => {
    const raw = f.reads && f.reads.raw, enh = f.reads && f.reads.clahe, st = f.mergeStats || {};
    out.push(`${label} ${i + 1}: ${f.width || (raw && raw.width) || '?'} x ${f.height || (raw && raw.height) || '?'} px, file ${kb(raw && raw.bytes)}`);
    out.push(`lines read: plain ${raw ? raw.lines.length : '?'}, enhanced ${enh ? enh.lines.length : '?'}; used ${f.lines.length} (both agreed ${st.agreed || 0}, plain won ${st.pickedRaw || 0}, enhanced won ${st.pickedClahe || 0}, only plain ${st.onlyRaw || 0}, only enhanced ${st.onlyClahe || 0})`);
    const est = [raw, enh].filter(Boolean).reduce((n, r) => n + r.lines.reduce((m, l) => m + l.words.filter((w) => w.est).length, 0), 0);
    const rebuilt = [raw, enh].filter(Boolean).reduce((n, r) => n + r.lines.filter((l) => l.rebuilt).length, 0);
    out.push(`reads used: plain, enhanced${f.reads && f.reads.pad ? ', padded' : ''}${f.reads && f.reads.up2pad ? ', enlarged+padded' : ''}; lines changed by the vote: ${st.voteReplaced || 0}, lines added by the vote: ${st.voteAdded || 0}`);
    out.push(`spelling repairs: ${(st.spelled || []).length ? st.spelled.map((x) => `${x.from} -> ${x.to}`).join(', ') : 'none'}; columns found and reordered: ${st.columns ? 'yes' : 'no'}`);
    const splitLines = [raw, enh].filter(Boolean).flatMap((r, ri) => r.lines.filter((l) => l.split).map((l) => `${ri ? 'enhanced' : 'plain'}: apple returned ${l.split} lines as one tall block "${l.tallText}"; re-read as "${l.text}"`));
    out.push(`tall blocks cut back into lines and re-read: ${splitLines.length ? `${splitLines.length}` : 'none'}`);
    splitLines.slice(0, 12).forEach((x) => out.push('  ' + x));
    out.push(`words whose position was estimated: ${est}; lines whose words were rebuilt from the text: ${rebuilt}`);
    out.push('');
    out.push('lines, top to bottom   (source: both | plain | enhanced; confidence; text)');
    const lines = [...f.lines].sort((a, b) => (a.box.y - b.box.y) || (a.box.x - b.box.x));
    const nm = (x) => (x === 'raw' ? 'plain' : x === 'clahe' ? 'enhanced' : x === 'vote' ? 'vote' : x || '?');
    lines.forEach((l, k) => {
      const y = `${String(pct(l.box.y, 1)).padStart(2)}%`;
      out.push(`${String(k + 1).padStart(3)} ${y} [${nm(l.source)}] ${(typeof l.conf === 'number' ? l.conf.toFixed(2) : '?')}  ${clip(l.text)}`);
      if (l.alt && l.alt.text) out.push(`        other read (${nm(l.alt.source)}, ${typeof l.alt.conf === 'number' ? l.alt.conf.toFixed(2) : '?'}): ${clip(l.alt.text)}`);
      if (l.flag) out.push(`        flagged: ${l.flag.type}`);
    });
    // what Apple considered besides the answer it gave, for lines it was not sure of
    const alts = [];
    for (const [name, r] of [['plain', raw], ['enhanced', enh]]) if (r) for (const l of r.lines) if (l.alts && l.alts.length && l.conf < 0.9) alts.push(`${name} (${l.conf.toFixed(2)}) "${clip(l.text, 60)}"  also considered: ${l.alts.map((a) => `"${clip(a.t, 60)}" ${Number(a.c).toFixed(2)}`).join(' | ')}`);
    if (alts.length) { out.push(''); out.push('lines Apple was unsure of, and the other readings it considered:'); alts.slice(0, 40).forEach((a) => out.push('  ' + a)); }
    out.push('');
  });
  return out.join('\n');
}
