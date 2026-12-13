const express = require('express');
const { authMiddleware } = require('../middleware');
const { SKILLS, SKILL_KEYS, userSkills, frontmatter, userSkillView } = require('../skills');

const router = express.Router();

const MAX_CHARS = 4000;
const SKILL_TEMPLATE = `---
name: My skill
command: /myskill
description: One line saying what this skill does — the agent reads it to decide when to use it.
quick-action-label: {en: "My skill", es: "Mi skill", fr: "Mon skill"}
quick-action-text: {en: "Use my skill on these pages.", es: "Usa mi skill con estas páginas.", fr: "Utilise mon skill sur ces pages."}
---
Write here, in plain words, what the agent should do when it uses this skill.
`;

const toSkill = userSkillView;

function toUserSkill(row) {
  const s = toSkill(row);
  return { id: row.id, key: row.key, name: s.name, command: s.command, description: s.description, updatedAt: row.updatedAt, content: row.content };
}

function validate(content) {
  if (typeof content !== 'string' || !content.trim()) return 'content: must not be blank';
  if (content.length > MAX_CHARS) return `content: at most ${MAX_CHARS} characters`;
  if (!frontmatter(content).body) return 'content: the instructions below the frontmatter are empty';
  return null;
}

function slug(name) {
  let s = (name || '').normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_+|_+$/g, '');
  if (!/^[a-z]/.test(s)) s = `skill_${s}`;
  return s.slice(0, 40);
}

const taken = (userId, key) => SKILL_KEYS.includes(key) || userSkills.some((r) => r.userId === userId && r.key === key);
const owned = (req) => userSkills.find((r) => r.id === Number(req.params.id) && r.userId === req.userId);

router.get('/', authMiddleware, (req, res) => {
  res.json([...SKILLS, ...userSkills.filter((r) => r.userId === req.userId).map(toSkill)]);
});

router.get('/template', authMiddleware, (req, res) => {
  res.json({ content: SKILL_TEMPLATE, maxChars: MAX_CHARS });
});

router.get('/:id', authMiddleware, (req, res) => {
  const row = owned(req);
  if (!row) return res.status(403).json({ error: 'Only your own skills can be read or changed.' });
  res.json(toUserSkill(row));
});

router.post('/', authMiddleware, (req, res) => {
  const content = typeof req.body?.content === 'string' ? req.body.content : SKILL_TEMPLATE;
  const error = validate(content);
  if (error) return res.status(400).json({ error });
  let key = req.body?.key;
  if (key) {
    if (!/^[a-z][a-z0-9_]{0,39}$/.test(key)) return res.status(400).json({ error: 'key: lowercase letters, digits and underscores' });
    if (taken(req.userId, key)) return res.status(400).json({ error: `key: "${key}" is already used` });
  } else {
    const base = slug(frontmatter(content).fields.name);
    key = base;
    for (let n = 2; taken(req.userId, key); n++) key = `${base}_${n}`;
  }
  const row = { id: Math.max(0, ...userSkills.map((r) => r.id)) + 1, userId: req.userId, key, content, updatedAt: new Date().toISOString() };
  userSkills.push(row);
  res.status(201).json(toUserSkill(row));
});

router.patch('/:id', authMiddleware, (req, res) => {
  const row = owned(req);
  if (!row) return res.status(403).json({ error: 'Only your own skills can be read or changed.' });
  if (req.body?.content !== undefined) {
    const error = validate(req.body.content);
    if (error) return res.status(400).json({ error });
    row.content = req.body.content;
    row.updatedAt = new Date().toISOString();
  }
  res.json(toUserSkill(row));
});

router.delete('/:id', authMiddleware, (req, res) => {
  const row = owned(req);
  if (!row) return res.status(403).json({ error: 'Only your own skills can be read or changed.' });
  userSkills.splice(userSkills.indexOf(row), 1);
  res.status(204).end();
});

module.exports = router;
