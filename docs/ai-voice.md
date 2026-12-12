# AI and voice in BooKI

> **Agentic (ADR-035, branch `BookiAgentic`).** A session runs one agent that
> picks skills, on Spring AI `ChatClient`s, with a prompt ordered for prompt
> caching. The prompt design is in `docs/prompts.md`; the classes are in
> `docs/backend.md`. Voice uses the same pipeline as text.

## Conversation architecture

Text, quick-action buttons, slash commands and voice all converge on one
**`ConversationEngine.converse`** (`com.booki.conversation`):

1. resolve + ownership-check the `Session`;
2. read the recent history (most recent 20 messages, chronological —
   `booki.conversation.history-window`) *before* storing the new turn;
3. persist the user turn (`Message`, `InputType.TEXT` or `VOICE`, with the
   requested `skill`);
4. resolve the activity range (`pageStart`/`pageEnd`, required on every turn,
   ADR-026) into a PDF slice (Claude, OpenAI) or extracted text (Kimi,
   Ollama) — `ActivityContentService`, ADR-025/028;
5. build the prompt from the session's agent snapshot (`AgentPromptBuilder`)
   and call the model through `AgentCall`, with the `loadSkill` and
   `gradeQuizAnswer` tools;
6. persist BooKI's reply with the skill it used, or raise a controlled error.

The engine knows nothing about transport. The transports are
`POST /api/sessions/{id}/messages` (text) and `POST /api/sessions/{id}/voice`
(audio).

### The prompt

Voice runs through the exact same prompt as text: base rules → the session's
agent → fixed skills → index of the other skills → session language and
document → (text providers) the fenced pages; then, for PDF providers, the PDF
as the first user message; then the history; then the reader's turn ending with
"(Reply in <language>.)". See `docs/prompts.md` → "How the prompt is built".

## AI providers

Four providers through **Spring AI 2.1** model libraries (no starters, no
auto-configuration — `config/AiClientsConfig` builds the beans by hand):

- `claude` — `AnthropicChatModel`, prompt caching with cache breakpoints
  (`CONVERSATION_HISTORY`);
- `openai` — `OpenAiChatModel`, automatic caching helped by a per-session
  `prompt_cache_key`;
- `kimi` — `OpenAiChatModel` with Moonshot's base URL, same cache key;
- `ollama` — `OllamaChatModel`, dev only, no caching.

One `ChatClient` per provider, built once (`AgentChatClients`). Each `Session`
picks one at `POST /sessions` (`Session.aiProvider`); `null` falls back to
`booki.ai.default-provider` — `claude` on `dev`/`test`, `ollama` on `local`
(`AI_PROVIDER` overrides either; set `AI_PROVIDER=claude` to test locally with
Claude). Cloud voice still uses `OPENAI_API_KEY`, whichever provider is the
default.

- **Provider failures are real errors.** A network failure, upstream 4xx/5xx,
  an empty reply or a timeout (60 s) is logged as `agent.call failed … cause=…`
  and becomes `ConversationFailedException` → **HTTP 502** `{"error": "..."}`.
  Failure text is never persisted as a BooKI answer.
- **Cache check.** Every call logs `agent.call ok what=… provider=… agent=…
  durationMs=… inputTokens=… native=…`; `native` is the provider's usage, where
  `cache_read_input_tokens` (Claude) or `cached_tokens` (OpenAI/Kimi) should
  grow from the second turn.
- The hand-written `AiProvider` classes (`ai/`) remain only for **vision** on
  rendered pages: printed-page offset detection and figure placement in summary
  PDFs. Their `WebClient`s share `config/OutboundHttp` timeouts (10 s connect,
  60 s idle read, 120 s whole call).

| Provider | Env vars | Default model |
|----------|----------|---------------|
| `claude` *(default)* | `ANTHROPIC_API_KEY`, `ANTHROPIC_MODEL` | `claude-sonnet-5` |
| `openai` | `OPENAI_API_KEY`, `OPENAI_MODEL` | `gpt-4o-mini` |
| `kimi`   | `KIMI_API_KEY`, `KIMI_MODEL`, `KIMI_BASE_URL` | `kimi-k2` |
| `ollama` | `OLLAMA_BASE_URL`, `OLLAMA_MODEL` (no key) | `llama3.2:1b` |

## Skills (ADR-035 — replaces the capabilities of ADR-008)

Explain, summary, mnemonic and quiz are **skills** the agent uses inside the
conversation; the quiz and summary panels use the same skills.

- **The agent picks** through Spring AI **tool calling** (one contract across
  providers). This replaced the `{"capability":"<name>"}` JSON directive and
  `CapabilityRegistry`.
- **Fixed vs on-demand.** Skills in the agent's `fixed-skills` are in the
  system prompt; the others appear as an index and are loaded with the
  `loadSkill` tool when needed.
- **Quick actions and slash commands** (`/explicar`, `/resumen`,
  `/mnemotecnia`, `/quiz`) send `skill` on `POST /messages` or `/voice`; the
  backend adds that skill's instructions to the turn.
- **Quiz, one way.** `QuizSkill` generates and grades for both the panel and
  the chat; `correct = score ≥ 0.6` is decided in code. Panel answers are
  recorded (`QuizAttempt`, reports); chat answers are graded with the
  `gradeQuizAnswer` tool as **practice and not recorded**.
- **Summary, one way.** The panel streams it, `/resumen` writes it in the chat;
  both use `summary.md`, and any summary in the chat can be saved as a PDF.

## Voice (ADR-009 — supersedes the Web Speech API decision, ADR-002)

Voice is a **cloud, provider-agnostic** capability that shares the pipeline with
text: the transcript goes through the exact same `ConversationEngine.converse`
call, with `InputType.VOICE`.

```
🎤 getUserMedia + MediaRecorder ──audio──▶ POST /api/sessions/{id}/voice
        │
   SpeechToTextProvider.transcribe(bytes, mime, session.language)
        │ transcript
   ConversationEngine.converse(…, InputType.VOICE)
        │ reply text (persisted)
   TextToSpeechProvider.synthesize(reply, session.language)   ← best-effort
        │
   { userMessage, botMessage, audioBase64, audioContentType }
        │
   browser: refresh chat + play the reply
```

- Backend interfaces `SpeechToTextProvider` / `TextToSpeechProvider`
  (`com.booki.voice`), credentials **server-side only**. First implementation is
  OpenAI-compatible; both report `isConfigured()`.
- `GET /api/voice/capabilities` → `{stt, tts}` — the frontend calls this on load
  and picks the cloud path or the browser fallback up front.
- **STT failure fails the turn** (`VoiceTranscriptionException` → 502). **TTS
  failure is best-effort** — the text reply is already persisted and returned;
  the client shows text (or, on Chromium, browser `speechSynthesis`).
  `OpenAiTextToSpeechProvider`'s `WebClient` raises its `maxInMemorySize` to 5 MB
  for this reason: Spring's default (256 KB) is smaller than a typical mp3 reply,
  so without it every TTS call fails with `DataBufferLimitException` even though
  OpenAI returned `200 OK` — a silent "text-only" fallback that looks like a
  broken feature rather than a config gap.
- **Session language drives STT/TTS.** No hardcoded `es-ES` anywhere.
- **Raw audio is never persisted** — it lives only for the request. Upload capped
  at `booki.voice.max-audio-bytes` (10 MB); TTS input capped at
  `tts-max-input-chars` (1200). The STT provider only accepts audio MIME types on
  a small allowlist (`audio/webm|ogg|mp4|mpeg|mp3|wav`), rejecting anything else
  before the upstream call.
- The frontend captures audio with `getUserMedia` + `MediaRecorder` (universal
  browser support). `SpeechRecognition` (`useVoice`) is kept **only** as a
  fallback for browsers without `MediaRecorder` or deployments with no STT
  provider; it follows the session language and still posts through
  `POST /messages` with `InputType.VOICE`.
- Not streamed: a voice turn is STT + conversation + TTS, all synchronous,
  and the reply audio is base64 in the JSON body. Fine for "press, speak, hear
  the answer". See "Streaming" below.

## Browser support

BooKI targets Android / Windows / Linux through responsive web / PWA. What works
where, as of Phases 1–5:

| Feature | Chrome / Edge | Firefox | Safari | Notes |
|---|---|---|---|---|
| Everything text (chat, quick actions, quiz, progress, reports) | ✅ | ✅ | ✅ | plain REST, no special APIs |
| **Voice — cloud path** (record audio → backend transcribes → spoken reply) | ✅ | ✅ | ✅ | uses `getUserMedia` + `MediaRecorder`, supported everywhere modern; needs an STT provider configured on the backend (see setup below) |
| **Voice — browser fallback** (`SpeechRecognition`) | ✅ | ❌ | ⚠️ patchy | **plan B only** — used just when the browser has no `MediaRecorder` or the backend has no STT provider. Not the architecture. |

So: the app is fully usable on every modern browser. The only Chromium-only
piece is the *fallback* recognizer, and it is never the primary path. This is the
whole point of ADR-009 superseding ADR-002.

## Streaming

"Streaming" = BooKI's reply appearing word-by-word as the model writes it.

- **The summary streams** (ADR-034): `POST /api/sessions/{id}/summary/stream`
  sends Server-Sent Events while the agent writes, through Spring AI's
  `ChatClient.stream()` (`AgentCall.stream`). It gets a larger output budget
  (32000 tokens) and ends with a cut-off notice if the model still runs out.
- **Chat replies and voice turns do not stream** — they're short, and a voice
  turn is STT + conversation + TTS, synchronous, with the reply audio as base64
  in the JSON body. Streaming chat would be another SSE endpoint on top of
  `AgentCall.stream`, no re-architecture. The `Streaming{TextToSpeech,
  SpeechToText}Provider` interfaces are still unused preparation (ADR-010).

## Voice provider setup

The `*_MODEL` / `*_VOICE` values are **plain identifiers from the provider's
docs**, not secrets — you pass them as-is. The only thing you must obtain is an
API key with billing enabled. With just the key, the defaults below work
out of the box.

### OpenAI (default implementation)

1. [platform.openai.com](https://platform.openai.com) → **Settings → Billing** →
   add credit (audio calls need billing; without it you get
   `insufficient_quota`).
2. **API keys → Create new secret key** → `sk-proj-…`.
3. `.env`: `OPENAI_API_KEY=sk-proj-…` (same key serves chat and voice —
   `booki.voice.openai.api-key` already points at `${OPENAI_API_KEY}`).

| Env var | Default | Alternatives | Notes |
|---------|---------|--------------|-------|
| `VOICE_STT_MODEL` | `whisper-1` | `gpt-4o-mini-transcribe`, `gpt-4o-transcribe` | `whisper-1` is cheapest and takes the `language` param; the `gpt-4o-*` transcribe better at higher cost |
| `VOICE_TTS_MODEL` | `gpt-4o-mini-tts` | `tts-1` (fastest), `tts-1-hd` (best audio) | |
| `VOICE_TTS_VOICE` | `alloy` | `echo`, `fable`, `onyx`, `nova`, `shimmer`, `ash`, `ballad`, `coral`, `sage`, `verse` | preview at [openai.fm](https://www.openai.fm) |
| `OPENAI_BASE_URL` | `https://api.openai.com/v1` | any OpenAI-compatible endpoint | see Groq below |
| `VOICE_MAX_AUDIO_BYTES` | `10485760` | | reject oversized uploads before STT |
| `VOICE_TTS_MAX_INPUT_CHARS` | `1200` | | truncate long replies before synthesis |

Rough cost (subject to change — check OpenAI's pricing page): STT `whisper-1`
≈ $0.006/min; TTS `gpt-4o-mini-tts` ≈ $0.015/1000 chars. A typical voice turn is
under $0.01. Always confirm current model names and prices against
[platform.openai.com/docs/models](https://platform.openai.com/docs/models).

### Groq (free-tier STT, OpenAI-compatible)

`OpenAiSpeechToTextProvider` takes a configurable base URL, so it can talk to
Groq:

```
OPENAI_BASE_URL=https://api.groq.com/openai/v1
OPENAI_API_KEY=<groq key>
VOICE_STT_MODEL=whisper-large-v3
```

Groq has **no TTS** — leave the TTS side effectively disabled and BooKI replies
in text only (or the browser reads it aloud on Chromium).

### Other providers

Deepgram, Azure, Google Cloud Speech, ElevenLabs, local Whisper/Piper, etc. each
need a new bean implementing `SpeechToTextProvider` / `TextToSpeechProvider`. The
interfaces are already shaped for it (and for a future streaming method).

## Example interactions

- "BooKI, I didn't understand this part." → the agent uses `explain`
- "Ask me a question about what I just read." → `quiz`
- "Give me a hint." → ordinary chat turn
- "Summarize these pages." or `/resumen` → `summary`
- "Help me remember this." or `/mnemotecnia` → `mnemonic`
