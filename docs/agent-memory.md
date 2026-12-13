# Compact memory for agents

## What we're building

BooKI: a cloud conversational reading assistant. Open-ended PDF reading
sessions; one `ConversationEngine` behind text, quick actions, slash commands and voice.
**Agentic rework (ADR-035, branch `BookiAgentic`):** a session runs one agent
(Markdown companion, snapshotted at session start; BooKI is the private system
agent in code, API id 0) that picks skills from its toolbox — core instruction
files and the user's own skills (ADR-036), loaded with a
`loadSkill` tool, quiz scored in code — on Spring AI, with a prompt ordered for
caching. Done: frontend, mock, contract, `V2__agents.sql`, Spring AI backend,
`V3__drop_profiles.sql`, technical docs. Pending: end-to-end tests with real
keys and the visual guide (screenshots). One responsive
PWA for Android/Windows/Linux.

Session invariant: `startPage` is the reading start, `endPage` is a
reading-progress marker (furthest page reached), and `currentPage` is freely
navigable. Every chat turn reads the activity range (required); the summary is
capped at 50 pages, chat has no page cap yet. The AI *activities* (panel quiz, summary modal, chat
quick-actions) run on a client-side **activity page range** — shared per
session, not persisted, default "pages read so far", editable — passed on each
request and clamped to the document. Quiz question count is independent of the
range width. See ADR-024.

Pages can be **physical** (raw PDF index, default) or **editorial**
(printed/front-matter-offset numbers) — every page-range request carries a
`pageMode`, converted in exactly one place (`PageRangeResolver`) using
`Document.paginationOffset`, detected by AI **at most once per document**
and cached (`paginationStatus`); a manually-set offset is never overwritten
by that lazy detection. See ADR-030 — read it before touching pagination,
this has been re-discussed and re-forgotten before.

## Fixed stack

- Backend: Spring Boot 4, Java 21, Gradle, JPA, Flyway, PostgreSQL (dev/deployed), H2 in PostgreSQL mode (tests/no-Docker), Spring Security + JWT, WebClient (shared timeouts via `config/OutboundHttp`).
- Frontend: React + TypeScript + Vite + Tailwind + PWA + react-pdf.
- AI: Spring AI 2.1 model libraries (no starters): one `ChatClient` per provider (`claude`, `openai`, `kimi`, `ollama`; Ollama dev-only), per-session choice, `AgentCall` as the single entry point. Prompt caching: Claude `CONVERSATION_HISTORY`, OpenAI/Kimi `prompt_cache_key`. The old `AiProvider` classes remain only for vision (pagination offset, figure placement).
- Voice: server-side `SpeechToTextProvider` / `TextToSpeechProvider` (OpenAI impl); browser `SpeechRecognition` only as a fallback.

## Conventions

- Code in English: `Document`, `Session`, `Agent`, `Skill`, `Message`. The profile model (`AiProfile` / `ReaderProfile` / `AppProfileSlot`, difficulty, capabilities) is gone (V3, ADR-035).
- Base package: `com.booki`.
- Backend: Controller → Service (interface) → ServiceImpl → Repository. Write DTOs carry `@Valid` constraints; multi-write services are `@Transactional`; uncaught errors are sanitized. Security posture: ADR-016.
- Frontend: `pages/` → `components/` → `api/` → `hooks/`. `npm run lint` + `tsc --noEmit` + `build` are the CI gate.
- Prompt content: see `docs/prompts.md`. `resources/agents/` (base rules, BooKI, template) and `resources/skills/` are the prompts; build them as `Message` lists, never `.system(String)`. Each skill works one way everywhere: quiz via `QuizSkill` (panel recorded, chat practice not recorded), summary via `summary.md` (streamed panel, chat, save as PDF). Quiz questions are open (no multiple choice); grading returns `SCORE` + a teaching `FEEDBACK` that states the answer, and `correct = score ≥ 0.6` (ADR-023). The Node mock is only a UI fixture and does not mirror production prompt quality.
- Visual guide: `docs/booki-guide.html` + `docs/images/` → `docs/booki-guide.pdf` via `scripts/build-guide.mjs`, which also syncs the copies in `frontend/public/` (landing "Learn more") and `backend/src/main/resources/welcome/` (seeded `@Async` into every new account's library on sign-up — ADR-022, `config/AsyncConfig`, toggle `WELCOME_DOCUMENT_ENABLED`). All three PDFs are committed; rerun the script after editing the HTML.

## What NOT to do without asking

- Don't add microservices, Kafka, Redis, a vector DB, a second agent framework (Spring AI is the agreed one, ADR-035), multi-agent setups, or a new client stack (Flutter/RN/Tauri).
- Don't change the database without agreement. `V1__init.sql` is frozen; changes go in new migrations (ADR-032).
- Don't introduce heavy new dependencies.
- Don't introduce SSE/WebSocket/WebRTC without a concrete streaming requirement (the summary stream, ADR-034, is the only one).
- Don't break pagination: physical vs editorial pages go through `PageRangeResolver` only (ADR-030).
- Don't change the product principles (reading is never blocked, not an LMS, PDF stays the protagonist).

## Usual next steps

1. Start PostgreSQL with Docker Compose.
2. Run the backend in dev.
3. Install frontend dependencies with npm and start the dev server.
4. Test the flow: register → upload PDF → create session → chat (`/quiz`, `/resumen`) → quiz panel → summary → save as PDF. With `local`, set `AI_PROVIDER=claude` in `.env` to use Claude instead of Ollama.
