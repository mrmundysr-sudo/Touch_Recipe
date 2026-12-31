// Puts the pieces the PDF probe found in reading order with the app's own reader, and compares the recipe with the one that is on the page.
// node judge_pdf.mjs <pieces.txt> <name>     node judge_pdf.mjs make <folder>: writes the pages the probe reads
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs';
import * as Layout from '../../www/js/engine/layout.js';
import * as Text from '../../www/js/engine/textparser.js';
const [file, name] = process.argv.slice(2);
const LEFT = ['2 cups flour', '1/2 cup butter', '3 eggs', '1 cup sugar', 'Juice of 2 lemons'], RIGHT = ['Heat the oven to 350 F.', 'Press the crust into a pan.', 'Bake for 25 minutes.'];
if (file === 'make') {
  const { twoColumnPdf } = await import('../../www/js/tour.js'); mkdirSync(name, { recursive: true }); writeFileSync(`${name}/rows.pdf`, twoColumnPdf(), 'latin1');
  const list = (tag, a) => `<${tag}>${a.map((t) => `<li>${t}</li>`).join('')}</${tag}>`, page = (cols) => `<!doctype html><meta charset="utf-8"><style>body{font:15px Georgia;margin:40px}main{display:${cols ? 'grid;grid-template-columns:1fr 1fr;gap:60px' : 'block'}}</style><h1>Lemon Bars</h1><p>Grandma’s own, from the blue notebook.</p><main><section><h2>Ingredients</h2>${list('ul', LEFT)}</section><section><h2>Directions</h2>${list('ol', RIGHT)}</section></main>`;
  writeFileSync(`${name}/browser.html`, page(false)); writeFileSync(`${name}/browser2.html`, page(true)); process.exit(0);
}
const lines = JSON.parse(readFileSync(file, 'utf8').split('\n').find((l) => l.startsWith(`${process.argv[4] ?? 'PIECES'} `)).slice(7)), text = Layout.read(lines), d = Text.parse(text).recipe;
const plain = (s) => s.toLowerCase().replace(/½/g, '1/2').replace(/\s+/g, ' ').trim(), said = [d.title, ...d.ingredients.map((i) => i.text), ...d.directions.map((x) => x.text)].map(plain), want = ['Lemon Bars', ...LEFT, ...RIGHT].map(plain), lost = want.filter((w) => !said.some((s) => s.includes(w)));
console.log(`${lost.length ? 'FAIL' : 'ok  '}  ${name}: ${want.length - lost.length} of ${want.length} lines right${lost.length ? `; not found: ${lost.join(' | ')}\n--- read as\n${text}\n---` : ''}`);
process.exit(lost.length ? 1 : 0);
