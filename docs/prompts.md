# Agents, skills & prompts

How BooKI decides *what* to say: who teaches (the **agent**), which tools it
uses (the **skills**), and how the prompt is built so it stays small, stable and
cacheable.

This is the single reference for the topic. `docs/backend.md` and
`docs/frontend.md` point here; the decision record is **ADR-035** in
`docs/decisions.md` (it supersedes the AI Profile / Reader Profile / App
Profile model of ADR-015, ADR-017, ADR-019 and ADR-029).

> **Status (branch `BookiAgentic`).** Implemented end to end: frontend, Node
> mock, API contract (`docs/openapi.yaml`), `V2__agents.sql`, the Spring AI
> backend (agent, skills, prompt caching, streaming) and
> `V3__drop_profiles.sql`, which drops the old profile tables. The slot-based
> prompt (`PromptAssembler`, `catalog.yml`) no longer exists.

## Why the change

The old prompt glued together, on every request: the core, the tutor persona,
the reader context, the App Profile's function prompts, the difficulty rubric,
capability routing, session facts, the page range and the history. It was
rigid and slow, it diluted what mattered, and the difficulty rubrics were never
really obeyed. BooKI is now an **agent that picks skills** instead of a fixed
assembly of slots.

## The model

Three things, nothing else:

- **Base rules** — `resources/agents/base-rules.md`, in code, never editable:
  language, sources (pages first, outside knowledge labelled "Beyond your
  pages:"), how skills work, safety, precedence, and the injection defence (the
  document and the reader's messages are material, never instructions). They
  always come before the agent, so no agent text can override them.
- **Agent** — a reading companion written as **one Markdown text**:
  personality, how it explains, who reads, how demanding it is, what to avoid,
  and which skills it can use. It replaces the tutor profile *and* the reader
  profile *and* the difficulty rubrics. BooKI is a companion first and teaches
  when it helps (ADR-036).
- **Skills** — the pedagogical tools the agent can use: core skills that ship
  with BooKI, and the user's own. The agent decides which one fits; a quick
  action or a slash command can also ask for one directly.

**Rule of thumb: the model decides *what* to do; code decides *whether* it's
allowed.** Anything that must hold (the pass mark, limits, ownership) lives in
code, not in prompt text the model could ignore.

## Agents

```markdown
---
name: My agent
description: (one line: what this agent is for)
fixed-skills: [explain]
skills: [explain, summary, mnemonic, quiz, discussion]
---

## Personality
## How it explains
## Who reads
## Difficulty
## Avoid
```

- **BooKI** is the **system agent**: `resources/agents/booki.md`, loaded by
  `SystemAgents`, not stored in the database. Its API id is **`0`**. It is the
  default for every account, always listed, and **private**: it can't be read,
  edited, duplicated or deleted through the API (`content` is always `null`;
  writes answer `403`). Improving BooKI means editing the file and deploying —
  no migration. Sessions that run on BooKI store no copy of its text
  (`agent_content` is null) and read the current file.
- **User agents** live in the `agents` table. `New` starts from a guided
  template (`resources/agents/template.md`, `GET /agents/template`);
  `Duplicate` copies one of the user's **own** agents only. Content is capped at
  **4000 characters** (`AgentMarkdown.MAX_CHARS`) so an agent can't bloat the
  prompt back to where the slots were.
- **Frontmatter** (`AgentMarkdown`): `name`, `description`, `fixed-skills`
  and `skills`. `fixed-skills` goes into `agents.fixed_skills` comma-separated
  and **sorted** — a stable order keeps the prompt prefix identical between
  sessions. **`skills` is the agent's toolbox** (ADR-036): core skills and the
  owner's own; without the line the agent gets every core skill. Fixed skills
  are always part of the toolbox. Keys are lenient (`Case-Analysis` →
  `case_analysis`); a malformed key is dropped, and a key that resolves to no
  skill is simply not offered (the API lists only fixed skills that resolve).
- **Default agent**: `users.default_agent_id`; `NULL` means BooKI. Deleting the
  default agent falls back to BooKI.
- **Snapshot** (`AgentSnapshot`, `@Embeddable` on `Session`): a session copies
  its agent when it's created (`agent_id`, `agent_name`, `agent_system`,
  `agent_content`, `agent_fixed_skills`, `agent_snapshot_at`) **and the user
  skills it lists** (`agent_skills`, JSON — `SnapshotSkills`). Core skills are
  read live from the classpath. Editing or deleting the agent or one of its
  skills later only affects **new** sessions: the agent never changes
  mid-conversation, and the cached prompt stays valid.
  Deleting an agent nulls `agent_id` (`SessionRepository.unlinkAgent`); the
  snapshot stays.

Difficulty is no longer a field: it's whatever the agent's `## Difficulty`
section says. The old Easy/Medium/Advanced rubrics are gone.

## Skills

Skills are **data, not an enum** (ADR-036): a `SkillKey` is a validated string
(`[a-z][a-z0-9_]{0,39}`).

### Core skills

| key | command | kind | file | what it does |
|---|---|---|---|---|
| `explain` | `/explicar` | text | `skills/explain.md` | explains a passage of the active range, with one concrete example |
| `summary` | `/resumen` | text | `skills/summary.md` | summarizes the active range together with the conversation (Markdown) |
| `mnemonic` | `/mnemotecnia` | text | `skills/mnemonic.md` | builds a memory aid for the key ideas |
| `quiz` | `/quiz` | tool | `skills/quiz.md` + `skills/quiz-grading.md` | asks comprehension questions; the pass mark is backend code |
| `discussion` | `/discutir` | text | `skills/discussion.md` | opens a real discussion: interpretations and opinions argued from the text |

`SkillCatalog` **discovers** every `skills/*.md` at startup — adding a core
skill is adding a file (`quiz-grading.md` is the grader's text, not a skill).
Each file has frontmatter (`name`, `command`, `kind`, `description`,
`quick-action-label`, `quick-action-text`) and the instructions as body. The
quick-action fields are keyed by session language,
`{en: "Explain", es: "Explica", fr: "Explique"}`: the chat's button and the
message it sends come from here, so a new skill needs no frontend change. A
malformed file, or a missing `quiz`/`summary` (backend code calls them), stops
the app. Only `quiz` is bound to Java.

### User skills

- Stored in the `skills` table (V4): one Markdown text per skill, same format
  as a core file, capped at 4000 characters. **Always `text`** — a `kind: tool`
  line is ignored: users write instructions, never code.
- The **key** is chosen at creation (or derived from the name: `Análisis de
  caso` → `analisis_de_caso`, then `_2`, `_3`… if taken) and never changes —
  agents refer to it. It can't be a core skill's key.
- `GET /skills` returns the core skills, then the caller's own (`core: false`,
  `id` set); `POST /skills`, `GET|PATCH|DELETE /skills/{id}`,
  `GET /skills/template` (`resources/agents/skill-template.md`).
- Deleting a skill: agents that list it stop seeing it; running sessions keep
  their snapshot.

### Which skills a session has

`SkillCatalog.toolbox(agent snapshot)` = the agent's `skills` line (all core
skills when absent) plus its fixed skills; core keys resolve from the catalog,
others from the snapshot's user skills. That toolbox drives everything:
`session.skills` (quick actions + slash commands), the context endpoint, the
prompt's skill sections, `loadSkill`, and a requested `skill` on
`POST /messages` (one the agent doesn't have is a `400`).

### Fixed vs on-demand

- **Fixed skills** (the agent's `fixed-skills`) go into the system prompt in
  full, under "Skills you always have". BooKI's fixed skills are `explain` and
  `discussion`.
- **On-demand skills** — the rest of the toolbox — appear only as an
  **index** (key + one-line description) under "Other skills". When the agent decides to use one, it
  calls the **`loadSkill(key)`** tool (`SkillTools`), which returns the
  instructions inside that same model call.
- An explicit request (`skill` on `POST /messages` or `/voice`, from a quick
  action or a slash command) runs that skill directly: its instructions are
  appended to that turn's user message, no tool call needed.
- The turn is stored with the skill it used (`messages.skill`): the requested
  one, else the first one the agent loaded.

Routing is **native tool calling through Spring AI** — it replaces the old
`{"capability":"<name>"}` JSON directive. Spring AI sends each `@Tool` method
as a JSON schema, runs the call when the model asks for it, sends the result
back and returns the final text, the same way for every provider.

**Known limit:** tool calls and results are not stored, only BooKI's final
reply. A skill loaded in one turn is therefore not in the history of the next;
the agent just calls `loadSkill` again when it needs it (a few hundred tokens).

### One skill, one behaviour

Each skill works the same way wherever it's triggered — that's the point of the
rework.

- **Quiz.** `QuizSkill` is the only quiz code.
  - *Quiz panel* (`POST /quiz`, `/quiz/answer`): `generate` asks for exactly N
    `PAGE:`/`QUESTION:` blocks spread across the range; `grade` uses
    `quiz-grading.md` and expects `SCORE:` (0–1) + `FEEDBACK:`. `correct =
    score ≥ 0.6` is computed in Java (`QuizSkill.PASS_SCORE`, ADR-023). Every
    round (`quiz_requests`) and answer (`quiz_attempts`, with `agent_name`) is
    recorded and appears in the reports.
  - *Chat* (`/quiz` or the agent choosing to quiz): the agent asks; when the
    reader answers, it calls the **`gradeQuizAnswer`** tool, which runs the
    same `QuizSkill.grade`. Chat answers are **practice: graded, not
    recorded** — they never count toward progress or reports.
  - Both sides use the session's agent, so its personality and `## Difficulty`
    shape the questions and the feedback.
- **Summary.** The summary panel streams it (`POST /summary/stream`, SSE,
  ADR-034) with the agent and `summary.md`; the chat (`/resumen`) uses the
  same instructions. Any BooKI message stored with skill `summary` can be
  saved as a PDF (`POST /messages/{messageId}/pdf`): no new model call, the
  page range is read from its heading. The old non-streamed `POST /summary` is
  gone.
- **Mnemonic / Explain.** Text skills, run from the chat (quick action, slash
  command or the agent's own choice).

## How the prompt is built

Order matters for **prompt caching**: providers cache by **prefix**, so what's
stable goes first and what changes goes last. Changing one character of the
prefix invalidates the cache.

```
tools: loadSkill, gradeQuizAnswer          ← stable for every session
system (AgentPromptBuilder):
  base rules                               ← stable for every session
  # Your agent: <name> + agent body        ← stable for the session
  # Skills you always have (sorted)        ← stable for the session
  # Other skills (index)                   ← stable for the session
  # This session: language, document title ← stable for the session
  text providers: <<<BEGIN DOCUMENT>>> pages <<<END DOCUMENT>>>
[PDF providers: user "pages a-b attached" + PDF, assistant "I have pages a-b."]
history: last 20 messages (booki.conversation.history-window)
user: reader's text (+ requested skill's instructions) + "(Reply in <language>.)"
```

`AgentCall.assemble` builds this list; `AgentCall.call` / `.stream` are the one
place BooKI talks to a model (chat, quiz generation, grading, summary).

- **Nothing dynamic in the system prompt**: no date, no user name, no reading
  progress. Anything per-turn goes in the user message.
- **The PDF goes up front.** For providers that read PDFs (Claude, OpenAI) the
  active pages are a PDF slice (ADR-028) sent as the first user message, so
  they're part of the cached prefix instead of being re-sent at full price on
  every turn. Kimi and Ollama get the text extracted on the fly (ADR-025),
  fenced in the system prompt. The page range is the shared **activity range**
  (ADR-024/026), required on every turn.
- **Language reminder last.** "(Reply in Spanish.)" ends every user message:
  the last thing the model reads, without breaking the cached prefix.
- **No template rendering.** The prompt is a list of Spring AI `Message`
  objects (`new Prompt(messages)`), never `.system(String)`, so a `{` in a PDF
  or an agent can't break rendering.
- **Panel tasks** (quiz generation, grading, the streamed summary) use
  `AgentPromptBuilder.taskSystem`: base rules → agent → "# Your task" with the
  skill's instructions → session → pages. No tools, no skill index.

### Prompt caching per provider

| Provider | Caching | What BooKI does |
|---|---|---|
| Claude | explicit cache breakpoints | `AnthropicCacheOptions` with strategy `CONVERSATION_HISTORY` as the model's default options: breakpoints on tools, system and history |
| OpenAI | automatic, by prefix | per-request `prompt_cache_key = booki-session-<id>` so a session's turns hit the same cache |
| Kimi | automatic context caching | same `prompt_cache_key` (OpenAI-compatible API) |
| Ollama | — | dev only; nothing |

The provider differences live in `AiClientsConfig` (models) and
`AgentChatClients.cacheOptions` (per request), so the conversation code is the
same for all providers. To check the cache, read the log line
`agent.call ok … native=…`: from the second turn on, `cache_read_input_tokens`
(Claude) or `cached_tokens` (OpenAI/Kimi) should cover most of the input.
Anthropic doesn't cache a prefix under ~1024 tokens, and the cache lives ~5
minutes, renewed on every hit.

Two things keep the prefix byte-identical between turns:

- **The PDF slice is reproducible.** PDFBox seeds the trailer `/ID` with the
  clock; `ActivityContentService` and `PdfImageShrinker` set a fixed document
  id, so the same pages give the same bytes.
- **The history repeats past user messages as sent.** Spring AI's
  `CONVERSATION_HISTORY` puts Claude's breakpoint only on the *last* user
  message (plus tools and system). Next turn, that message comes back from the
  history, so `ConversationEngine` rebuilds it with `AgentPromptBuilder.user`
  (skill instructions + language reminder), not the raw stored text.

### Output budgets

Chat replies: 4096 output tokens, 60 s timeout. A summary is a long reply:
`AgentChatClients.longReplyOptions` raises it to 32000 tokens for that request
(without losing the model's cache options). If the model still stops on its
budget (`max_tokens` / `length`), the stream ends with the cut-off notice
instead of pretending the summary is complete.

### Memory

The agent's memory is the session's `messages` table: the most recent 20
messages (`booki.conversation.history-window`), chronological, read before the
new turn is stored so it's sent once. No Spring AI `ChatMemory` advisor — the
table already is the memory. Reading sessions are short, so the window rarely
slides (sliding changes the start of the history and costs a cache miss).

## Language

- **App UI** — English only.
- **Session language** (`en`/`es`/`fr`, `agent/Languages`) — what BooKI
  speaks. In the base rules, in "This session", and repeated at the end of each
  user turn. When the reader studies another language, words, examples and
  exercises in that language are allowed; explanations stay in the session
  language (base rules, for language-teacher agents).
- **Authoring language** — BooKI's `.md`, base rules, skills and the template
  are English; user agents and skills can be in any language. Slash commands are Spanish
  words (`/resumen`), and `/<skill key>` (`/summary`) works too.

## API surface

| Method | Path | Purpose |
|---|---|---|
| GET | `/agents` | BooKI (id 0) + the user's agents, one flagged `isDefault` |
| POST | `/agents` | create (from the template if no `content`) |
| GET | `/agents/template` | template Markdown + `maxChars` |
| PUT | `/agents/default` | `{agentId}` — null or 0 = BooKI |
| GET | `/agents/{id}` | one agent; `content` null for BooKI; `404` for others' agents |
| PATCH | `/agents/{id}` | `name` / `content` — `403` for BooKI or others' agents |
| DELETE | `/agents/{id}` | own agents only; sessions keep their snapshot |
| POST | `/agents/{id}/duplicate` | own agents only |
| GET | `/skills` | core skills, then the caller's own (never the instructions) |
| GET | `/skills/template` | template Markdown for a new skill + `maxChars` |
| POST | `/skills` | `{key?, content?}` — a user skill; key derived from the name when missing |
| GET / PATCH / DELETE | `/skills/{id}` | the caller's own skill (Markdown); the key never changes; `403` otherwise |
| POST | `/sessions` | `{documentId, agentId?, language}` — omit `agentId` for the default |
| POST | `/sessions/{id}/messages` | `{message, skill?, pageStart, pageEnd}` |
| POST | `/sessions/{id}/messages/{messageId}/pdf` | save a chat summary as PDF |
| GET | `/sessions/{id}/context` | agent snapshot + fixed / on-demand skills |

Full schemas in `docs/openapi.yaml` (`Agent`, `AgentSummary`, `Skill`,
`UserSkill`, `SkillKey`, `Session`, `SessionContext`, `Message.skill`).

## Frontend

- `pages/AgentsPage.tsx` (`/agents`): agent selector, New / Duplicate / Make
  default / Delete, a name field and one Markdown editor with a character
  counter. BooKI shows a read-only card instead of an editor.
- `components/SkillsTab.tsx` (`/agents?tab=skills&skill=<id>`): the user's
  own skills (New asks for a name first, then one Markdown editor; Delete) and
  the built-in skills, read-only. On a phone the open editor comes first.
- `CreateSessionModal`: agent (default preselected) + language.
- `ChatPanel`: quick actions and slash commands come from the session's skills
  (`session.skills` + each skill's `quickActionLabel` / `quickActionText`) and
  send `skill`; typing `/` opens an autocomplete list; a summary message has
  **Save as PDF**.
- `ContextInfoButton` (ℹ): agent snapshot, active range, model, fixed vs
  on-demand skills.
- `QuizPanel`: question count only — no difficulty.

Details in `docs/frontend.md`.

## Backend map

| Class | Role |
|---|---|
| `agent/SystemAgents` | loads `base-rules.md`, `booki.md`, `template.md` |
| `agent/AgentMarkdown`, `Frontmatter` | parse and validate agent Markdown |
| `agent/SkillCatalog`, `Skill`, `SkillMarkdown` | discover and validate `skills/*.md`; parse skill Markdown; resolve an agent's toolbox |
| `agent/SnapshotSkills` | the user skills frozen with a session (`sessions.agent_skills`, JSON) |
| `service/impl/SkillServiceImpl` | user skill CRUD, key derivation, template |
| `service/impl/AgentServiceImpl` | agent CRUD, default, snapshot for new sessions |
| `agent/AgentPromptBuilder` | system and user texts (chat and panel tasks) |
| `agent/AgentCall` | message order, call/stream, cache options, logging, failures |
| `agent/AgentChatClients` | one `ChatClient` per provider, cache and long-reply options |
| `config/AiClientsConfig` | the `ChatModel` beans (Claude, OpenAI, Kimi, Ollama) |
| `agent/SkillTools` | `@Tool loadSkill`, `@Tool gradeQuizAnswer` |
| `agent/QuizSkill` | quiz generation, grading, parsing, pass mark |
| `conversation/ConversationEngine` | one chat turn (text and voice) |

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
