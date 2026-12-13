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
    description: 'Explains a passage of the active range in plain words, with one concrete example.',
    core: true,
    id: null,
    quickActionLabel: { en: 'Explain', es: 'Explica', fr: 'Explique' },
    quickActionText: { en: "I didn't understand this part — can you explain it?", es: 'No entendí esta parte, ¿me la puedes explicar?', fr: "Je n'ai pas compris ce passage, peux-tu l'expliquer ?" }
  },
  {
    key: 'summary',
    name: 'Summary',
    command: '/resumen',
    kind: 'text',
    description: 'Summarizes the active page range, combining the text with the conversation so far.',
    core: true,
    id: null,
    quickActionLabel: { en: 'Summarize', es: 'Resume', fr: 'Résume' },
    quickActionText: { en: 'Summarize these pages for me.', es: 'Resúmeme estas páginas.', fr: 'Résume-moi ces pages.' }
  },
  {
    key: 'mnemonic',
    name: 'Memory aid',
    command: '/mnemotecnia',
    kind: 'text',
    description: 'Builds a mnemonic (acronym, image, or short story) for the key ideas of the range.',
    core: true,
    id: null,
    quickActionLabel: { en: 'Memorize', es: 'Memoriza', fr: 'Mémorise' },
    quickActionText: { en: 'Help me remember the key ideas from these pages.', es: 'Ayúdame a recordar las ideas clave de estas páginas.', fr: 'Aide-moi à retenir les idées clés de ces pages.' }
  },
  {
    key: 'quiz',
    name: 'Quiz',
    command: '/quiz',
    kind: 'tool',
    description: 'Generates comprehension questions on the active range. Grading runs in backend code.',
    core: true,
    id: null,
    quickActionLabel: { en: 'Ask me', es: 'Pregúntame', fr: 'Interroge-moi' },
    quickActionText: { en: 'Ask me a question about what I just read.', es: 'Hazme una pregunta sobre lo que acabo de leer.', fr: 'Pose-moi une question sur ce que je viens de lire.' }
  },
  {
    key: 'discussion',
    name: 'Discussion',
    command: '/discutir',
    kind: 'text',
    description: 'Opens a real discussion about the pages — interpretations, opinions and connections, argued from the text.',
    core: true,
    id: null,
    quickActionLabel: { en: "Let's discuss", es: 'Discutamos', fr: 'Discutons' },
    quickActionText: { en: "Let's discuss what I just read.", es: 'Discutamos lo que acabo de leer.', fr: 'Discutons de ce que je viens de lire.' }
  }
];

const SKILL_KEYS = SKILLS.map((s) => s.key);

function skillByKey(key) {
  return SKILLS.find((s) => s.key === key) || null;
}

module.exports = { SKILLS, SKILL_KEYS, skillByKey };
