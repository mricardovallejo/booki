// Agents: a teacher persona written as one Markdown file. It replaces the old
// tutor profile + reader profile + App Profile slots.
//
// - BooKI is the system agent: it lives in code (in the real backend, a .md on
//   the classpath), it's the default for every account, and users can neither
//   read, edit, duplicate nor delete it.
// - Users write their own agents, starting from AGENT_TEMPLATE. The frontmatter
//   `fixed-skills` lists the skills that always ride in the system prompt; every
//   other skill is on-demand.
// - A session snapshots its agent at creation: editing an agent later only
//   affects sessions created afterwards.

const { SKILL_KEYS } = require('./skills');

// Real agents start at 1, so BooKI's 0 never collides (same as the Spring backend).
const BOOKI_AGENT_ID = 0;
const MAX_AGENT_CHARS = 4000;

const BOOKI_FIXED_SKILLS = ['explain'];

// Never sent to the client.
const BOOKI_CONTENT = `---
name: BooKI
fixed-skills: [explain]
---
You are BooKI, a curious, warm reading teacher...`;

const AGENT_TEMPLATE = `---
name: My teacher
fixed-skills: [explain]
---

## Personality
(e.g. patient, funny, strict)

## How it explains
(e.g. with everyday examples, step by step)

## Who reads
(e.g. a 12-year-old reading in a second language)

## Difficulty
(e.g. start simple, raise the level when answers are good)

## Avoid
(e.g. long answers)
`;

/** Reads `name` and `fixed-skills` out of the frontmatter. Unknown skills are dropped. */
function parseFrontmatter(content) {
  const match = /^---\s*\n([\s\S]*?)\n---/.exec(content || '');
  const result = { name: null, fixedSkills: [] };
  if (!match) return result;
  for (const line of match[1].split('\n')) {
    const [rawKey, ...rest] = line.split(':');
    const key = rawKey.trim();
    const value = rest.join(':').trim();
    if (key === 'name' && value) result.name = value;
    if (key === 'fixed-skills') {
      result.fixedSkills = value
        .replace(/^\[|\]$/g, '')
        .split(',')
        .map((s) => s.trim())
        .filter((s) => SKILL_KEYS.includes(s));
    }
  }
  result.fixedSkills = [...new Set(result.fixedSkills)].sort();
  return result;
}

function bookiAgent() {
  return {
    id: BOOKI_AGENT_ID,
    userId: null,
    name: 'BooKI',
    system: true,
    content: BOOKI_CONTENT,
    fixedSkills: BOOKI_FIXED_SKILLS,
    updatedAt: new Date(0).toISOString()
  };
}

// What a session keeps of its agent: frozen at creation, so later edits (or a
// delete) never change a running session — and its prompt prefix stays cacheable.
function snapshotAgent(agent) {
  return {
    id: agent.id,
    name: agent.name,
    system: !!agent.system,
    content: agent.content,
    fixedSkills: [...agent.fixedSkills],
    snapshotAt: new Date().toISOString()
  };
}

function agentSummary(agent, defaultAgentId) {
  return {
    id: agent.id,
    name: agent.name,
    system: !!agent.system,
    isDefault: agent.id === (defaultAgentId ?? BOOKI_AGENT_ID),
    fixedSkills: agent.fixedSkills,
    updatedAt: agent.updatedAt
  };
}

function agentResponse(agent, defaultAgentId) {
  return {
    ...agentSummary(agent, defaultAgentId),
    // The system agent's instructions stay private.
    content: agent.system ? null : agent.content
  };
}

module.exports = {
  BOOKI_AGENT_ID,
  MAX_AGENT_CHARS,
  AGENT_TEMPLATE,
  parseFrontmatter,
  bookiAgent,
  snapshotAgent,
  agentSummary,
  agentResponse
};
