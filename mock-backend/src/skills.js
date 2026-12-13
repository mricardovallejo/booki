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
const KEY_PATTERN = /^[a-z][a-z0-9_]{0,39}$/;

function skillByKey(key) {
  return SKILLS.find((s) => s.key === key) || null;
}

// The users' own skills (ADR-036): in memory, always `text`, one Markdown text each.
const userSkills = [];

function frontmatter(content) {
  const match = /^---\s*\n([\s\S]*?)\n---\s*\n?([\s\S]*)$/.exec(content || '');
  const fields = {};
  if (!match) return { fields, body: (content || '').trim() };
  for (const line of match[1].split('\n')) {
    const i = line.indexOf(':');
    if (i > 0) fields[line.slice(0, i).trim()] = line.slice(i + 1).trim();
  }
  return { fields, body: match[2].trim() };
}

function localized(value) {
  const out = {};
  const re = /([a-z]{2})\s*:\s*"((?:[^"\\]|\\.)*)"/g;
  let m;
  while ((m = re.exec(value || ''))) out[m[1]] = m[2];
  return out;
}

/** A user skill row as the API shows it (never its instructions). */
function userSkillView(row) {
  const { fields } = frontmatter(row.content);
  return {
    key: row.key,
    name: fields.name || row.key,
    command: fields.command || `/${row.key}`,
    kind: 'text',
    description: fields.description || '',
    core: false,
    id: row.id,
    quickActionLabel: localized(fields['quick-action-label']),
    quickActionText: localized(fields['quick-action-text'])
  };
}

/**
 * The skills an agent can use, as API views: its `skills` line (every core
 * skill when absent) plus its fixed skills; core keys resolve to SKILLS, the
 * rest to the owner's own skills; unknown keys are dropped. Frozen into the
 * session snapshot, like the real backend does.
 */
function toolboxOf(agent) {
  const keys = [...new Set([...(agent.skills || SKILL_KEYS), ...agent.fixedSkills])];
  return keys
    .map((key) => {
      const core = skillByKey(key);
      if (core) return core;
      const row = userSkills.find((r) => r.userId === agent.userId && r.key === key);
      return row ? userSkillView(row) : null;
    })
    .filter(Boolean);
}

module.exports = { SKILLS, SKILL_KEYS, KEY_PATTERN, skillByKey, userSkills, frontmatter, userSkillView, toolboxOf };
