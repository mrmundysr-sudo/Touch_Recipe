// The two apps are painted from one box of colours and one set of icons. This fails when one of them was changed alone.
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { PAPERS } from '../www/js/ui/paper.js';

const root = path.resolve(path.dirname(new URL(import.meta.url).pathname), '..');

test('the paper has the same colours as on Android', () => {
  const kotlin = fs.readFileSync(path.join(root, 'app/src/main/java/com/mundymorning/touchrecipe/ui/art/Paper.kt'), 'utf8'), papers = {};
  for (const [, name, from, body] of kotlin.matchAll(/val (\w+)Paper = (?:(\w+)Paper\.copy|PaperColors)\(\n([\s\S]*?)\n\)/g)) {
    const own = Object.fromEntries([...body.matchAll(/(\w+) = (?:Color\(0xFF([0-9A-F]{6})\)|Color\.White|(true|false))/g)].map(([all, key, hex, flag]) => [key, flag ? flag === 'true' : `#${hex ?? 'FFFFFF'}`]));
    papers[name.toLowerCase()] = { ...(from ? papers[from.toLowerCase()] : {}), ...own };
  }
  assert.deepEqual(Object.keys(papers).sort(), Object.keys(PAPERS).sort());
  for (const [name, colours] of Object.entries(papers)) assert.deepEqual(PAPERS[name], colours, name);
});

test('words stand out from their paper in every theme', () => {
  const light = (hex) => { const [r, g, b] = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255).map((c) => (c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4)); return 0.2126 * r + 0.7152 * g + 0.0722 * b; };
  const contrast = (a, b) => { const [x, y] = [light(a), light(b)].sort((p, q) => q - p); return (x + 0.05) / (y + 0.05); };
  for (const [name, p] of Object.entries(PAPERS)) {
    for (const [words, paper] of [['ink', 'page'], ['ink', 'card'], ['soft', 'page'], ['soft', 'card'], ['heading', 'page'], ['heading', 'sage'], ['heading', 'apricot'], ['accent', 'page'], ['accent', 'card'], ['error', 'card'], ['onButton', 'button'], ['onGreen', 'green']])
      assert.ok(contrast(p[words], p[paper]) >= 4.5, `${name}: ${words} on ${paper} is ${contrast(p[words], p[paper]).toFixed(2)}`);
  }
});

test('one privacy policy for both apps and the website', (t) => {
  const r = spawnSync('python3', [path.join(root, 'tools/build_privacy.py'), '--check'], { encoding: 'utf8' });
  if (r.error) return t.skip('python3 is not here');
  assert.equal(r.status, 0, r.stderr);
});

test('the icons are the ones drawn for Android', (t) => {
  const r = spawnSync('python3', [path.join(root, 'tools/glyph_icons.py'), '--check'], { encoding: 'utf8' });
  if (r.error) return t.skip('python3 is not here');
  assert.equal(r.status, 0, r.stderr);
});
