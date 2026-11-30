// "Handwritten card? Get help from your own assistant": the instructions the person pastes into a free assistant (Gemini, ChatGPT, Grok, Claude...)
// along with the photo of the card, and the small clean-ups applied to the answer they bring back. Nothing here talks to any service.

export const ASSISTANT_PROMPT = `This is a photo of a handwritten recipe card. Please transcribe it exactly as written.

Rules:
- Copy the words word for word. Do not fix, reword, shorten or improve anything.
- Keep every amount exactly as written, including abbreviations like "Tble", "teas" or "c".
- If a word or number is hard to read, write your best guess followed by [?].
- Do not add anything that is not on the card: no notes, no comments, no footer, no extra steps.
- If the card has two columns, list them in order, left column first, then the right.

Format the answer as plain text only:
Title on the first line
Ingredients: (one per line)
Directions: (one step per line)`;

/** Where each assistant can be opened on the web (the installed app usually opens instead when there is one). */
export const ASSISTANTS = [
  { name: 'Gemini', url: 'https://gemini.google.com/app' },
  { name: 'ChatGPT', url: 'https://chatgpt.com/' },
  { name: 'Grok', url: 'https://grok.com/' },
  { name: 'Claude', url: 'https://claude.ai/new' }
];

const UNIT = /^(cups?|c\.?|tbsp\.?|tbl\.?|tble\.?|tablespoons?|tsp\.?|teas\.?|teaspoons?|oz\.?|ounces?|lbs?\.?|pounds?|pt\.?|qt\.?|pints?|quarts?|cans?|pkgs?\.?|packages?|sticks?)$/i;
const AMOUNT = String.raw`(?:\d+\s+)?(?:\d+\/\d+|\d+(?:\.\d+)?|[½¼¾⅓⅔⅛])`;
const WITH_UNIT = new RegExp(String.raw`^\s*(?:[-•*]\s*)?${AMOUNT}\s*([A-Za-z]+\.?)(?:\s|$)`);
const DITTO = new RegExp(String.raw`^(\s*(?:[-•*]\s*)?${AMOUNT})\s*["”“″〃]\s+(\S.*)$`);

/** A ditto mark (") in an ingredient line stands for the unit of the line above: `1/4 " lemon juice` becomes `1/4 cup lemon juice`. */
export function tidyAssistantText(text) {
  let unit = null;
  return String(text || '').replace(/\r\n?/g, '\n').split('\n').map((line) => {
    const d = DITTO.exec(line);
    if (d && unit) return `${d[1]} ${unit} ${d[2]}`;
    const m = WITH_UNIT.exec(line);
    if (m && UNIT.test(m[1])) unit = m[1];
    return line;
  }).join('\n');
}

/** True when the assistant marked words it was unsure about. */
export const hasUnsureWords = (text) => /\[\?\]/.test(String(text || ''));
