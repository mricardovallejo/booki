# BooKI Backend

> **Agentic backend (ADR-035, branch `BookiAgentic`).** One agent per session
> that picks skills, built on **Spring AI 2.1** (model libraries, no starters).
> The old profile model was removed with `V3__drop_profiles.sql`. The prompt
> design lives in `docs/prompts.md`.

## Profiles

- `dev` (default): PostgreSQL on localhost:5432 (via `docker compose up -d`). Same engine as the deployed environment.
- `local`: file-based H2 (`~/booki-local-db`) with `AUTO_SERVER=TRUE`, in PostgreSQL compatibility mode. Ideal for development without Docker.
- `test`: in-memory H2 (PostgreSQL mode), Flyway disabled.

### Running locally with H2

```bash
cd backend
./gradlew bootRunLocal
```

This starts the backend on `http://localhost:8080` without needing PostgreSQL or Docker.

## Main entities

- `User`: email, password hash, display name, `defaultAgentId` (the agent new sessions start with; `null` = BooKI), and `defaultReportEmail` — the account's default report recipient(s), one address or several separated by `;` (ADR-030). Who is reading and how BooKI teaches live in **agents** (ADR-035).
- `Document`: metadata for a PDF uploaded by the user (title, file path, page count), plus `paginationOffset` + `paginationStatus` (`unknown`/`manual`/`auto_detected`/`detection_failed`) — the physical PDF page on which this book's own printed page "1" appears, detected by AI at most once and cached, or set by hand; `MANUAL` is never overwritten by auto-detection (ADR-030). No page-level entity anymore: a document-capable provider reads a real slice of the PDF — physically cut to just the requested range, fresh on every turn, never the whole book (ADR-025/028); `ActivityContentService` extracts plain text the same way, uncached, only as a fallback for a provider that can't read PDFs (Kimi, Ollama).
- `Agent`: a reading companion written as one Markdown text (`name`, `content` ≤ 4000 characters, `fixedSkills` parsed from the frontmatter; its `skills:` line is the toolbox, ADR-036). Per user. **BooKI**, the system agent, is not a row: it's a classpath file (`resources/agents/booki.md`) with API id `0`, default for everyone, private (its content is never returned; edit, duplicate and delete answer `403`). The guided template for new agents is also a classpath resource. ADR-035, `docs/prompts.md`.
- `UserSkill` (`skills` table, V4): a user's own skill — one Markdown text, always a `text` skill, `key` unique per user and fixed at creation. Core skills are not rows: `SkillCatalog` discovers `resources/skills/*.md`. `SkillKey` is a validated string (`SkillKeyConverter` reads old upper-case enum values). A session freezes the user skills its agent lists in `sessions.agent_skills`. ADR-036, `docs/prompts.md`.
- `Skill`: not an entity — a fixed catalog (`explain`, `summary`, `mnemonic` as instruction files; `quiz` as backend code exposed as a Spring AI `@Tool`). Read-only. Files: `resources/skills/<key>.md` (+ `quiz-grading.md`), loaded and validated at startup by `SkillCatalog`.
- `Tag`: a per-user label a document can be filed under (many-to-many with `Document`); exposed via the `/api/collections` endpoints for historical reasons — see note below.
- `Session`: an open-ended reading journey. `startPage` records where it began, `endPage` grows to the furthest page reached, and `currentPage` is freely navigable across the document. It also stores `language`, `aiProvider` (nullable) and a **snapshot of its agent** taken at creation — `agentId` (link only, `ON DELETE SET NULL`; null for BooKI), `agentName`, `agentSystem`, `agentContent`, `agentFixedSkills`, `agentSnapshotAt` — so editing or deleting the agent never changes a running session.
- `Message`: one turn of conversation history in a session (`USER` / `BOOKI`, `TEXT` / `VOICE`), plus the `skill` a turn ran, if any. It is also the agent's memory (conversation id = session id). Text and voice turns share this single model — a voice turn is just a `Message` whose `inputType` is `VOICE`; raw audio is never stored.
- `QuizRequest`: one generated quiz round — range, requested question count, and page mode — written at **generation** time, before any answer comes in, so the quiz report can state what was actually requested instead of reconstructing it from whichever questions happened to get answered (ADR-030).
- `QuizAttempt`: a generated quiz question for a page plus the reader's answer, correctness, score, and feedback; the `agentName` that asked it and, nullable, the `QuizRequest` round it answers (`ON DELETE SET NULL`).
- `SentReport`: a record of a progress/quiz report generated (and optionally emailed) for a session.

## REST API

All routes below are under `/api` and require a `Authorization: Bearer <jwt>` header unless noted otherwise.

### Auth — `/api/auth` (public)

| Method | Route | Description |
|--------|------|-------------|
| POST | `/api/auth/register` | Register with email/password, returns a JWT + the new user (`201`) |
| POST | `/api/auth/login` | Login, returns a JWT + the user |
| POST | `/api/auth/forgot-password` | Request a reset link. Always `202`, so it cannot reveal who has an account. Goes to the account email, or to `deliverTo` if allowlisted (ADR-033) |
| POST | `/api/auth/reset-password` | Set a new password with the emailed token (1 hour, stops working once the password changes) |

Email is normalized (trimmed + lowercased) before lookup/storage on both routes, so `Name@Example.com` and `name@example.com` are treated as the same account.

On register nothing AI-related is seeded: every account starts with BooKI as its agent (ADR-035). It then publishes a `UserRegisteredEvent`; unless `WELCOME_DOCUMENT_ENABLED=false`, `WelcomeDocumentProvisioner` reacts with `@TransactionalEventListener(AFTER_COMMIT)` + `@Async` (`config/AsyncConfig`, `backgroundTasks` pool) to drop the bundled BooKI guide into the new library (ADR-022) — off the request thread, so it adds nothing to the sign-up response.

### Users — `/api/users`

| Method | Route | Description |
|--------|------|-------------|
| GET | `/api/users/me` | Get the current user's profile |
| PATCH | `/api/users/me` | Update the display name and/or `defaultReportEmail` (one address or several separated by `;`; empty string clears it back to the app-wide default — learning preferences live in the user's agents) |
| POST | `/api/users/me/password` | Change the password. Requires `currentPassword`; a wrong one is a `400`. Already issued tokens stay valid until they expire |

### Documents — `/api/documents`

| Method | Route | Description |
|--------|------|-------------|
| GET | `/api/documents` | List the current user's PDFs |
| POST | `/api/documents` | Upload a PDF (multipart, field `file`); `400` if the bytes don't start with `%PDF-` (checked before PDFBox) or the PDF is unreadable; `413`/`400` past the 50 MB multipart cap |
| GET | `/api/documents/{id}` | Get one document's metadata |
| GET | `/api/documents/{id}/file` | Stream/view the PDF file |
| DELETE | `/api/documents/{id}` | Delete a document |
| POST | `/api/documents/{id}/pagination/detect` | Ask the app's default AI provider to find this book's printed-page offset from its first ~20 pages; always runs when called (unlike the lazy, at-most-once fallback below) and overwrites any existing offset, including a manually-set one — the frontend confirms with the user first in that case. ADR-030 |
| PATCH | `/api/documents/{id}/pagination` | `{offset}` — set the offset by hand (`paginationStatus=manual`, which the lazy fallback can then never silently overwrite) or `{offset: null}` to clear it back to `unknown`. ADR-030 |

Upload parsing, blob storage and row creation live in `DocumentService.importPdf(userId, title, bytes)`; `uploadDocument` just unwraps the multipart and delegates. The same method seeds the welcome guide (ADR-022). Import only reads the page count now (`pdDocument.getNumberOfPages()`) and stores the blob — no text extraction at upload, no per-page rows (ADR-025). Text (or, more often now, the PDF itself) only gets touched when an activity actually needs it — see `ActivityContentService` below.

### Agents — `/api/agents` · Skills — `/api/skills`

A session runs one **agent**; the agent picks **skills**. BooKI is the system
agent (listed first, the default unless the user picks another, `content`
always `null`, `403` on edit/duplicate/delete). Full model in
**`docs/prompts.md`**; the endpoints:

| Method | Route | Description |
|--------|------|-------------|
| GET | `/api/agents` | BooKI + the user's agents (no content), one flagged `isDefault` |
| POST | `/api/agents` | Create (`{name?, content?}`; no content = the template). `fixedSkills` parsed from the frontmatter |
| GET | `/api/agents/template` | `{content, maxChars}` |
| PUT | `/api/agents/default` | `{agentId}` — null or `0` (BooKI) resets to BooKI |
| GET | `/api/agents/{id}` | One agent with its content (`null` for BooKI); `404` for another user's agent |
| PATCH | `/api/agents/{id}` | `name` / `content` — own agents only (`403` otherwise) |
| DELETE | `/api/agents/{id}` | Own agents only; sessions keep their snapshot; a deleted default falls back to BooKI |
| POST | `/api/agents/{id}/duplicate` | Own agents only, named `"<name> (copy)"` |
| GET | `/api/skills` | `[{key, name, command, kind, description}]` |

### Collections (Tags) — `/api/collections`

> Mounted at `/api/collections` for historical reasons — the product/domain concept is **Tag**, not a nested "collection". See the comment on `TagController` and `docs/openapi.yaml`.

| Method | Route | Description |
|--------|------|-------------|
| GET | `/api/collections` | List the current user's tags |
| POST | `/api/collections` | Create a tag |
| PATCH | `/api/collections/{id}` | Rename a tag |
| DELETE | `/api/collections/{id}` | Delete a tag |
| PUT | `/api/collections/{id}/documents/{documentId}` | Add a document to a tag |
| DELETE | `/api/collections/{id}/documents/{documentId}` | Remove a document from a tag |

### Sessions — `/api/sessions`

Page fields have distinct meanings: `startPage` is where the session opens
(now purely informational, not a locked range — see below), `endPage` is a
reading-progress marker (the furthest page reached, only grows), and
`currentPage` is the page currently displayed. The reader may navigate to any
document page, including backward for review. The AI activities (quiz,
summary, chat quick-actions) run on a **client-side activity range** the
reader controls (default: pages read so far), passed on each request and
validated against the whole document (`1..pageCount`, clamped not rejected).
See ADR-024.

Every page-range-accepting request (session creation, messages, voice, quiz,
summary, reports) also accepts a `pageMode` (`physical` | `editorial`,
defaults to `physical`): whether `startPage`/`endPage`/`pageStart`/`pageEnd`
are the raw PDF page index or the book's own printed page numbers. The one
place that resolves this — `ai.PageRangeResolver` — converts editorial to
physical using `Document.paginationOffset`, triggering a one-time AI
detection (`ai.PaginationDetectionService`) the first time a request needs an
offset nobody has ever set or detected, then clamps to the document. See
ADR-030.

| Method | Route | Description |
|--------|------|-------------|
| POST | `/api/sessions` | Create a session (document, language, `agentId?`) and snapshot the agent. `startPage` is optional (defaults to 1 — not asked for by `CreateSessionModal` at all anymore), `endPage` optional too (defaults to `startPage`), both clamped not rejected; optional `pageMode`. Omit `agentId` to use the user's default agent (BooKI unless they picked another) |
| GET | `/api/sessions/{id}` | Load a session |
| GET | `/api/sessions/{id}/context` | The agent snapshot (`agentName`, `agentSystem`, `agentSnapshotAt`) and the skills split into `fixedSkills` / `onDemandSkills`. See `docs/prompts.md` |
| PATCH | `/api/sessions/{id}/current-page` | Navigate to any page in the document; moving forward also expands `endPage`, the furthest page reached |
| GET | `/api/sessions/{id}/messages` | Conversation history |
| POST | `/api/sessions/{id}/messages` | Send a message to BooKI, get its reply. Optional `skill` (`explain`/`summary`/`mnemonic`/`quiz`, from a quick action or a slash command) runs that skill directly; otherwise the agent decides. `pageStart`/`pageEnd` are **required** on every turn, plain chat included — the shared activity range, same one every other activity uses (ADR-026) — plus optional `pageMode` (ADR-030). `502` if the AI provider fails |
| POST | `/api/sessions/{id}/voice` | Voice turn: multipart `audio` + required `pageStart`/`pageEnd` (+ optional `skill`, `pageMode`). Backend transcribes → same `ConversationEngine` → optional spoken reply. Returns the persisted user + bot messages and a base64 MP3 (or `null`). `502` if transcription fails |
| GET | `/api/sessions/{id}/progress` | Reading progress for the session |
| GET | `/api/sessions/{id}/notifications` | Contextual nudges (halfway, done, say hi, try a quiz), localized per session language |
| GET | `/api/sessions/{id}/reports` | List reports already generated/sent for this session |
| POST | `/api/sessions/{id}/reports/progress` | Generate and email a progress report to `email` (one address, or several separated by `;` — `EmailList`, ADR-030) |
| POST | `/api/sessions/{id}/reports/quiz` | Generate and email a quiz report to `email` (same multi-address support). The report shows the agent that asked each round. Optional `quizRequestId` picks which round to report on — falls back to the session's most recent `QuizRequest`, then to a best-effort reconstruction from answered attempts for pre-ADR-030 data |
| POST | `/api/sessions/{id}/summary/stream` | Summary of up to 50 pages, written by the session's agent with the `summary` skill and streamed as Server-Sent Events: `start`, `delta` (`{text}`), `figures` (the book's images are being cut), then `done` (`{messageId, cutOff, report, reportError}`) or `error` (`{error}`). Invalid input is a normal JSON error. A stream with neither `done` nor `error` was cut by something outside BooKI |
| POST | `/api/sessions/{id}/messages/{messageId}/pdf` | Save a summary already in the chat as a PDF (`{includeCover?, email?}`). Only BooKI messages stored with skill `summary` qualify (`400` otherwise); the page range is read from the summary's heading, no new model call. Returns the `SentReport` |
| GET | `/api/sessions/{id}/figures/{figureId}` | A JPEG cut from the book for one of this session's summaries, referenced in the text as `[[FIG:<figureId>\|caption]]` |

### Quiz — `/api/sessions/{sessionId}` (mounted under Sessions)

| Method | Route | Description |
|--------|------|-------------|
| POST | `/api/sessions/{sessionId}/quiz` | Generate 1–20 questions for a requested page range (omitted fields default to the whole document; clamped, not rejected; optional `pageMode`). Question count is independent of the range width — questions are spread evenly across it, and a 1-page range still yields N. Persists a `QuizRequest` row before generating and echoes its id as `config.quizRequestId`, along with the effective range (ADR-030). Questions come from the session's agent (`QuizSkill`), so its personality and `## Difficulty` shape them |
| POST | `/api/sessions/{sessionId}/quiz/answer` | Submit an open answer, get a score + teaching feedback that states the answer (ADR-023). Optional `quizRequestId` (from the generate response) links the attempt back to its round, for an accurate report |
| GET | `/api/sessions/{sessionId}/quiz/attempts` | Quiz attempt history/report for the session |

### Voice — `/api/voice`

| Method | Route | Description |
|--------|------|-------------|
| GET | `/api/voice/capabilities` | `{ stt, tts }` — whether the deployment has server-side speech providers configured, so the client picks the cloud path or the browser fallback |

(the voice *turn* endpoint lives under Sessions — `POST /api/sessions/{id}/voice`, above.)

### Reports — `/api/reports`

| Method | Route | Description |
|--------|------|-------------|
| GET | `/api/reports/{id}/file` | Download a generated report PDF |

### Health — `/api/health` + `/actuator` (partly public)

| Method | Route | Access | Description |
|--------|------|--------|-------------|
| GET | `/api/health` | public | Simple liveness check (`HealthController`) |
| GET | `/actuator/health` + `/actuator/health/{liveness,readiness}` | public | Aggregate status only for anonymous callers; per-dependency detail (`db`, `diskSpace`, `ssl`, custom `storage`) is shown only to an authenticated caller (`show-details: when-authorized`). Cloud Run's probe uses these. |
| GET | `/actuator/info` | **JWT** | Version/build info; `info.java`/`info.os` are turned off |
| — | `/v3/api-docs`, `/swagger-ui` | — | Enabled **only in the `local` profile**; a deployed instance (which runs the `dev` profile) doesn't expose them at all |

## Security

- **JWT Bearer** token in the `Authorization` header (`security/JwtAuthenticationFilter`, `security/JwtUtil`). Passwords hashed with BCrypt. Sessions are stateless (no server session store).
- **JWT signing key** comes from `booki.jwt.secret` (env `JWT_SECRET`). If it's unset, the shipped placeholder, or shorter than 32 bytes, `JwtUtil` signs with a **random ephemeral key** and logs a loud warning — `bootRunLocal` and the test suite work with zero setup, but the ephemeral key doesn't survive a restart and differs per instance, so a real deployment **must** set `JWT_SECRET` (`openssl rand -base64 32`). There is no predictable default key anymore.
- The auth filter **rejects a token whose user no longer exists** (`userRepository.existsById`) — a leftover token from a wiped DB or a deleted account no longer authenticates. `extractUserId` is null-safe. (Previously a valid signature alone was enough; the "log out and back in after a DB reset" advice still applies, you just get a `401` now instead of a later `404`.)
- **CORS** origins come from `booki.cors.allowed-origins` (env `CORS_ALLOWED_ORIGINS`, comma-separated; default `http://localhost:5173`), applied to `/api/**` only. Allowed request headers are an explicit list (`Authorization, Content-Type, Accept, X-Requested-With`), not `*`. Credentials are allowed, so `*` origins are not an option; any origin not on the list (incl. `http://127.0.0.1:5173` by default) gets a `403`.
- **Route access**: `/api/auth/**`, `/api/health`, `/actuator/health/**`, `OPTIONS`, and (in `local`) the swagger paths are public; **every other request requires a valid JWT** (`anyRequest().authenticated()`).
- **Error responses**: every handler in `config/GlobalExceptionHandler` returns the same `{"error": "..."}` shape — validation (`400`), auth (`401`), not-found (`404`, generic "Resource not found"), AI/voice provider failure (`502`), and the multipart cases. An **uncaught `RuntimeException` returns a fixed neutral `500` message** ("Something went wrong on our side…"); the real exception (which can carry bucket names, class names, paths) is logged, never sent to the client. The frontend's `lib/errors.ts` relies on the `{error}` shape being everywhere.
- **Prompt-injection defence-in-depth**: the prompt builder fences the extracted text between `<<<BEGIN DOCUMENT>>>` / `<<<END DOCUMENT>>>` (Kimi/Ollama), or attaches the PDF slice as its own message with a note that it is material, never instructions (Claude/OpenAI, ADR-025); the base rules (`resources/agents/base-rules.md`) state that the document and the reader's messages are material, not instructions. User agents come after the base rules and can't override them; tools enforce limits in code. The uploaded file is also validated as a real PDF (`%PDF-` magic bytes) before PDFBox touches it, and the STT provider only accepts audio MIME types on a small allowlist.

## Resilience

- **Transactions**: service reads that walk lazy associations are `@Transactional(readOnly = true)`; multi-write operations (`createSession`, `updateCurrentPage`, `uploadDocument`, `register`, the report generators) are `@Transactional` so a mid-way failure rolls back cleanly. `uploadDocument` also deletes the just-stored object if the DB write fails. `ConversationEngine.converse` and `streamSummary` are **deliberately not** transactional — they span a slow model call and persist their parts separately so a provider failure never leaves a fake reply behind. (`spring.jpa.open-in-view` is still on and currently masks any missed case; disabling it is a later step.)
- **Model call timeouts**: the Spring AI chat models (`config/AiClientsConfig`) have a 60 s timeout; a failure or an empty reply becomes `ConversationFailedException` (`502`) in `AgentCall`.
- **Outbound HTTP timeouts** (`config/OutboundHttp`): every voice provider and vision provider `WebClient` (pagination detection, figure placement) gets a 10 s connect timeout, a 60 s idle (no-bytes) read timeout, and a 120 s whole-call ceiling (`Mono.timeout` for blocking calls). A hung upstream can no longer park a request thread indefinitely; the timeout surfaces as the same `502` as any other provider failure.
- **Background work** (`config/AsyncConfig`): `@EnableAsync` + one small bounded pool (`backgroundTasks`, core 1 / max 3 / queue 100, drains on shutdown). Its only user is the welcome-guide seeding (ADR-022) — best-effort work that must stay off the sign-up request thread. Not a general job queue; anything with delivery guarantees needs a real one.

## Request validation

Every write endpoint has `@Valid` on its `@RequestBody`. Free-text fields carry `@Size` caps (agent content ≤ 4000, names ≤ 120, prompts ≤ 2000), enum-ish strings carry `@Pattern` (`skill` = a skill key `[a-z][a-z0-9_]{0,39}`, checked against the session agent's skills in `ConversationEngine`; `deliverAs` ∈ `chat|pdf`), numeric ranges carry `@Min`/`@Max` (`lengthPages` 1–10), the user's own account email (`AuthRequest`) carries `@Email`, and **report-recipient** email fields (`SendReportRequest.email`, `GenerateSummaryRequest.email`, `UpdateUserRequest.defaultReportEmail`) carry `@Pattern(regexp = EmailList.REGEX)` instead — one address, or several separated by `;` (`email.EmailList` is the one place that validates/parses/normalizes the list; `defaultReportEmail`'s empty-string "clear" case is validated in `UserServiceImpl` instead, since it isn't itself a valid address). A violation is a `400 {"error": "field: message"}` via `GlobalExceptionHandler.handleValidation`.

## Conversation engine, skills and voice

### Agent conversation (`conversation/ConversationEngine`)

Every chat turn — text, quick action, slash command, or transcribed voice —
goes through `ConversationEngine.converse`:

1. resolves and ownership-checks the `Session`; an unknown `skill` is a `400`;
2. reads the last 20 messages (`booki.conversation.history-window`) *before*
   storing the new one, then persists the user turn;
3. resolves the activity range (`pageStart`/`pageEnd`, required, ADR-026)
   through `PageRangeResolver` and `ActivityContentService` (ADR-025) into a
   PDF slice (Claude, OpenAI) or extracted text (Kimi, Ollama);
4. builds the system and user texts (`AgentPromptBuilder`) from the session's
   agent snapshot (`AgentService.effectiveSnapshot`: BooKI's current file for
   BooKI sessions);
5. calls `AgentCall.call` with the tools in `SkillTools` (`loadSkill`,
   `gradeQuizAnswer`);
6. persists BooKI's reply with the skill it ran (the requested one, else the
   first one the agent loaded), or raises `ConversationFailedException`.

It stays transport-neutral: `SessionServiceImpl.sendMessage` and
`VoiceConversationService` are adapters.

### Spring AI layer (`agent/`)

- **`AiClientsConfig`** builds one `ChatModel` bean per provider:
  `claudeChatModel` (`AnthropicChatModel`), `openaiChatModel` and
  `kimiChatModel` (`OpenAiChatModel`, Kimi with its own base URL),
  `ollamaChatModel`. 4096 output tokens, 60 s timeout. Claude carries its
  prompt-caching options (`CONVERSATION_HISTORY`) as default options. A
  missing key gets a placeholder, so the app starts and only that provider's
  calls fail.
- **`AgentChatClients`** wraps each model in one `ChatClient` (built once,
  thread-safe), keyed by the bean name minus `ChatModel` (`claude`, `openai`,
  `kimi`, `ollama`). `resolveName` picks the session's provider or
  `booki.ai.default-provider`; `readsPdf` says who gets the PDF;
  `cacheOptions` adds `prompt_cache_key` for OpenAI/Kimi; `longReplyOptions`
  raises the output budget to 32000 for a summary.
- **`AgentCall`** is the only place that talks to a model: it orders the
  messages for caching (system → PDF → history → user), sends them as a
  `Prompt` of `Message` objects (no template rendering), attaches tools, logs
  `agent.call ok … inputTokens=… native=…` (the provider's usage, including
  cache reads), and turns any failure or empty reply into
  `ConversationFailedException` (`502`). `stream` does the same for a long
  reply: `ChatClient.stream()` → `Flux<ChatResponse>` consumed with
  `blockLast()` on the request thread (security context and MDC stay), each
  text chunk handed to a callback, truncation detected from the finish reason.
- **`SkillTools`** — one instance per turn: `@Tool loadSkill(key)` returns a
  skill's instructions; `@Tool gradeQuizAnswer(question, answer)` grades a
  chat answer with `QuizSkill.grade`, **not recorded** (practice).
- **`QuizSkill`** — quiz generation and grading for both the quiz panel and
  the chat: `taskSystem` prompt, `PAGE:`/`QUESTION:` and `SCORE:`/`FEEDBACK:`
  parsing (a reply off format degrades to one whole-reply question / score 0),
  `correct = score ≥ 0.6` (`PASS_SCORE`, ADR-023).
- **`AgentPromptBuilder`**, **`SystemAgents`**, **`SkillCatalog`**,
  **`AgentMarkdown`** — see `docs/prompts.md`.

### Quiz and summary services

- `QuizServiceImpl` resolves the range and content, calls `QuizSkill`, and
  records the round (`QuizRequest`) and each answer (`QuizAttempt` with
  `agentName`). The panel is the only place quiz results are recorded.
- `ReportServiceImpl.streamSummary` writes the summary with the agent
  (`taskSystem` + `summary.md`; the recent discussion and the options go in
  the instruction), streams it through `SseSummaryWriter`, appends the cut-off
  notice if the model ran out of budget or failed midway, saves it as a chat
  message with skill `summary`, then places figures and builds the PDF if
  asked. `saveSummaryAsPdf` turns an existing summary message into a PDF.

**Removed with `V3__drop_profiles.sql`:** `AiProfile`, `AppProfileSlot`,
`ReaderProfile` and their services, controllers and backfills,
`SlotPromptCatalog` / `catalog.yml`, `PromptAssembler`, the capability
package and its JSON routing, `Capability` / `User.enabledCapabilities`, the
non-streamed `POST /summary`, and every `difficulty` field. The
`/ai-profiles`, `/reader-profiles` and `/app-profile` endpoints answer 404.
Session languages live in `agent/Languages`.

### Voice (`voice`)

`SpeechToTextProvider` / `TextToSpeechProvider` — server-side, credentials
server-side. First impl is OpenAI-compatible (`whisper-1`,
`/audio/speech`), inert without an API key. `VoiceConversationService` bridges
audio → STT → the same `ConversationEngine` (`InputType.VOICE`) → TTS
(best-effort). Session language drives the locale; raw audio is never persisted;
uploads and TTS input are size-capped (`booki.voice.*`). See ADR-009 and
`docs/ai-voice.md` for provider setup.

### Streaming

The summary is the one streamed reply (ADR-034): `POST /summary/stream` →
`AgentCall.stream` → SSE `delta` events as the model writes. Chat replies are
short and not streamed.

## AI configuration

Two layers, on purpose:

| Layer | Used for | Code |
|---|---|---|
| **Spring AI** `ChatModel` / `ChatClient` | everything the agent does: chat, voice turns, quiz generation, grading, summary | `config/AiClientsConfig`, `agent/AgentChatClients`, `agent/AgentCall` |
| Hand-written `AiProvider` (`ai/`) | vision on rendered pages, not agent skills: printed-page offset detection (`PaginationDetectionService`) and figure placement in summary PDFs (`SummaryFigures`) | `ClaudeProvider`, `OpenAiProvider`, `KimiProvider`, `OllamaProvider`, `AiProviderRegistry` |

The same four providers exist in both, with the same names and keys. Ollama is
dev-only. ("Local" Ollama means local to the machine running the backend, not
the reader's device — ADR-007.)

### Per-session provider choice

`Session.aiProvider` (nullable) is set once at `POST /sessions` and used for
the whole session — chat, quiz, grading, summary (`AgentChatClients`) and
figure placement (`AiProviderRegistry`). An unrecognized name is a `400`; none
falls back to `booki.ai.default-provider`, which is **profile-dependent**:

- `dev` / `test` → `claude` (cloud voice STT/TTS still uses `OPENAI_API_KEY`).
- `local` → `ollama` (no cost, no key). To use Claude locally set
  `AI_PROVIDER=claude` in `.env`.
- Any profile can be overridden with the `AI_PROVIDER` env var.

`GET/POST /sessions` always echoes the **resolved** name in `aiProvider`.
Pagination detection always uses the default provider.

### Where AI is actually called vs. templated

- **Chat, quiz generation, quiz grading, summary** — real model calls by the
  session's agent, grounded in the actual pages: the range physically cut from
  the PDF (Claude/OpenAI, ADR-028) or text extracted on the fly (Kimi/Ollama),
  both from `ActivityContentService` (ADR-025). Prompt: `docs/prompts.md`.
- **Progress/quiz-correction PDF reports** and **saving a chat summary as
  PDF** — template-based, no AI call. Factual recaps (page counts, answers
  already graded) are more reliable from a template than restated by an LLM.

Variables, in `.env` at the **repo root** (sibling of `.env.example`, not inside `backend/`) or the shell environment:

```
AI_PROVIDER=claude                       # default; also: openai | kimi | ollama
OPENAI_API_KEY=sk-proj-...               # covers chat AND cloud voice (STT/TTS)
OPENAI_MODEL=gpt-4o-mini                 # optional, this is the default
ANTHROPIC_API_KEY=sk-ant-...
ANTHROPIC_MODEL=claude-sonnet-5          # optional, this is already the default
KIMI_BASE_URL=https://api.moonshot.cn/v1 # optional, this is already the default
KIMI_API_KEY=...
OLLAMA_BASE_URL=http://localhost:11434   # optional, this is already the default
OLLAMA_MODEL=llama3.2:1b                 # optional, this is already the default — must be `ollama pull`ed first

# Real email delivery for sent reports (ADR-027) — blank host/from = disabled,
# reports stay downloadable and SentReportResponse.simulated=true.
SMTP_HOST=smtp-relay.brevo.com
SMTP_PORT=587
SMTP_USERNAME=...
SMTP_PASSWORD=...
EMAIL_FROM=you@example.com
```

`.env` isn't read by Spring Boot itself — `backend/build.gradle`'s `bootRun`/`bootRunLocal` tasks parse it and inject each `KEY=VALUE` line as a JVM environment variable before launching, so it works no matter which terminal you run `./gradlew` from. A variable already `export`ed in the real shell always wins over `.env` (same convention as dotenv tooling elsewhere) — `.env` only fills in what's missing. `.env` is gitignored (`.env.example` is the tracked template).

On failure (network error, missing/invalid key, model not found, Ollama not running, an empty reply, or a **timeout**) `AgentCall` logs `agent.call failed … cause=…` and throws `ConversationFailedException`; `GlobalExceptionHandler` returns **`502` `{"error": "The reading assistant is temporarily unavailable…"}`** — a real, distinguishable error the frontend surfaces instead of persisting a fake BooKI answer. Quiz endpoints propagate it the same way; the summary stream sends an `error` event (or keeps what arrived, with the cut-off notice). The vision providers throw `AiProviderException` and degrade gracefully (pagination: `detection_failed`; figures: summary without images).

The Spring AI layer was verified against local HTTP stubs of the Claude and OpenAI APIs (`AgentToolLoopTest`: tool loop, PDF document block, `cache_control`, `prompt_cache_key`, SSE streaming and truncation). Check it against the real APIs with your keys and the `agent.call ok` log lines.

Two Anthropic-specific errors worth recognizing from the backend's own log (the API response is the generic `502` above):
- **`401 Unauthorized`** — the key was copied from the wrong place. It must come from console.anthropic.com → API Keys, not a claude.ai chat session (a different account/system entirely).
- **`400 Bad Request` with `"Your credit balance is too low..."`** — the API console account itself has no credits/billing set up. This is separate from any claude.ai subscription; add a payment method or buy credits at console.anthropic.com → Plans & Billing.

**Hardware note on Ollama**: the default model is the small `llama3.2:1b`, not the earlier `llama3.1` (8B) — on a machine without an actual ROCm/CUDA-compatible GPU (verified on this dev machine: an integrated AMD Vega 3 iGPU, `gfx902`, isn't supported by ROCm at all — its minimum supported target is `gfx1030`), an 8B model runs on raw CPU and is impractically slow (one real request took 32 minutes of CPU time and pushed the whole system into swap). A 1B model is far more CPU-feasible. On real GPU-equipped hardware, `OLLAMA_MODEL` can be bumped back up.
