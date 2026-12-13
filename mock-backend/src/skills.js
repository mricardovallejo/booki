// Skills: the pedagogical tools an agent can use. Each one is either
//  - `text`: instructions the agent reads (a .md in the real backend), or
//  - `tool`: secure backend code (quiz generation, grading) the agent calls.
// An agent lists some as "fixed" (always in its system prompt); the rest are
// on-demand — the agent only sees their name + description and loads the
// instructions when it decides to use one. Read-only for users in this version.

const SKILLS = [
  {
    key: 'explain',
    name: 'Explain',
    command: '/explicar',
    kind: 'text',
    description: 'Explains a passage of the active range in plain words, with one concrete example.'
  },
  {
    key: 'summary',
    name: 'Summary',
    command: '/resumen',
    kind: 'text',
    description: 'Summarizes the active page range, combining the text with the conversation so far.'
  },
  {
    key: 'mnemonic',
    name: 'Memory aid',
    command: '/mnemotecnia',
    kind: 'text',
    description: 'Builds a mnemonic (acronym, image, or short story) for the key ideas of the range.'
  },
  {
    key: 'quiz',
    name: 'Quiz',
    command: '/quiz',
    kind: 'tool',
    description: 'Generates comprehension questions on the active range. Grading runs in backend code.'
  },
  {
    key: 'discussion',
    name: 'Discussion',
    command: '/discutir',
    kind: 'text',
    description: 'Opens a real discussion about the pages — interpretations, opinions and connections, argued from the text.'
  }
];

const SKILL_KEYS = SKILLS.map((s) => s.key);

function skillByKey(key) {
  return SKILLS.find((s) => s.key === key) || null;
}

module.exports = { SKILLS, SKILL_KEYS, skillByKey };
