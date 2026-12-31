// Port of data/TimerAlarm.kt. Timer alerts use Capacitor's Local Notifications plugin when the app runs natively;
// in a plain browser everything degrades to a no-op, and the in-app "Time's up" dialog still works.
import { plugin, isNative } from './native.js';
const idFor = (key) => { let h = 0; for (const c of String(key)) h = (h * 31 + c.charCodeAt(0)) | 0; return Math.abs(h) % 2147483000 + 1; };

export const notifier = {
  native() { return isNative(); },
  async state() { try { return (await plugin('LocalNotifications').checkPermissions()).display; } catch { return 'unavailable'; } },
  /** True when we should explain notifications before asking (native, not decided yet). */
  async shouldExplain() { if (!this.native()) return false; const s = await this.state(); return s === 'prompt' || s === 'prompt-with-rationale'; },
  async request() { try { return (await plugin('LocalNotifications').requestPermissions()).display; } catch { return 'denied'; } },
  async schedule(key, body, endAtMs, title = 'Timer finished') {
    try {
      const p = plugin('LocalNotifications'); if (!p) return false;
      const id = idFor(key);
      await p.cancel({ notifications: [{ id }] });
      if (endAtMs <= Date.now()) return false;
      await p.schedule({ notifications: [{ id, title, body, schedule: { at: new Date(endAtMs) }, sound: 'default' }] });
      return true;
    } catch { return false; }
  },
  async cancel(key) { try { await plugin('LocalNotifications')?.cancel({ notifications: [{ id: idFor(key) }] }); } catch { /* ignore */ } },
  async buzz() { try { const hp = plugin('Haptics'); if (hp) { await hp.notification({ type: 'SUCCESS' }); setTimeout(() => hp.notification({ type: 'WARNING' }).catch(() => {}), 500); } else navigator.vibrate?.([400, 200, 400]); } catch { /* ignore */ } },
};

/** How long the screen stays on when nobody touches the recipe, turns a step or speaks to it. */
export const AWAKE_MS = 3_600_000;
/**
 * Keeps the screen on while someone is cooking (Screen Wake Lock API, iOS 16.4+). A recipe forgotten on the counter must not empty the battery
 * overnight: an hour after the last touch, or the last call of `used`, the phone may sleep as always. Returns { used, stop }.
 */
export function keepAwake({ after = AWAKE_MS } = {}) {
  let lock = null, asking = false, timer = null, over = false;
  const release = () => { try { lock?.release()?.catch?.(() => {}); } catch { /* ignore */ } lock = null; };
  const acquire = async () => {
    if (over || lock || asking || !navigator.wakeLock || document.visibilityState !== 'visible') return;
    asking = true;
    try { const l = await navigator.wakeLock.request('screen'); if (over || !timer) l.release(); else { lock = l; l.addEventListener?.('release', () => { if (lock === l) lock = null; }); } } catch { /* ignore */ }
    asking = false;
  };
  const used = () => { if (over) return; clearTimeout(timer); timer = setTimeout(() => { timer = null; release(); }, after); acquire(); };
  const onVis = () => { if (document.visibilityState === 'visible') used(); };
  document.addEventListener('visibilitychange', onVis); document.addEventListener('pointerdown', used, true); document.addEventListener('keydown', used, true);
  used();
  return { used, stop() { over = true; clearTimeout(timer); timer = null; for (const [e, f, c] of [['visibilitychange', onVis, false], ['pointerdown', used, true], ['keydown', used, true]]) document.removeEventListener(e, f, c); release(); } };
}
