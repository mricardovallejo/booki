const express = require('express');
const { agents, users } = require('../data');
const { authMiddleware } = require('../middleware');
const {
  BOOKI_AGENT_ID,
  MAX_AGENT_CHARS,
  AGENT_TEMPLATE,
  parseFrontmatter,
  agentSummary,
  agentResponse
} = require('../agents');

const router = express.Router();

function userOf(req) {
  return users.find((u) => u.id === req.userId);
}

// BooKI (system) + the caller's own agents.
function visibleTo(userId) {
  return agents.filter((a) => a.system || a.userId === userId);
}

function findVisible(userId, id) {
  return visibleTo(userId).find((a) => a.id === Number(id)) || null;
}

function findOwned(userId, id) {
  return agents.find((a) => a.id === Number(id) && a.userId === userId) || null;
}

function nextId() {
  return Math.max(0, ...agents.map((a) => a.id)) + 1;
}

function validateContent(content) {
  if (typeof content !== 'string' || !content.trim()) return 'content: must not be blank';
  if (content.length > MAX_AGENT_CHARS) return `content: at most ${MAX_AGENT_CHARS} characters`;
  return null;
}

function newAgent(userId, name, content) {
  const meta = parseFrontmatter(content);
  return {
    id: nextId(),
    userId,
    name: (name && name.trim()) || meta.name || 'My agent',
    system: false,
    content,
    fixedSkills: meta.fixedSkills,
    skills: meta.skills,
    updatedAt: new Date().toISOString()
  };
}

router.get('/', authMiddleware, (req, res) => {
  const user = userOf(req);
  res.json(visibleTo(req.userId).map((a) => agentSummary(a, user.defaultAgentId)));
});

router.get('/template', authMiddleware, (req, res) => {
  res.json({ content: AGENT_TEMPLATE, maxChars: MAX_AGENT_CHARS });
});

// The agent new sessions start with. null / BooKI's id → BooKI.
router.put('/default', authMiddleware, (req, res) => {
  const user = userOf(req);
  const { agentId } = req.body || {};
  if (agentId === null || agentId === undefined || Number(agentId) === BOOKI_AGENT_ID) {
    user.defaultAgentId = null;
  } else {
    const agent = findOwned(req.userId, agentId);
    if (!agent) return res.status(404).json({ error: 'Agent not found' });
    user.defaultAgentId = agent.id;
  }
  res.json(visibleTo(req.userId).map((a) => agentSummary(a, user.defaultAgentId)));
});

router.get('/:id', authMiddleware, (req, res) => {
  const agent = findVisible(req.userId, req.params.id);
  if (!agent) return res.status(404).json({ error: 'Agent not found' });
  res.json(agentResponse(agent, userOf(req).defaultAgentId));
});

// Create from the template (no content) or from the given Markdown.
router.post('/', authMiddleware, (req, res) => {
  const { name, content } = req.body || {};
  const body = typeof content === 'string' ? content : AGENT_TEMPLATE;
  const error = validateContent(body);
  if (error) return res.status(400).json({ error });
  const agent = newAgent(req.userId, name, body);
  agents.push(agent);
  res.status(201).json(agentResponse(agent, userOf(req).defaultAgentId));
});

// Only the caller's own agents can be duplicated — never BooKI.
router.post('/:id/duplicate', authMiddleware, (req, res) => {
  const source = findOwned(req.userId, req.params.id);
  if (!source) return res.status(403).json({ error: 'Only your own agents can be duplicated.' });
  const agent = newAgent(req.userId, `${source.name} (copy)`, source.content);
  agents.push(agent);
  res.status(201).json(agentResponse(agent, userOf(req).defaultAgentId));
});

router.patch('/:id', authMiddleware, (req, res) => {
  const agent = findOwned(req.userId, req.params.id);
  if (!agent) return res.status(403).json({ error: 'This agent cannot be edited.' });
  const { name, content } = req.body || {};
  if (content !== undefined) {
    const error = validateContent(content);
    if (error) return res.status(400).json({ error });
    agent.content = content;
    const meta = parseFrontmatter(content);
    agent.fixedSkills = meta.fixedSkills;
    agent.skills = meta.skills;
  }
  if (typeof name === 'string' && name.trim()) agent.name = name.trim();
  agent.updatedAt = new Date().toISOString();
  res.json(agentResponse(agent, userOf(req).defaultAgentId));
});

// Deleting the default agent falls back to BooKI. Sessions keep their snapshot.
router.delete('/:id', authMiddleware, (req, res) => {
  const agent = findOwned(req.userId, req.params.id);
  if (!agent) return res.status(403).json({ error: 'This agent cannot be deleted.' });
  agents.splice(agents.indexOf(agent), 1);
  const user = userOf(req);
  if (user.defaultAgentId === agent.id) user.defaultAgentId = null;
  res.status(204).end();
});

module.exports = router;
