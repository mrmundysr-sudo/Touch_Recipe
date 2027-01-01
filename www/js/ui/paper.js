// The paper the pages are made of, in the same colours as the Android app (ui/art/Paper.kt; tests/paper.test.mjs compares the two).
// Torn edges and painted buttons are small drawings made once for each theme. The browser lays them around a sheet of any size
// (CSS border-image), so nothing has to be measured or redrawn while a page scrolls. The styles that use them are in css/paper.css.

const LIGHT = { page: '#F3EBDB', card: '#FAF3E5', lifted: '#FFFAF0', fiber: '#FFFDF7', heading: '#17392B', ink: '#2A2118', soft: '#5E5145', accent: '#B93719', rule: '#B58A3C', line: '#D9CBB0',
  button: '#C63D22', onButton: '#FFF8EC', green: '#1F4D3A', onGreen: '#F6EBD6', sage: '#DDE4CB', apricot: '#F6DDB8', butter: '#F2DE9F', error: '#A8261C', dark: false };
const DARK = { page: '#17211B', card: '#212E27', lifted: '#2A3931', fiber: '#3C4C42', heading: '#F3E7CF', ink: '#F1E6D0', soft: '#C9BDA5', accent: '#FF9B7A', rule: '#B8954F', line: '#3B4A40',
  button: '#C4452B', onButton: '#FFF8EC', green: '#3B7A5D', onGreen: '#FFFFFF', sage: '#2E4336', apricot: '#4A3A26', butter: '#4B4325', error: '#FFB4AB', dark: true };
const GARDEN = { ...LIGHT, page: '#E9F0E0', card: '#F5F9EE', lifted: '#FCFEF8', heading: '#1C4429', ink: '#14231A', soft: '#465A4B', line: '#C6D5BC', sage: '#D0E2C2', rule: '#7C9440', green: '#2E6B3F', onGreen: '#FFFFFF' };
const HARVEST = { ...LIGHT, page: '#FAE9CF', card: '#FFF5E5', lifted: '#FFFBF2', heading: '#6D260D', ink: '#2E1A0B', soft: '#66472B', line: '#E6CBA0', sage: '#E8E0BC', apricot: '#F8D5A2', green: '#7D3A12', onGreen: '#FFF6E6' };
const BERRY = { ...DARK, page: '#241421', card: '#34212F', lifted: '#412B3C', fiber: '#573C50', heading: '#F9E3F1', ink: '#F7E8F2', soft: '#D9BED1', line: '#523A4C', sage: '#453248', apricot: '#523727', green: '#8A4A7B', rule: '#C3A25E' };
export const PAPERS = { light: LIGHT, dark: DARK, garden: GARDEN, harvest: HARVEST, berry: BERRY };

/** Always the same numbers for the same seed, so a sheet doesn't tear differently each time the app opens. */
const dice = (seed) => { let s = (seed * 2654435761) >>> 0 || 1; return () => { s ^= s << 13; s >>>= 0; s ^= s >>> 17; s ^= s << 5; s >>>= 0; return s / 4294967296; }; };

/** A wandering, slightly ragged line that ends where it began, so pieces of it can be laid end to end along an edge. */
function tear(seed, amp, length) {
  const r = dice(seed), waves = [[1, 0.42], [3, 0.26], [8, 0.13]].map(([times, high]) => [times * 2 * Math.PI / length, high, r() * 2 * Math.PI]), rough = Array.from({ length: Math.ceil(length / 3) }, () => (r() - 0.5) * 0.42);
  return (x) => amp * (waves.reduce((sum, [f, high, at]) => sum + high * Math.sin(x * f + at), 0) + rough[Math.floor((((x % length) + length) % length) / 3) % rough.length]);
}

const SIDE = 240, CORNER = 20;
/** The outline of a torn sheet inside a square of SIDE, `inset` in from the edge. Its sides repeat every SIDE - 2 * CORNER. */
function outline(seed, amp, inset, round) {
  const run = SIDE - 2 * CORNER, t = [0, 1, 2, 3].map((i) => tear(seed * 31 + i + 7, amp, run)), far = SIDE - inset, pts = [];
  const bend = (cx, cy, from) => { for (let i = 1; i < 8; i++) { const a = (from + 90 * i / 8) * Math.PI / 180; pts.push([cx + Math.cos(a) * round, cy + Math.sin(a) * round]); } };
  const near = inset + round;
  for (let x = CORNER; x <= SIDE - CORNER; x += 2.5) pts.push([x, inset + t[0](x - CORNER)]);
  bend(SIDE - near, near, -90);
  for (let y = CORNER; y <= SIDE - CORNER; y += 2.5) pts.push([far + t[1](y - CORNER), y]);
  bend(SIDE - near, SIDE - near, 0);
  for (let x = SIDE - CORNER; x >= CORNER; x -= 2.5) pts.push([x, far + t[2](x - CORNER)]);
  bend(near, SIDE - near, 90);
  for (let y = SIDE - CORNER; y >= CORNER; y -= 2.5) pts.push([inset + t[3](y - CORNER), y]);
  bend(near, near, 180);
  return 'M' + pts.map(([x, y]) => `${x.toFixed(1)} ${y.toFixed(1)}`).join('L') + 'Z';
}

const picture = (width, height, body, extra = '') => `url("data:image/svg+xml,${encodeURIComponent(`<svg xmlns="http://www.w3.org/2000/svg" width="${width}" height="${height}" viewBox="0 0 ${width} ${height}"${extra}>${body}</svg>`)}")`;

/** A torn piece of paper lying on the page: a soft shadow, pale fibre along the tear, and the sheet. */
export function sheet(color, fiber, { seed = 7, dark = false, edge = null } = {}) {
  const outer = outline(seed, 2.6, 7, 11), inner = outline(seed + 3, 2, 8.7, 10), shade = dark ? '#000000' : '#3A2A14';
  const shadow = [1, 2, 3].map((i) => `<path d="${outer}" transform="translate(0 ${(i * 1.25).toFixed(2)})" fill="${shade}" fill-opacity=".055" stroke="${shade}" stroke-opacity=".03" stroke-width="${(i * 1.6).toFixed(1)}"/>`).join('');
  return picture(SIDE, SIDE, `${shadow}<path d="${outer}" fill="${fiber}"/><path d="${inner}" fill="${color}"${edge ? ` stroke="${edge}" stroke-width="1.2"` : ''}/>`);
}

/** A control painted on the page: the colour dries a little deeper at its rim and is never quite even. `pool` is how much deeper: what is hardly seen on red or green would be a gray smudge on pale paper. */
export function paint(color, { seed = 11, edge = null, pool = 0.12 } = {}) {
  const shape = outline(seed, 1.1, 5, 13);
  return picture(SIDE, SIDE, `<defs><radialGradient id="a" cx=".24" cy=".3" r=".5"><stop offset="0" stop-color="#fff" stop-opacity=".10"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></radialGradient><radialGradient id="b" cx=".78" cy=".7" r=".5"><stop offset="0" stop-color="#2A1A08" stop-opacity="${pool}"/><stop offset="1" stop-color="#2A1A08" stop-opacity="0"/></radialGradient></defs>`
    + `<path d="${shape}" transform="translate(0 1.6)" fill="#3A2A14" fill-opacity=".16"/><path d="${shape}" fill="${color}"/><path d="${shape}" fill="url(#a)"/><path d="${shape}" fill="url(#b)"/><path d="${shape}" fill="none" stroke="${edge ?? '#000'}" stroke-opacity="${edge ? 1 : 0.14}" stroke-width="1.2"/>`);
}

/** The torn upper edge of the sheet that lies over the bottom of a photograph. */
export function tornEdge(paper, fiber, { seed = 5, width = 400, height = 26 } = {}) {
  const r = dice(seed), t = tear(seed, 3, width), lean = (r() - 0.5) * 8, phase = r() * 6, line = [];
  for (let x = 0; x <= width; x += 2.5) line.push([x, height * 0.45 + lean * (x / width - 0.5) + Math.sin(x / width * 5.2 + phase) * height * 0.2 + t(x)]);
  const below = (dy) => 'M' + line.map(([x, y], i) => `${x} ${(y + dy(i)).toFixed(1)}`).join('L') + `L${width} ${height + 1}L0 ${height + 1}Z`;
  return picture(width, height, `<path d="${below(() => -2)}" fill="#000" fill-opacity=".12"/><path d="${below(() => 0)}" fill="${fiber}"/><path d="${below((i) => 2.4 * (0.6 + 0.8 * Math.abs(Math.sin(i * 0.9 + phase))))}" fill="${paper}"/>`, ' preserveAspectRatio="none"');
}

const drawn = new Map();
/** Everything css/paper.css needs for a theme, as CSS variables. Drawn once and kept. */
export function paperVariables(theme) {
  if (drawn.has(theme)) return drawn.get(theme);
  const p = PAPERS[theme] ?? LIGHT, v = {};
  for (const [name, color] of Object.entries(p)) if (typeof color === 'string') v[`--p-${name}`] = color;
  Object.assign(v, {
    '--sheet': sheet(p.card, p.fiber, { seed: 7, dark: p.dark }), '--sheet-lifted': sheet(p.lifted, p.fiber, { seed: 12, dark: p.dark }), '--sheet-sage': sheet(p.sage, p.fiber, { seed: 21, dark: p.dark }), '--sheet-apricot': sheet(p.apricot, p.fiber, { seed: 33, dark: p.dark }),
    '--paint-main': paint(p.button, { seed: 11 }), '--paint-green': paint(p.green, { seed: 17 }), '--paint-paper': paint(p.lifted, { seed: 23, edge: p.rule, pool: 0.03 }), '--torn-edge': tornEdge(p.page, p.fiber),
    // the pages' own names for ink and green, readable on this theme's paper
    '--p-green-ink': p.dark ? (theme === 'berry' ? '#E6A8D7' : '#9FD6B7') : p.green, '--p-on-green-ink': p.dark ? p.page : p.onGreen,
  });
  drawn.set(theme, v);
  return v;
}
export function applyPaper(root, theme) { for (const [name, value] of Object.entries(paperVariables(theme))) root.style.setProperty(name, value); root.dataset.paper = (PAPERS[theme] ?? LIGHT).dark ? 'dark' : 'light'; }
