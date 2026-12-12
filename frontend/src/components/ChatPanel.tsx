import { useEffect, useRef, useState, type ReactNode } from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { getSummaryFigure } from '../api/sessions';
import { useChat } from '../hooks/useChat';
import { useSession } from '../hooks/useSession';
import { useSummary } from '../hooks/useSummary';
import { useActivityRange } from '../context/ActivityRangeContext';
import { browserCanSpeak, speakWithBrowser, stopBrowserSpeech, useVoice } from '../hooks/useVoice';
import { useVoiceRecorder } from '../hooks/useVoiceRecorder';
import { getVoiceCapabilities, type VoiceCapabilities } from '../api/voice';
import VoiceButton from './VoiceButton';
import AudioReplyToggle from './AudioReplyToggle';
import SummaryModal from './SummaryModal';
import { useSkills } from '../hooks/useSkills';
import { downloadReportFile, saveSummaryAsPdf } from '../api/reports';
import { triggerDownload } from '../hooks/useSessionReports';
import { getErrorMessage } from '../lib/errors';
import type { Message, Skill, SkillKey, SessionLanguage } from '../types';

// Un-opinionated markdown (react-markdown emits bare <strong>/<ul>/<h1>, no
// Tailwind styling of its own) — these classes give it a look at home inside
// a chat bubble without pulling in the Typography plugin for just this.
// Tables need overflow-x-auto of their own since a chat bubble is narrow
// (max-w-[85%]) and a wide table must scroll, not stretch the bubble.
const MARKDOWN_CLASSES =
  '[&_p]:mb-2 last:[&_p]:mb-0 [&_strong]:font-bold [&_em]:italic ' +
  '[&_ul]:my-2 [&_ul]:list-disc [&_ul]:pl-5 [&_ol]:my-2 [&_ol]:list-decimal [&_ol]:pl-5 [&_li]:mb-1 ' +
  '[&_h1]:mb-2 [&_h1]:mt-1 [&_h1]:text-base [&_h1]:font-bold ' +
  '[&_h2]:mb-2 [&_h2]:mt-1 [&_h2]:text-sm [&_h2]:font-bold ' +
  '[&_h3]:mb-1 [&_h3]:mt-1 [&_h3]:text-sm [&_h3]:font-semibold ' +
  '[&_hr]:my-3 [&_hr]:border-white/10 ' +
  '[&_code]:rounded [&_code]:bg-black/20 [&_code]:px-1 [&_code]:py-0.5 [&_code]:text-xs ' +
  '[&_a]:underline [&_a]:underline-offset-2 ' +
  '[&_table]:my-2 [&_table]:w-full [&_table]:border-collapse [&_table]:text-xs ' +
  '[&_th]:border [&_th]:border-white/15 [&_th]:bg-white/5 [&_th]:px-2 [&_th]:py-1 [&_th]:text-left [&_th]:font-semibold ' +
  '[&_td]:border [&_td]:border-white/15 [&_td]:px-2 [&_td]:py-1 [&_td]:align-top';

// Quick actions and slash commands are two ways to ask for a skill: each one
// posts a natural-language message (localized to the session language) plus a
// `skill` on the SAME POST /messages endpoint, so the transcript reads
// naturally and the agent runs that skill directly.
interface QuickAction {
  hint: SkillKey;
  label: Record<SessionLanguage, string>;
  text: Record<SessionLanguage, string>;
}

const QUICK_ACTIONS: QuickAction[] = [
  {
    hint: 'quiz',
    label: { en: 'Ask me', es: 'Pregúntame', fr: 'Interroge-moi' },
    text: {
      en: 'Ask me a question about what I just read.',
      es: 'Hazme una pregunta sobre lo que acabo de leer.',
      fr: 'Pose-moi une question sur ce que je viens de lire.'
    }
  },
  {
    hint: 'explain',
    label: { en: 'Explain', es: 'Explica', fr: 'Explique' },
    text: {
      en: "I didn't understand this part — can you explain it?",
      es: 'No entendí esta parte, ¿me la puedes explicar?',
      fr: "Je n'ai pas compris ce passage, peux-tu l'expliquer ?"
    }
  },
  {
    hint: 'summary',
    label: { en: 'Summarize', es: 'Resume', fr: 'Résume' },
    text: {
      en: 'Summarize these pages for me.',
      es: 'Resúmeme estas páginas.',
      fr: 'Résume-moi ces pages.'
    }
  },
  {
    hint: 'mnemonic',
    label: { en: 'Memorize', es: 'Memoriza', fr: 'Mémorise' },
    text: {
      en: 'Help me remember the key ideas from these pages.',
      es: 'Ayúdame a recordar las ideas clave de estas páginas.',
      fr: 'Aide-moi à retenir les idées clés de ces pages.'
    }
  }
];

/**
 * `/resumen las causas` → { skill, rest: 'las causas' }. Matches the skill's own
 * command or `/<key>` (e.g. `/summary`), case-insensitively. null = plain message.
 */
function parseCommand(input: string, skills: Skill[]): { skill: Skill; rest: string } | null {
  const match = /^\/(\S+)\s*([\s\S]*)$/.exec(input.trim());
  if (!match) return null;
  const word = `/${match[1].toLowerCase()}`;
  const skill = skills.find((s) => s.command.toLowerCase() === word || `/${s.key}` === word);
  return skill ? { skill, rest: match[2].trim() } : null;
}

interface Props {
  sessionId: number;
  onActivity?: () => void;
}

// [[FIG:<id>|caption]] is an image cut from the book. While a summary is still
// being written the marker holds a page number instead, and there is no image yet.
const FIGURE_MARKER = /\[\[FIG:([^|\]]+)\|([^\]]*)]]/g;
const UNFINISHED_MARKER = /\[\[FIG:[^\]]*$/;

function BookFigure({ sessionId, figureId, caption }: { sessionId: number; figureId: string; caption: string }) {
  const [src, setSrc] = useState<string | null>(null);

  useEffect(() => {
    if (!/^[0-9a-f-]{36}$/.test(figureId)) return;
    let url: string | null = null;
    let cancelled = false;
    getSummaryFigure(sessionId, figureId)
      .then((blob) => {
        if (cancelled) return;
        url = URL.createObjectURL(blob);
        setSrc(url);
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
      if (url) URL.revokeObjectURL(url);
    };
  }, [sessionId, figureId]);

  return (
    <figure className="my-3">
      {src && <img src={src} alt={caption} className="max-h-80 rounded-lg" />}
      <figcaption className="mt-1 text-xs italic text-white/60">{caption}</figcaption>
    </figure>
  );
}

function BookiMarkdown({ sessionId, text }: { sessionId: number; text: string }) {
  const parts: ReactNode[] = [];
  let position = 0;
  for (const match of text.matchAll(FIGURE_MARKER)) {
    parts.push(<PlainMarkdown key={position} text={text.slice(position, match.index)} />);
    parts.push(<BookFigure key={match[1]} sessionId={sessionId} figureId={match[1]} caption={match[2]} />);
    position = match.index + match[0].length;
  }
  parts.push(<PlainMarkdown key={position} text={text.slice(position).replace(UNFINISHED_MARKER, '')} />);
  return <>{parts}</>;
}

function PlainMarkdown({ text }: { text: string }) {
  return (
    <div className={MARKDOWN_CLASSES}>
      <ReactMarkdown
        remarkPlugins={[remarkGfm]}
        components={{
          table: ({ ...props }) => (
            <div className="overflow-x-auto">
              <table {...props} />
            </div>
          ),
          // Model output can contain links — open them in a new tab
          // and cut the opener reference (tabnabbing).
          a: ({ ...props }) => <a {...props} target="_blank" rel="noopener noreferrer nofollow" />
        }}
      >
        {text}
      </ReactMarkdown>
    </div>
  );
}

export default function ChatPanel({ sessionId, onActivity }: Props) {
  const { messages, sending, error, send, sendVoice, refresh } = useChat(sessionId, onActivity);
  const summary = useSummary(sessionId, refresh);

  // "Save as PDF" on a summary already in the chat: rendered from the saved
  // text, so no new summary is generated (and no model call is paid).
  const [savingPdfId, setSavingPdfId] = useState<number | null>(null);
  const [pdfError, setPdfError] = useState<string | null>(null);
  const onSaveAsPdf = async (m: Message) => {
    setSavingPdfId(m.id);
    setPdfError(null);
    try {
      const report = await saveSummaryAsPdf(sessionId, m.id);
      triggerDownload(await downloadReportFile(report.id), `booki-summary-${report.id}.pdf`);
    } catch (err) {
      setPdfError(getErrorMessage(err, 'Could not save the summary as a PDF.'));
    } finally {
      setSavingPdfId(null);
    }
  };
  const busy = sending || summary.generating;
  const { session } = useSession(sessionId);
  const { range, pinned } = useActivityRange();
  // The shared range governs every activity now, chat included — see
  // ActivityRangeContext. Still null briefly while the PDF's page count loads;
  // degenerate (a single page, never adjusted) right when a session starts,
  // before the reader has fixed a range or read past page one. Gate sending
  // rather than silently run on a 1-page range nobody chose.
  const rangeReady = range != null;
  const rangeTooSmall = range != null && !pinned && range.end - range.start + 1 < 2;
  const canSend = rangeReady && !rangeTooSmall;
  const lang: SessionLanguage = session?.language ?? 'en';
  const sessionSkills: SkillKey[] = session?.skills ?? ['quiz', 'summary', 'explain', 'mnemonic'];
  const quickActions = QUICK_ACTIONS.filter((a) => sessionSkills.includes(a.hint));
  const summaryEnabled = sessionSkills.includes('summary');
  const { skills: allSkills } = useSkills();
  const commandSkills = allSkills.filter((sk) => sessionSkills.includes(sk.key));
  const [text, setText] = useState('');
  const [summaryOpen, setSummaryOpen] = useState(false);
  const [voiceError, setVoiceError] = useState<string | null>(null);
  const messagesEndRef = useRef<HTMLDivElement>(null);

  const recorder = useVoiceRecorder();
  const fallbackVoice = useVoice(lang);
  const [voiceCaps, setVoiceCaps] = useState<VoiceCapabilities | null>(null);
  const replyAudioRef = useRef<HTMLAudioElement | null>(null);
  // Per-turn choice, not persisted: whether a voice question gets a spoken
  // reply back, or text-only (cheaper, and better for reading together — see
  // docs/decisions.md ADR-009 addendum). Independent of the mic itself.
  const [wantsAudioReply, setWantsAudioReply] = useState(true);

  useEffect(() => {
    getVoiceCapabilities()
      .then(setVoiceCaps)
      .catch(() => setVoiceCaps({ stt: false, tts: false }));
  }, []);

  // Stop any spoken reply still playing when the panel unmounts (tab switch,
  // leaving the session) so audio never outlives the screen that started it.
  useEffect(() => {
    return () => {
      replyAudioRef.current?.pause();
      stopBrowserSpeech();
    };
  }, []);

  // Cloud path when the browser can record AND the backend has an STT provider;
  // otherwise the browser SpeechRecognition fallback (posts a normal VOICE message).
  const cloudVoice = recorder.supported && !!voiceCaps?.stt;
  const voiceSupported = cloudVoice || fallbackVoice.supported;
  const voiceActive = recorder.recording || fallbackVoice.listening;
  // Spoken replies: the cloud voice when the backend has working TTS, otherwise
  // the browser's own (no key, or a key the provider rejected).
  const canSpeakReplies = (cloudVoice && !!voiceCaps?.tts) || browserCanSpeak;

  const playReply = (audioBase64: string, contentType: string | null) => {
    // Never let two replies overlap: cut the previous clip before starting one.
    replyAudioRef.current?.pause();
    const audio = new Audio(`data:${contentType ?? 'audio/mpeg'};base64,${audioBase64}`);
    replyAudioRef.current = audio;
    audio.play().catch(() => undefined);
  };

  const onVoicePress = async () => {
    if (!range) return;
    setVoiceError(null);
    if (cloudVoice) {
      if (recorder.recording) {
        const clip = await recorder.stop();
        if (clip) {
          const result = await sendVoice(clip, range, undefined, wantsAudioReply);
          if (result?.audioBase64) {
            playReply(result.audioBase64, result.audioContentType);
          } else if (result && wantsAudioReply) {
            // Cloud heard us but couldn't speak (TTS off or its key rejected).
            speakWithBrowser(result.botMessage.message, lang);
          } else if (!result) {
            // The cloud turn failed — maybe the key was just rejected. Ask again
            // so the next press uses the browser's recognizer instead.
            getVoiceCapabilities()
              .then(setVoiceCaps)
              .catch(() => undefined);
          }
        } else {
          setVoiceError("BooKI didn't catch any audio. Try again.");
        }
      } else {
        try {
          await recorder.start();
        } catch {
          setVoiceError('BooKI needs microphone access. Enable it for this site in your browser and try again.');
        }
      }
      return;
    }
    if (fallbackVoice.listening) {
      fallbackVoice.stop();
      return;
    }
    const transcript = await fallbackVoice.start();
    if (transcript) {
      const reply = await send(transcript, range, 'VOICE');
      if (reply && wantsAudioReply) speakWithBrowser(reply.message, lang);
    } else setVoiceError("BooKI couldn't hear you. Check your microphone and try again.");
  };

  // Every activity — quick action, chat, voice — runs on the one shared
  // activity range now (see ActivityRangeContext); there is no separate
  // "reading position" window for plain chat anymore.
  const runQuickAction = (action: QuickAction) => {
    if (!range) return;
    send(action.text[lang], range, 'TEXT', action.hint);
  };

  // Scrolls when a summary starts, not on every chunk: following each chunk would
  // pull the reader away from the part they are reading.
  useEffect(() => {
    messagesEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [messages, summary.generating]);

  // Typing "/" opens the command list; it narrows as the reader keeps typing
  // and closes once there's a space (the command is chosen).
  const commandQuery = /^\/\S*$/.test(text) ? text.toLowerCase() : null;
  const commandMatches =
    commandQuery === null
      ? []
      : commandSkills.filter(
          (sk) => sk.command.toLowerCase().startsWith(commandQuery) || `/${sk.key}`.startsWith(commandQuery)
        );

  const onSend = async () => {
    if (!range) return;
    const value = text;
    setVoiceError(null);
    const command = parseCommand(value, commandSkills);
    if (value.trim().startsWith('/') && !command) {
      setVoiceError(`Unknown command. Try: ${commandSkills.map((sk) => sk.command).join(', ')}`);
      return;
    }
    setText('');
    if (command) {
      const fallback = QUICK_ACTIONS.find((a) => a.hint === command.skill.key)?.text[lang] ?? command.skill.name;
      await send(command.rest || fallback, range, 'TEXT', command.skill.key);
      return;
    }
    await send(value, range, 'TEXT');
  };

  return (
    <div className="flex h-full flex-col">
      <div className="flex items-center justify-end border-b border-white/10 px-5 py-2">
        {summaryEnabled && (
          <button
            onClick={() => setSummaryOpen(true)}
            disabled={summary.generating}
            className="flex items-center gap-1.5 rounded-full bg-white/5 px-3 py-1 text-xs font-medium text-white/70 transition hover:bg-white/10 hover:text-white disabled:opacity-40"
          >
            <svg className="h-3.5 w-3.5" fill="none" stroke="currentColor" strokeWidth="2" viewBox="0 0 24 24">
              <path strokeLinecap="round" strokeLinejoin="round" d="M9 12h6m-6 4h4m1 5H7a2 2 0 01-2-2V5a2 2 0 012-2h5.586a1 1 0 01.707.293l5.414 5.414a1 1 0 01.293.707V19a2 2 0 01-2 2z" />
            </svg>
            Summary…
          </button>
        )}
      </div>

      <div className="flex-1 overflow-y-auto px-5 py-4">
        {messages.length === 0 && (
          <div className="flex h-full flex-col items-center justify-center text-center text-booki-muted">
            <div className="mb-3 rounded-full bg-white/5 p-4">
              <svg className="h-6 w-6" fill="none" stroke="currentColor" strokeWidth="2" viewBox="0 0 24 24">
                <path strokeLinecap="round" strokeLinejoin="round" d="M8 10h.01M12 10h.01M16 10h.01M9 16H5a2 2 0 01-2-2V6a2 2 0 012-2h14a2 2 0 012 2v8a2 2 0 01-2 2h-5l-5 5v-5z" />
              </svg>
            </div>
            <p className="max-w-[200px] text-sm">Ask BooKI about what you're reading.</p>
          </div>
        )}

        {messages.map((m) => (
          <div
            key={m.id}
            className={`mb-4 flex ${m.speaker === 'USER' ? 'justify-end' : 'justify-start'}`}
          >
            <div
              className={`max-w-[85%] rounded-2xl px-4 py-3 text-sm leading-relaxed ${
                m.speaker === 'USER'
                  ? 'whitespace-pre-line rounded-br-none bg-booki-accent text-white'
                  : 'rounded-bl-none bg-booki-card text-white/90'
              }`}
            >
              {m.speaker === 'BOOKI' ? (
                <BookiMarkdown sessionId={sessionId} text={m.message} />
              ) : (
                <p>{m.message}</p>
              )}
              <span className="mt-2 flex items-center gap-3 text-[10px]">
                <span className="opacity-60">{m.inputType === 'VOICE' ? 'Voice' : 'Text'}</span>
                {m.speaker === 'BOOKI' && m.skill === 'summary' && (
                  <button
                    type="button"
                    onClick={() => onSaveAsPdf(m)}
                    disabled={savingPdfId !== null}
                    className="rounded-full bg-white/10 px-2 py-0.5 font-semibold text-white/80 transition hover:bg-white/20 disabled:opacity-50"
                    title="Save this summary as a PDF"
                  >
                    {savingPdfId === m.id ? 'Saving…' : 'Save as PDF'}
                  </button>
                )}
              </span>
            </div>
          </div>
        ))}
        {summary.streamedText !== null && (
          <div className="mb-4 flex justify-start">
            <div className="max-w-[85%] rounded-2xl rounded-bl-none bg-booki-card px-4 py-3 text-sm leading-relaxed text-white/90">
              <BookiMarkdown sessionId={sessionId} text={summary.streamedText} />
              {summary.generating && (
                <span className="mt-2 flex items-center gap-2 text-[10px] opacity-60">
                  <span className="h-3 w-3 animate-spin rounded-full border-2 border-white/20 border-t-white" />
                  {summary.addingFigures ? 'Adding images from the book…' : 'BooKI is reading the pages and writing…'}
                </span>
              )}
            </div>
          </div>
        )}
        <div ref={messagesEndRef} />
      </div>

      <div className="border-t border-white/10 p-4">
        {error && <p className="mb-2 text-xs text-rose-400">{error}</p>}
        {summary.error && <p className="mb-2 text-xs text-rose-400">{summary.error}</p>}
        {pdfError && <p className="mb-2 text-xs text-rose-400">{pdfError}</p>}
        {summary.cutOff && (
          <p className="mb-2 text-xs text-amber-400">
            This summary is incomplete: it was cut off before the end. Choose fewer pages for a complete one.
          </p>
        )}
        {summary.interrupted && (
          <p className="mb-2 text-xs text-amber-400">
            The connection was lost before the summary finished, so what you see above is incomplete. If it isn't in
            the chat after reloading, generate it again.
          </p>
        )}
        {summary.report && (
          <p className={`mb-2 text-xs ${summary.report.simulated ? 'text-amber-400' : 'text-emerald-400'}`}>
            PDF created.{' '}
            <button onClick={() => summary.report && summary.downloadReport(summary.report)} className="underline">
              Download again
            </button>
            {summary.report.email &&
              (summary.report.simulated
                ? ` · Could not email ${summary.report.email}${summary.report.emailError ? `: ${summary.report.emailError}` : ''}`
                : ` · Sent to ${summary.report.email}`)}
          </p>
        )}
        {voiceError && <p className="mb-2 text-xs text-rose-400">{voiceError}</p>}
        {rangeTooSmall && (
          <p className="mb-2 text-xs text-amber-400">
            Adjust the page range above before asking BooKI anything.
          </p>
        )}
        {quickActions.length > 0 && (
          <div className="mb-2 flex gap-1.5 overflow-x-auto pb-1">
            {quickActions.map((action) => (
              <button
                key={action.hint}
                onClick={() => runQuickAction(action)}
                disabled={busy || !canSend}
                className="font-menu shrink-0 rounded-full bg-white/5 px-3 py-1 text-[10px] tracking-wide text-white/70 transition hover:bg-white/10 hover:text-white disabled:opacity-40"
              >
                {action.label[lang]}
              </button>
            ))}
          </div>
        )}
        {commandMatches.length > 0 && (
          <ul className="mb-2 overflow-hidden rounded-xl border border-white/10 bg-booki-surface">
            {commandMatches.map((sk) => (
              <li key={sk.key}>
                <button
                  type="button"
                  onClick={() => setText(`${sk.command} `)}
                  className="flex w-full items-baseline gap-2 px-3 py-2 text-left text-xs transition hover:bg-white/5"
                >
                  <span className="font-semibold text-booki-accent">{sk.command}</span>
                  <span className="truncate text-white/60">{sk.description}</span>
                </button>
              </li>
            ))}
          </ul>
        )}
        <div className="flex items-center gap-3 rounded-2xl bg-booki-card px-3 py-2">
          <VoiceButton
            supported={voiceSupported}
            active={voiceActive}
            busy={busy || !canSend}
            onPress={onVoicePress}
            size="sm"
          />
          {voiceSupported && canSpeakReplies && (
            <AudioReplyToggle enabled={wantsAudioReply} onToggle={() => setWantsAudioReply((v) => !v)} />
          )}
          <input
            type="text"
            value={text}
            onChange={(e) => setText(e.target.value)}
            onKeyDown={(e) => {
              if (e.key !== 'Enter') return;
              // Enter on a half-typed command with one match completes it instead of sending.
              if (commandMatches.length === 1 && text.toLowerCase() !== commandMatches[0].command.toLowerCase()) {
                setText(`${commandMatches[0].command} `);
                return;
              }
              onSend();
            }}
            placeholder="Write to BooKI… (type / for skills)"
            disabled={busy || !canSend}
            className="flex-1 bg-transparent py-2 text-sm text-white placeholder-white/40 outline-none"
          />
          <button
            onClick={onSend}
            disabled={busy || !canSend || !text.trim()}
            className="rounded-full bg-white/10 p-2 text-white transition hover:bg-white/20 disabled:opacity-40"
          >
            {sending ? (
              <span className="block h-4 w-4 animate-spin rounded-full border-2 border-white/30 border-t-white" />
            ) : (
              <svg className="h-4 w-4" fill="none" stroke="currentColor" strokeWidth="2" viewBox="0 0 24 24">
                <path strokeLinecap="round" strokeLinejoin="round" d="M12 19l9 2-9-18-9 18 9-2zm0 0v-8" />
              </svg>
            )}
          </button>
        </div>
      </div>

      <SummaryModal open={summaryOpen} onClose={() => setSummaryOpen(false)} onGenerate={summary.generate} />
    </div>
  );
}
