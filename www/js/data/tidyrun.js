// One-time clean-up of saved recipes after the amount update: ingredient lines with an obvious decimal (0.33333334326744 cup) become
// fractions (⅓ cup). A backup is written first, the exact original lines are kept so Undo restores them, and a flag makes sure it
// never runs again. Lines without an obvious decimal are never touched.
import { tidyAmounts } from '../engine/quantity.js';
import { BackupManager } from './backup.js';
import { plugin, isNative } from './native.js';

const OBVIOUS = /\d?\.\d/;

/** Pure: which ingredient lines would change. -> [{recipeId, ingredientId, before, after}] */
export function planTidy(recipes) {
  const out = [];
  for (const r of recipes) for (const i of r.ingredients ?? []) {
    if (i.header || !i.text || !OBVIOUS.test(i.text)) continue;
    const after = tidyAmounts(i.text);
    if (after !== i.text) out.push({ recipeId: r.id, ingredientId: i.id, before: i.text, after });
  }
  return out;
}

async function writeBackup({ repo, photos, prefs, drafts }) {
  if (!isNative()) return false;
  const fs = plugin('Filesystem'); if (!fs) return false;
  const r = await new BackupManager({ repo, photos, prefs, drafts }).exportZip(false);
  let bin = ''; for (let i = 0; i < r.bytes.length; i += 0x8000) bin += String.fromCharCode(...r.bytes.subarray(i, i + 0x8000));
  await fs.writeFile({ path: 'Backups/before-amount-tidy.zip', data: btoa(bin), directory: 'DATA', recursive: true });
  return true;
}

async function applyLines(repo, lines, key) {
  const byRecipe = new Map();
  for (const c of lines) { if (!byRecipe.has(c.recipeId)) byRecipe.set(c.recipeId, new Map()); byRecipe.get(c.recipeId).set(c.ingredientId, c[key]); }
  for (const [id, m] of byRecipe) await repo.updateIngredients(id, (ings) => ings.map((i) => (m.has(i.id) ? { ...i, text: m.get(i.id) } : i)));
}

/** Runs at most once. Returns the number of lines changed (0 when nothing to do or already done). */
export async function runAmountTidy(ctx, { say, undoable } = {}) {
  const { repo, prefs } = ctx;
  if (prefs.amountTidyDone) return 0;
  const plan = planTidy(repo.recipes());
  if (!plan.length) { prefs.amountTidyDone = true; return 0; }
  try { await writeBackup(ctx); } catch (e) { console.error(e); return 0; }   // no backup, no change; it will try again next start
  prefs.amountTidyUndo = plan;                                               // the originals are saved before anything changes
  await applyLines(repo, plan, 'after');
  prefs.amountTidyDone = true;
  undoable?.(`Tidied ${plan.length} amount${plan.length === 1 ? '' : 's'}`, () => undoAmountTidy(ctx, say));
  return plan.length;
}

export async function undoAmountTidy(ctx, say) {
  const saved = ctx.prefs.amountTidyUndo; if (!saved?.length) return 0;
  await applyLines(ctx.repo, saved, 'before');
  ctx.prefs.amountTidyUndo = null;
  say?.('Amounts put back as they were');
  return saved.length;
}
