# BooKI release notes

## Unreleased — Agents and skills (branch `BookiAgentic`)
- A session runs one agent — a teacher written in Markdown — that picks skills (explain, summary, memory aid, quiz). BooKI is the built-in agent; users write their own from a template.
- Slash commands in the chat (`/explicar`, `/resumen`, `/mnemotecnia`, `/quiz`); tutor/reader profiles, the App Profile and difficulty levels are replaced.
- Quiz and summary each work one way: the panel and the chat use the same skill. Chat quiz answers are graded as practice (not recorded); any summary in the chat can be saved as a PDF. The non-streamed summary endpoint is gone.
- Backend on Spring AI 2.1 (Claude, OpenAI, Kimi, Ollama) with tool calling and prompt caching per provider.
- Migrations: `V2__agents.sql` carries edited tutor profiles over as agents; `V3__drop_profiles.sql` removes the old profile tables (irreversible — back up the database first).
- Status: implemented and covered by automated tests; end-to-end testing with real keys pending.

## v0.2.0 — Reading setup and language support
**Date:** 2026-09-06 · **Tag:** `v0.2.0`
- Separate tutor and reader profiles, with independent editors and per-session selection.
- Versioned prompt catalog plus inclusive language-support reader and tutor defaults.
- Security hardening, integration tests, frontend quality gates, and verified PostgreSQL/GCS deployment configuration.

## v0.1.0 — First deployed version
**Date:** 2026-09-03 · **Tag:** `v0.1.0`
- PDF library with page-range reading sessions, tags, quizzes, summaries, progress, and reports.
- Context-aware AI conversation by text or voice, conversational capabilities, and multiple AI providers.
- First cloud deployment on Firebase and Cloud Run, backed by Neon PostgreSQL and GCS-compatible object storage.
