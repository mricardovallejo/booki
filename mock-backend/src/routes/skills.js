const express = require('express');
const { authMiddleware } = require('../middleware');
const { SKILLS } = require('../skills');

const router = express.Router();

router.get('/', authMiddleware, (req, res) => {
  res.json(SKILLS);
});

module.exports = router;
