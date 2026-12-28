// Pictures for scanning and coupons: camera or library, downsized, then read on the iPhone with Apple Vision.
import { plugin } from '../../data/native.js';
import { blobToB64 } from '../../data/importer.js';
import { decode, toBlob } from '../../data/imagetools.js';
import { rowsFromPieces, productCode } from '../../engine/shop/rules.js';
import { pickFile } from '../../ui/shared.js';

export const canRead = () => !!plugin('TouchRecipeOcr');

/** Returns a JPEG blob no larger than `edge` on a side, or null when nothing was chosen. */
export async function takePicture({ camera = true, edge = 2000 } = {}) {
  const file = await pickFile({ accept: 'image/*', capture: camera ? 'environment' : null });
  if (!file) return null;
  if (file.size > 40 * 1024 * 1024) throw new Error('That picture is too large.');
  try { return await toBlob(await decode(file, edge), 0.85); } catch (e) { console.warn(e); throw new Error('That picture couldn’t be opened. Try a photo or screenshot.'); }
}
/** -> { codes: [valid product codes], boxes: [{payload, left, top, width, height}] (fractions of the picture) } */
export async function readBarcodes(blob) {
  const p = plugin('TouchRecipeOcr');
  if (!p?.detectBarcodes) return { codes: [], boxes: [] };
  const r = await p.detectBarcodes({ image: await blobToB64(blob) });
  const boxes = r?.codes ?? [];
  return { boxes, codes: [...new Set(boxes.map((b) => productCode(b.payload)).filter(Boolean))] };
}
/** The words in a picture, printed rows kept together. */
export async function readText(blob) {
  const p = plugin('TouchRecipeOcr');
  if (!p) throw new Error('Reading text from pictures needs the app on an iPhone.');
  const r = await p.recognizeImage({ image: await blobToB64(blob) });
  return r?.lines?.length ? rowsFromPieces(r.lines.map((l) => ({ text: l.text, left: l.x, top: l.y, bottom: l.y + l.h }))) : (r?.text ?? '');
}
