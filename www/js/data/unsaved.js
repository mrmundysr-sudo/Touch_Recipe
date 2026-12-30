// Words typed into a sheet that was swiped away before they were saved. They wait here, on the phone, until the person saves them or starts over.
const KEY = 'unsaved_words';
const read = () => { try { return JSON.parse(localStorage.getItem(KEY) ?? '{}') ?? {}; } catch { return {}; } };
const write = (all) => { try { localStorage.setItem(KEY, JSON.stringify(all)); } catch { /* the words stay on the sheet */ } };
const forget = (key) => { const all = read(); delete all[key]; write(all); };

/** What was typed for `key`, starting from `now`. Words that belong to an older state of the same thing are not brought up again. */
export function keepWords(key, now) {
  const start = JSON.stringify(now), waiting = read()[key], again = waiting && waiting.from === start && JSON.stringify(waiting.words) !== start;
  const it = { value: again ? waiting.words : now, continued: !!again,
    set(v) { it.value = v; if (JSON.stringify(v) === start) forget(key); else write({ ...read(), [key]: { from: start, words: v } }); },
    startOver() { it.value = JSON.parse(start); it.continued = false; forget(key); }, done() { forget(key); } };
  return it;
}
/** Pictures chosen in a sheet that is still open count as used. */
export const unsavedPhotos = () => Object.values(read()).map((x) => x.words?.photo).filter(Boolean);
export const forgetAllWords = () => { try { localStorage.removeItem(KEY); } catch { /* nothing kept */ } };
