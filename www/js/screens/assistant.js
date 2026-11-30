// "Handwritten card? Get help from your own assistant". Handwriting is the one thing the phone's own reader does badly, so this sheet lets the person
// send the card photo to any assistant they already use (most have a free version), then bring the typed answer back through the normal
// blue-word review, with the card photo kept beside the lines. Touch Recipe itself uploads nothing: the photo leaves only when the person sends it.
import { h } from '../ui/dom.js';
import { bigButton, sheet, say, textButton } from '../ui/widgets.js';
import { pickFile, openLink } from '../ui/shared.js';
import { ASSISTANT_PROMPT, ASSISTANTS, tidyAssistantText } from '../engine/assistant.js';

/** @param onText (text, cardPhotoFile|null) called with the cleaned answer when the person continues */
export function assistantSheet({ onText }) {
  sheet({ label: 'Get help from your own assistant', tall: true, content: (close) => {
    let card = null;
    const status = h('p', { class: 'sheet-note', 'data-testid': 'assistant-card-status' }, 'No photo chosen yet.');
    const setCard = (f) => { card = f || card; status.textContent = card ? `Photo chosen: ${card.name || 'your card'}` : 'No photo chosen yet.'; };

    const copy = async () => {
      try { await navigator.clipboard.writeText(ASSISTANT_PROMPT); say('Instructions copied. Paste them with the photo.'); }
      catch { say("The instructions couldn't be copied."); }
    };
    const sendPhoto = async () => {
      if (!card) { say('Choose the photo of your card first.'); return; }
      try {
        if (navigator.canShare && navigator.canShare({ files: [card] })) { await navigator.share({ files: [card] }); return; }
      } catch (e) { if (e && e.name === 'AbortError') return; }
      say("The photo couldn't be shared from here. Send it from your Photos app instead.");
    };
    const answer = h('textarea', { class: 'field', 'data-testid': 'assistant-answer', 'aria-label': 'The assistant\'s answer', placeholder: 'Paste the assistant\'s answer here', style: 'min-height:160px;max-height:260px',
      oninput: () => { go.disabled = !answer.value.trim(); } });
    const go = bigButton('Continue', () => { close(false); onText(tidyAssistantText(answer.value), card); }, { disabled: true, testid: 'assistant-continue' });
    const step = (n, title, ...kids) => h('div', { style: 'display:flex;flex-direction:column;gap:8px;margin-top:6px' }, h('h3', { style: 'margin:0' }, `${n}. ${title}`), ...kids);

    return h('div', { style: 'display:flex;flex-direction:column;gap:10px' },
      h('h2', { class: 'sheet-title' }, 'Handwritten card? Get help from your own assistant'),
      h('p', { class: 'sheet-note' }, "Handwriting is hard for the reader on this phone. You can send the photo to an assistant you already use (most have a free version) and bring its typed answer back here. Touch Recipe uploads nothing: the photo leaves your phone only when you send it."),
      step(1, 'Choose the photo of your card', status,
        h('div', { class: 'sheet-row' },
          bigButton('Take a photo', async () => { const f = await pickFile({ accept: 'image/*', capture: 'environment' }); if (f) setCard(f); }, { primary: false, testid: 'assistant-take' }),
          bigButton('Choose a photo', async () => { const f = await pickFile({ accept: 'image/*' }); if (f) setCard(f); }, { primary: false, testid: 'assistant-choose' }))),
      step(2, 'Copy the instructions', bigButton('Copy the instructions', copy, { primary: false, testid: 'assistant-copy' })),
      step(3, 'Send the photo with the instructions',
        h('p', { class: 'sheet-note' }, 'If you have an assistant app, share the photo to it and paste the instructions. Or open one below and attach the photo yourself. In the share sheet, Save Image keeps a copy in Photos for that.'),
        bigButton('Share the photo…', sendPhoto, { primary: false, testid: 'assistant-share' }),
        h('div', { style: 'display:flex;flex-wrap:wrap;gap:8px' }, ASSISTANTS.map((a) => textButton(`Open ${a.name}`, () => { if (!openLink(a.url)) say(`${a.name} couldn't be opened.`); })))),
      step(4, "Paste the assistant's answer", answer,
        h('div', { class: 'sheet-row' }, bigButton('Paste from clipboard', async () => { try { answer.value = (await navigator.clipboard.readText()) || ''; go.disabled = !answer.value.trim(); } catch { say('Paste access was not allowed. Long-press in the field and choose Paste.'); } }, { primary: false }), go),
        h('p', { class: 'sheet-note' }, 'Check the lines against your card on the next screen. Assistants can still misread a word or an amount. Any word it was unsure about is marked [?].')));
  } });
}
