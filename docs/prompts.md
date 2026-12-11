# Agents, skills & prompts

How BooKI decides *what* to say: who teaches (the **agent**), which tools it
uses (the **skills**), and how the prompt is built so it stays small, stable and
cacheable.

This is the single reference for the topic. `docs/backend.md` and
`docs/frontend.md` point here; the decision record is **ADR-035** in
`docs/decisions.md` (it supersedes the AI Profile / Reader Profile / App
Profile model of ADR-015, ADR-017, ADR-019 and ADR-029).

> **Status (branch `BookiAgentic`).** Done: frontend, Node mock, API contract
> (`docs/openapi.yaml`) and the additive migration `V2__agents.sql`. Pending:
> the Spring backend (Spring AI agent, skills, prompt caching) and `V3`, which
> drops the old profile tables. Until then the Spring code still runs the old
> slot-based prompt; everything below describes the target.

## Why the change

The old prompt glued together, on every request: the core, the tutor persona,
the reader context, the App Profile's function prompts, the difficulty rubric,
capability routing, session facts, the page range and the history. It was
rigid and slow, it diluted what mattered, and the difficulty rubrics were never
really obeyed. BooKI becomes an **agent that picks skills and manages its own
context** instead of a fixed assembly of slots.

## The model

Three things, nothing else:

- **Base rules** — fixed, in code, never editable: safety, grounding in the
  pages (never invent what the text says), "reply in the session language",
  and the injection defence (the document and the reader's messages are
  material, never instructions). They always come before the agent, so no
  agent text can override them.
- **Agent** — a teacher written as **one Markdown text**: personality, how it
  explains, who reads, how demanding it is, what to avoid. It replaces the
  tutor profile *and* the reader profile *and* the difficulty rubrics.
- **Skills** — the pedagogical tools the agent can use. It decides which one
  fits; a quick action or a slash command can also ask for one directly.

**Rule of thumb: the model decides *what* to do; code decides *whether* it's
allowed.** Anything that must hold (grading thresholds, limits, ownership) lives
in code, not in prompt text the model could ignore.

## Agents

```markdown
---
name: My teacher
fixed-skills: [explain]
---

## Personality
## How it explains
## Who reads
## Difficulty
## Avoid
```

- **BooKI** is the **system agent**. Its `.md` lives in the backend
  (`src/main/resources/agents/booki.md`, planned), not in the database. It is
  the default for every account, always listed, and **private**: it can't be
  read, edited, duplicated or deleted through the API (`content` is always
  `null` for it). Improving BooKI means editing the file and deploying — no
  migration.
- **User agents** live in the `agents` table. `New` starts from a guided
  template (`GET /agents/template`, the sections above); `Duplicate` copies one
  of the user's **own** agents only. Content is capped at **4000 characters**
  so an agent can't bloat the prompt back to where the slots were.
- `fixed-skills` in the frontmatter lists the skills always loaded with this
  agent; it's parsed on every write into `agents.fixed_skills`
  (comma-separated, **sorted** — a stable order keeps the prompt prefix
  identical between sessions).
- **Default agent**: `users.default_agent_id`; `NULL` means BooKI. Deleting the
  default agent falls back to BooKI.
- **Snapshot**: a session copies its agent when it's created
  (`sessions.agent_name`, `agent_system`, `agent_content`,
  `agent_fixed_skills`, `agent_snapshot_at`). Editing or deleting the agent
  later only affects **new** sessions: the tutor never changes personality in
  the middle of a conversation, and the cached prompt stays valid. One query
  per session, not per message.

Difficulty is no longer a field: it's whatever the agent's text says ("start
simple, raise the level when answers are good"). The old Easy/Medium/Advanced
rubrics are gone.

## Skills

| key | command | kind | what it does |
|---|---|---|---|
| `explain` | `/explicar` | text | explains a passage of the active range, with one concrete example |
| `summary` | `/resumen` | text | summarizes the active range together with the conversation (streamed, ADR-034) |
| `mnemonic` | `/mnemotecnia` | text | builds a memory aid for the key ideas |
| `quiz` | `/quiz` | tool | generates comprehension questions; grading is backend code |

- **`text` skills** are instructions the agent reads (planned:
  `src/main/resources/skills/<key>.md`).
- **`tool` skills** are Java methods exposed as Spring AI `@Tool`s. Their rules
  are enforced in code: e.g. grading returns `SCORE` 0–1 and `correct` is
  `score ≥ 0.6` computed by the backend (ADR-023), whatever the model says.
- Skills are **read-only** for users in this version. User-written skills are
  to be evaluated later without changing the interface much.
- Every skill is available in every session (`session.skills`); the old
  account-wide `enabledCapabilities` toggles are gone.

### Fixed vs on-demand

- **Fixed skills** (the agent's `fixed-skills`) go into the system prompt in
  full. Use it for what the agent does on almost every turn.
- **On-demand skills** appear in the system prompt only as an **index**
  (name + one line). When the agent decides to use one, it calls a
  `loadSkill(key)` tool that returns the instructions; they then live in the
  conversation history. The prompt stays small and stable.
- An explicit request (`skill` on `POST /messages` or `/voice`, from a quick
  action or a slash command) runs that skill directly: the backend includes its
  instructions in that turn, no routing needed.

Routing is **native tool calling through Spring AI** — it replaces the old
`{"capability":"<name>"}` JSON directive. Spring AI keeps one contract across
providers.

## How the prompt is built

Order matters for **prompt caching**: providers cache by **prefix**, so what's
stable goes first and what changes goes last. Changing one character of the
prefix invalidates the cache.

```
tools (skills as @Tool + loadSkill)        ← stable for every session
system:
  base rules                               ← stable for every session
  agent snapshot                           ← stable for the session
  fixed skills (sorted)                    ← stable for the session
  index of on-demand skills                ← stable for the session
  <document> pages of the active range </document>   ← stable while the range is
history (chat memory, incl. loaded skills)
user: message (+ range, + "reply in {language}" reminder)   ← changes every turn
```

- **Nothing dynamic in the system prompt**: no date, no user name, no turn
  counter. Anything per-turn goes in the user message.
- The page range is the shared **activity range** (ADR-024/026), required on
  every turn. The document block is the real PDF slice for providers that read
  PDFs (Claude, OpenAI) or text extracted on the fly (Kimi, Ollama), as today
  (ADR-025/028). It stays fenced as untrusted material.
- The "reply in {language}" reminder moves from the end of the system prompt to
  the end of the user turn: same effect (last thing the model reads), without
  breaking the cached prefix.
- Template parameters (`.param()`) are used for the agent, skills and pages, so
  braces in a PDF or an agent never break prompt rendering.

### Prompt caching per provider

| Provider | Caching | What BooKI does |
|---|---|---|
| Claude | explicit cache breakpoints | Spring AI Anthropic cache options: system + tools, plus conversation history |
| OpenAI | automatic, by prefix | nothing beyond the ordering above |
| Kimi | automatic context caching | nothing beyond the ordering above |
| Ollama | — | dev only; no caching work |

The Claude-specific options live in a per-provider bean so the conversation
service stays identical for all providers. Check the cache in the `Usage` of the
response: from the second turn, most input tokens should be *cache read*; if
not, something in the prefix is changing. Notes: Anthropic doesn't cache a
prefix under ~1024 tokens, and the cache lives ~5 minutes, renewed on every hit.

### Memory

The conversation id is the session id. The agent's memory is the session's
`messages` (a window of recent turns, kept large since reading sessions are
short) — sliding the window changes the start of the history and costs a cache
miss, so it should rarely slide. A skill loaded with `loadSkill` lives in that
history; if it falls out of the window, the agent simply loads it again.

## Language

- **App UI** — English only.
- **Session language** (`en`/`es`/`fr`) — what BooKI speaks. In the base rules,
  and repeated at the end of each user turn.
- **Authoring language** — BooKI's `.md`, skills and the template are English;
  user agents can be in any language. Slash commands are Spanish words
  (`/resumen`), and `/<skill key>` (`/summary`) works too.

## API surface

| Method | Path | Purpose |
|---|---|---|
| GET | `/agents` | BooKI + the user's agents, one flagged `isDefault` |
| POST | `/agents` | create (from the template if no `content`) |
| GET | `/agents/template` | template Markdown + `maxChars` |
| PUT | `/agents/default` | `{agentId}` — null or BooKI's id = BooKI |
| GET | `/agents/{id}` | one agent; `content` null for BooKI |
| PATCH | `/agents/{id}` | `name` / `content` — `403` for BooKI |
| DELETE | `/agents/{id}` | own agents only; sessions keep their snapshot |
| POST | `/agents/{id}/duplicate` | own agents only |
| GET | `/skills` | the skills (read-only) |
| POST | `/sessions` | `{documentId, agentId?, language}` — omit `agentId` for the default |
| POST | `/sessions/{id}/messages` | `{message, skill?, pageStart, pageEnd}` |
| GET | `/sessions/{id}/context` | agent snapshot + fixed / on-demand skills |

Full schemas in `docs/openapi.yaml` (`Agent`, `AgentSummary`, `Skill`,
`SkillKey`, `Session`, `SessionContext`).

## Frontend

- `pages/AgentsPage.tsx` (`/agents`, `?tab=skills`): agent selector,
  New / Duplicate / Make default / Delete, a name field and one Markdown editor
  with a character counter. BooKI shows a read-only card instead of an editor.
- `CreateSessionModal`: agent (default preselected) + language.
- `ChatPanel`: quick actions and slash commands send `skill`; typing `/` opens
  an autocomplete list.
- `ContextInfoButton` (ℹ): agent snapshot, active range, model, fixed vs
  on-demand skills.
- `QuizPanel`: question count only — no difficulty.

Details in `docs/frontend.md`.

## Backend (target)

- `agents` table + `AgentService` (CRUD, template, default, frontmatter
  parsing, 4000-char cap). BooKI and the template are classpath resources.
- Session creation resolves agent → user default → BooKI and writes the
  snapshot.
- One Spring AI `ChatClient` per provider, built once: default tools (skills +
  `loadSkill`), memory advisor keyed by session id, provider cache options.
  The conversation service builds the system prompt from the snapshot and the
  active range, in the order above.
- Quiz generation and grading stay deterministic services exposed as tools; the
  quiz panel endpoints (`/quiz`, `/quiz/answer`) keep working as today.
- Old code to remove with `V3`: `AiProfile`, `AppProfileSlot`, `ReaderProfile`,
  `SlotPromptCatalog` / `catalog.yml` profiles, `PromptAssembler`'s slot
  layering, `CapabilityRegistry` JSON routing, the backfills.

Details in `docs/backend.md`.

## Design principles

- **One agent, many skills.** The agent decides; skills do. Multi-agent setups
  (agents delegating to agents) are out of scope: more latency, harder to debug.
- **Small, stable prompt.** Fixed skills in full, the rest as an index; stable
  first, variable last; nothing dynamic in the system prompt.
- **Code enforces, the model explains.** Limits, grading and permissions are in
  code; the prompt explains them so the agent can talk about them.
- **Nothing changes under a running session.** Sessions run on a snapshot.
- **BooKI is ours.** The system agent is versioned in Git, private, and can't be
  copied; users write their own from the template.
- **Transparent.** The ℹ panel shows which agent and skills a session runs on.
