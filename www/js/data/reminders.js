// Meal reminders on iPhone. iOS cannot read the plan when a notification fires, so the coming days are scheduled in
// advance and scheduled again whenever the plan or the settings change and each time the app comes back.
import { plugin } from './native.js';
import { upcomingReminders } from '../engine/meals.js';
import * as P from '../engine/planner.js';

// A range of ids of its own, so rescheduling never touches the cooking timer's notification.
export const FIRST_ID = 2147483100, LIMIT = 60;
const ids = () => Array.from({ length: LIMIT }, (_, i) => ({ id: FIRST_ID + i }));

export async function syncReminders(repo, prefs, now = new Date()) {
  const p = plugin('LocalNotifications');
  if (!p) return 0;
  try {
    await p.cancel({ notifications: ids() });
    const times = prefs.reminders;
    if (!Object.keys(times).length || (await p.checkPermissions()).display !== 'granted') return 0;
    const from = P.toIso(now), to = P.addDays(from, 14);
    const recipes = new Map(repo.recipes().map((r) => [r.id, r]));
    const list = upcomingReminders(times, repo.mealsFor(from, to), repo.notes(from, to), recipes, now, 12, LIMIT);
    if (list.length) await p.schedule({ notifications: list.map((m, i) => ({ id: FIRST_ID + i, title: m.title, body: m.text, schedule: { at: m.at }, sound: 'default', extra: { mealDay: m.day } })) });
    return list.length;
  } catch (e) { console.error(e); return 0; }
}

/** Keeps the scheduled reminders in step, and opens the planner when one is tapped. */
export function watchReminders(ctx, nav) {
  let timer = null;
  const later = () => { clearTimeout(timer); timer = setTimeout(() => syncReminders(ctx.repo, ctx.prefs), 800); };
  ctx.repo.subscribe(later);
  ctx.prefs.subscribe(later);
  document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') later(); });
  later();
  try {
    plugin('LocalNotifications')?.addListener('localNotificationActionPerformed', (e) => {
      const day = e?.notification?.extra?.mealDay;
      if (!day) return;
      ctx.week.set(P.weekStart(day, ctx.prefs.sundayStart ? 0 : 1));
      nav.go('planner', { day });
    });
  } catch (e) { console.error(e); }
}
