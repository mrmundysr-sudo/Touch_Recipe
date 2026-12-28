// What has been heard while adding by voice. Each tap on + keeps the current words as one entry and starts the next.
// Speech recognition ends a request after a pause and starts another, so one entry can arrive in several pieces.
import { speech } from './names.js';

export class VoiceEntries {
  constructor() { this.kept = []; this.pieces = new Map(); this.after = -1; this.last = -1; }
  /** Words from recognition request `session`; late ones from before the last + are ignored. */
  hear(text, session = 0) {
    if (session <= this.after || !String(text).trim()) return;
    this.last = Math.max(this.last, session);
    this.pieces.set(session, String(text).trim());
  }
  get current() { return [...this.pieces.values()].join(', '); }
  /** Returns false when there was nothing to keep. */
  keep() {
    const text = this.current;
    if (!text) return false;
    this.kept.push(text); this.pieces.clear(); this.after = this.last;
    return true;
  }
  /** The grocery inputs for every entry, the unkept one included. */
  inputs() {
    return [...this.kept, this.current].flatMap((t) => speech(t.replace(/^\s*recipe[\s,]+/i, '').replace(/[.?!]+$/, '')));
  }
}
