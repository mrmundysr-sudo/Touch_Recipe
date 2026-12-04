// A page whose "description" is only a time ("20 Mins") must not show it under the title: the Prep / Cook / Total tiles already show the times.
import test from 'node:test';
import assert from 'node:assert/strict';
import { isOnlyDuration, descriptionOrBlank } from '../www/js/engine/durations.js';
import { parseHTML } from 'linkedom';
import * as Web from '../www/js/engine/webextract.js';
const extract = Web.extract;
Web.setHtmlParser((html) => parseHTML(/<html[\s>]/i.test(html) ? html : `<html><head></head><body>${html}</body></html>`).document);

test('a description that is only a time is recognised, a real description is not', () => {
  for (const t of ['20 Mins', '20 mins', '1 hr 5 mins', 'Total Time: 15 minutes', 'Prep 5 min, Cook 10 min', 'PT20M', '1 hour and 30 minutes', '45 min.', '1½ hours', '15-20 minutes']) assert.ok(isOnlyDuration(t), t);
  for (const t of ['', 'Quick 20 minute dinner', 'Ready in 20 minutes with only five ingredients.', 'Sausages wrapped in crescent dough.', 'Serves 4']) assert.ok(!isOnlyDuration(t), t);
  assert.equal(descriptionOrBlank('20 Mins'), ''); assert.equal(descriptionOrBlank('Sausages in dough.'), 'Sausages in dough.'); assert.equal(descriptionOrBlank(null), '');
});

const page = (desc, meta = '') => `<html><head><title>Pigs in a Blanket</title>${meta}<script type="application/ld+json">${JSON.stringify({ '@context': 'https://schema.org', '@type': 'Recipe', name: 'Sausage Pigs in a Blanket', description: desc, prepTime: 'PT5M', cookTime: 'PT10M', recipeIngredient: ['1 package cocktail links', '2 cans crescent dough'], recipeInstructions: [{ '@type': 'HowToStep', text: 'Wrap each sausage in dough.' }, { '@type': 'HowToStep', text: 'Bake 10 minutes.' }] })}</script></head><body></body></html>`;

test('an imported recipe does not keep a time-only description, and falls back to the page description when there is a real one', () => {
  assert.equal(extract(page('20 Mins'), 'https://example.com/pigs').recipe.description, '');
  assert.equal(extract(page('20 Mins', '<meta name="description" content="Smoky sausages baked in buttery crescent dough.">'), 'https://example.com/pigs').recipe.description, 'Smoky sausages baked in buttery crescent dough.');
  assert.equal(extract(page('Smoky sausages in dough.'), 'https://example.com/pigs').recipe.description, 'Smoky sausages in dough.');
});
