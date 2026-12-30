// The bell that rings when a timer ends while the app is open. When it is closed or the phone is locked, the notification rings instead.
import { notifier } from './notify.js';

let el = null;
const player = () => { if (!el) { el = new Audio('sounds/kitchen_bell.m4a'); el.preload = 'auto'; } return el; };
/** iOS lets a page play sounds on its own only after it has played one on a touch. Starting a timer is that touch. */
export function readyBell() { try { const a = player(); if (a.dataset.ready) return; a.muted = true; const p = a.play(); a.dataset.ready = '1'; p?.then(() => { a.pause(); a.currentTime = 0; a.muted = false; }).catch(() => { a.muted = false; delete a.dataset.ready; }); } catch { /* no sound here */ } }
export function ringBell(prefs) { try { const a = player(); a.muted = false; a.currentTime = 0; a.play()?.catch(() => {}); } catch { /* no sound here */ } if (prefs.timerVibrate) notifier.buzz(); }
