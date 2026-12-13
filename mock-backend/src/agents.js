// Agents: a reading companion written as one Markdown file. It replaces the old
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

const { KEY_PATTERN, toolboxOf } = require('./skills');

// Real agents start at 1, so BooKI's 0 never collides (same as the Spring backend).
const BOOKI_AGENT_ID = 0;
const MAX_AGENT_CHARS = 4000;

const BOOKI_FIXED_SKILLS = ['discussion', 'explain'];

// Never sent to the client.
const BOOKI_CONTENT = `---
name: BooKI
fixed-skills: [explain, discussion]
---
You are BooKI, a curious, warm reading companion...`;

const AGENT_TEMPLATE = `---
name: My agent
description: (one line: what this agent is for)
fixed-skills: [explain]
skills: [explain, summary, mnemonic, quiz, discussion]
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

/**
 * Reads `name`, `fixed-skills` and `skills` out of the frontmatter. Malformed
 * keys are dropped; `skills` is null when the line is absent (= every core skill).
 */
function parseFrontmatter(content) {
  const match = /^---\s*\n([\s\S]*?)\n---/.exec(content || '');
  const result = { name: null, fixedSkills: [], skills: null };
  if (!match) return result;
  const keys = (value) =>
    [...new Set(value.replace(/^\[|\]$/g, '').split(',').map((s) => s.trim().toLowerCase().replace(/-/g, '_')))]
      .filter((s) => KEY_PATTERN.test(s));
  for (const line of match[1].split('\n')) {
    const [rawKey, ...rest] = line.split(':');
    const key = rawKey.trim();
    const value = rest.join(':').trim();
    if (key === 'name' && value) result.name = value;
    if (key === 'fixed-skills') result.fixedSkills = keys(value).sort();
    if (key === 'skills') result.skills = keys(value);
  }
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
    skills: null,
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
    // The skills it can use, user skills included, frozen like the agent.
    toolbox: toolboxOf(agent),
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
