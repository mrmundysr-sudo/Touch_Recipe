import test from 'node:test';
import assert from 'node:assert/strict';
import { ImportService } from '../www/js/data/importer.js';

const recipeText = 'Peach Cobbler\nIngredients\n2 cups peaches\nDirections\n1. Bake until golden.';
const sample = (blob, width, height, hasMask = false) => ({ blob, width, height, page: 0, hasMask });

async function withImageApi(images, run) {
  const oldBitmap = globalThis.createImageBitmap, oldDocument = globalThis.document;
  globalThis.createImageBitmap = async (blob) => { const image = images.get(blob); return { width: image.width, height: image.height, close() {} }; };
  globalThis.document = { createElement: () => ({
    width: 0, height: 0,
    getContext: () => ({ drawImage() {}, getImageData(_x, _y, w, h) {
      const data = new Uint8ClampedArray(w * h * 4);
      for (let i = 0; i < w * h; i++) { data[i * 4] = i % 251; data[i * 4 + 1] = (i * 3) % 253; data[i * 4 + 2] = (i * 7) % 255; data[i * 4 + 3] = 255; }
      return { data };
    } }),
  }) };
  try { await run(); } finally { globalThis.createImageBitmap = oldBitmap; globalThis.document = oldDocument; }
}

const service = (images) => new ImportService({
  photos: null,
  ocr: {
    recognizePdf: async () => ({ text: recipeText, pages: 1, notes: [] }),
    extractPdfImages: async () => images,
  },
});

test('PDF import selects an embedded recipe photo and keeps an advert available as a rejected alternative', async () => {
  const ad = new Blob(['ad']), dish = new Blob(['dish']);
  await withImageApi(new Map([[ad, { width: 750, height: 300 }], [dish, { width: 900, height: 700 }]]), async () => {
    const draft = await service([sample(ad, 750, 300, true), sample(dish, 900, 700)]).fromPdf(new Blob(['pdf']), () => {});
    assert.equal(draft.photos.selectedId, 'pdf:1');
    assert.equal(draft.photos.needsCheck, true);
    assert.equal(draft.photos.candidates.find((x) => x.id === 'pdf:0').rejected, 'banner');
    assert.ok(draft.warnings.some((x) => x.field === 'photo'));
  });
});

test('a PDF with no embedded images does not turn a rendered-page advert into the recipe photo', async () => {
  const draft = await service([]).fromPdf(new Blob(['pdf']), () => {});
  assert.equal(draft.photos.selectedId, null);
  assert.equal(draft.photos.reason, 'none');
});
