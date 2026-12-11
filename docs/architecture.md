# BooKI Architecture

## Repository

Multi-project monorepo:

```
booki/
├── backend/          # Spring Boot 4 + Java 21 + Gradle
├── frontend/         # React + TypeScript + Vite + PWA
├── docs/             # Technical and product memory + the visual guide (booki-guide.html/pdf)
├── scripts/          # build-guide.mjs (renders + syncs the guide PDF), deploy secrets
├── docker-compose.yml
├── .env.example
└── README.md
```

## Stack

| Layer | Technology |
|------|------------|
| Backend | Spring Boot 4.1, Spring Security, JWT Bearer, JPA, Flyway, WebClient (with shared connect/read timeouts on every outbound provider call) |
| Database | PostgreSQL (dev / deployed), H2 in PostgreSQL mode (tests / no-Docker local) |
| PDFs | Apache PDFBox for page count at import + on-the-fly plain-text fallback; the file itself is uploaded to a document-capable provider (Claude/OpenAI) and read directly (ADR-025). Files stored via the `StorageAdapter` seam (local disk today) |
| Frontend | React 18, TypeScript, Tailwind CSS, Vite, PWA, react-pdf |
| AI | `AiProvider` interface with 4 always-registered providers (`claude`, `openai`, `kimi`, `ollama`), chosen per session; Claude/OpenAI can read an uploaded PDF directly, Kimi/Ollama fall back to plain text (ADR-025) |
| Email | `spring-boot-starter-mail` (`ReportEmailSender`) for sent reports — degrades to "simulated" if unconfigured (ADR-027) |
| Voice | Server-side `SpeechToTextProvider` / `TextToSpeechProvider` (OpenAI-compatible impl); browser `SpeechRecognition` only as a fallback |

## Core interaction architecture

The reading **Session** is the context. Every way of talking to BooKI —
typing, a quick-action button, or speaking — converges on one
**`ConversationEngine`**, which runs the session's **agent** (a teacher written
in Markdown, snapshotted when the session starts) with its **skills** on an
**AI provider**. *Agentic rework in progress — ADR-035, branch `BookiAgentic`:
the diagram and bullets below show the target; the Spring code still uses the
slot-based prompt until the backend step lands.*

Sessions are open-ended: `startPage` is just where the session opens (not a
locked range — `CreateSessionModal` doesn't even ask for it), `endPage` is a
pure reading-progress marker (grows to the furthest page reached), and
`currentPage` may move anywhere in the PDF. Every turn — plain chat included —
runs on one reader-controlled **activity page range** (client-side, shared
across chat/quiz/summary, defaults to "pages read so far", editable, no
per-message override; ADR-024/ADR-026), which can be expressed in either
*physical* (raw PDF page) or *editorial* (the book's own printed page number,
converted via the document's detected-or-manual offset) terms — see ADR-030.

```
  TEXT ─────────────┐
  QUICK ACTION / ───┤
  SLASH COMMAND ────┼──▶  ConversationEngine
  VOICE ─▶ STT ─────┘         │
                              ├─ Agent snapshot  (base rules + agent .md + fixed skills
                              │                   + skill index + active page range — docs/prompts.md)
                              ├─ Skills          (explain · summary · mnemonic as instructions;
                              │                   quiz as @Tool code) — the agent picks
                              ├─ Memory          (session messages, conversation id = session id)
                              ├─ ChatClient      (Spring AI — claude / openai / kimi / ollama)
                              │
                              └─▶ reply ──▶ persisted Message ──▶ (optional TTS)
```

- **Transport-neutral.** `ConversationEngine` takes a `ConversationRequest` and
  returns a `ConversationResult`; it has no idea whether the caller was REST, a
  future SSE stream, or a WebSocket. `SessionController` and `VoiceController`
  are thin adapters.
- **One `Message` model** for text and voice (`InputType.TEXT` / `VOICE`), one
  history window, one persistence path.
- **Skills are conversational, not separate systems.** The agent picks one
  through Spring AI tool calling, or a quick action / slash command names one
  explicitly (`skill`). The quiz skill is deterministic code (`@Tool`); the model
  decides *when*, the code decides *whether* and *how* it's scored.
- **Small, cacheable prompt.** Stable parts first (tools, base rules, agent,
  fixed skills), variable parts last, so providers' prompt caching applies.
- **Voice is cloud and provider-agnostic.** The browser only captures and plays
  audio; STT/TTS run on the backend with server-side credentials. Session
  language drives the locale.
- **Streaming-ready, not streaming.** The provider and engine interfaces have
  opt-in streaming companions (`StreamingAiProvider`,
  `ConversationEngine.converseStreaming`) so an SSE path can be added later
  without touching what ships today.

See `docs/decisions.md` (ADR-035 agents and skills, ADR-009 voice, ADR-010 streaming)
and `docs/ai-voice.md` for the detail.

## Backend layers

- `controller` → REST controllers (incl. `VoiceController`)
- `service` → service interfaces
- `service/impl` → implementations; today the prompt assembly lives in `prompt/PromptAssembler`, to be replaced by the agent conversation built on Spring AI (`docs/prompts.md`). On sign-up `AuthServiceImpl` publishes `service/event/UserRegisteredEvent` which `WelcomeDocumentProvisioner` handles after commit to seed the bundled guide (ADR-022).
- `src/main/resources/prompts/catalog.yml` → today's versioned core and slot defaults (`SlotPromptCatalog`); planned: `resources/agents/booki.md` (system agent), `resources/agents/template.md`, `resources/skills/*.md`
- `conversation` → `ConversationEngine`, `ConversationRequest/Result/Stream`
- `conversation/capability` → today's `ConversationCapability` + registry; planned: skills as Spring AI tools + `loadSkill`
- `voice` → `SpeechToTextProvider` / `TextToSpeechProvider`, their OpenAI impls, `VoiceConversationService`
- `domain` → JPA entities
- `repository` → Spring Data JPA
- `security` → JWT util + filter (the filter also checks the token's user still exists)
- `ai` → `AiProvider` + `AiProviderRegistry` + `StreamingAiProvider`
- `dto` → request/response (write DTOs carry Bean Validation constraints; see `docs/backend.md` "Request validation")
- `config` → Spring Security config, the global exception handler (sanitizes uncaught errors), `OutboundHttp` (provider timeouts), `AsyncConfig` (one small background pool — welcome-guide seeding), actuator/OpenAPI config
- `util` → cross-cutting helpers (e.g. `SecurityUtil` for the current user id)

## Frontend layers

- `src/pages` → screens (Login, Home eager; Session, Agents, Profile `React.lazy` — Session pulls in react-pdf/pdf.js, kept out of the initial bundle)
- `src/components` → reusable components (Layout, PdfViewer, ChatPanel, VoiceButton, QuizPanel, …) — see `docs/frontend.md`
- `src/api` → backend calls, one file per resource (incl. `voice.ts`)
- `src/hooks` → custom hooks on `src/api` (`useChat` with `send` + `sendVoice`, `useSession`, `useQuiz`, `useVoiceRecorder` for cloud capture, `useVoice` for the browser fallback, …)
- `src/types` → TypeScript types
- `src/context` → React context (AuthContext)
