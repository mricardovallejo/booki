import { useRef, useState } from 'react';
import type { SessionLanguage } from '../types';

interface UseVoice {
  supported: boolean;
  listening: boolean;
  start: () => Promise<string | null>;
  stop: () => void;
}

export const RECOGNITION_LOCALE: Record<SessionLanguage, string> = {
  en: 'en-US',
  es: 'es-ES',
  fr: 'fr-FR'
};

/**
 * Browser SpeechRecognition. Kept only as a fallback for the cloud voice path
 * (see useVoiceRecorder + api/voice) on browsers without MediaRecorder or when
 * the backend has no STT provider configured. Recognition locale follows the
 * session language — no hardcoded default.
 */
export function useVoice(language: SessionLanguage = 'en'): UseVoice {
  const [listening, setListening] = useState(false);
  const recognitionRef = useRef<SpeechRecognition | null>(null);
  const resolveRef = useRef<((value: string | null) => void) | null>(null);

  const supported = 'SpeechRecognition' in window || 'webkitSpeechRecognition' in window;

  const start = (): Promise<string | null> => {
    return new Promise((resolve) => {
      if (!supported) {
        resolve(null);
        return;
      }
      resolveRef.current = resolve;
      const SpeechRecognition = window.SpeechRecognition || window.webkitSpeechRecognition;
      const recognition = new SpeechRecognition();
      recognition.lang = RECOGNITION_LOCALE[language] ?? RECOGNITION_LOCALE.en;
      recognition.interimResults = false;
      recognition.maxAlternatives = 1;

      recognition.onstart = () => setListening(true);
      recognition.onend = () => {
        setListening(false);
        recognitionRef.current = null;
      };
      recognition.onresult = (event: SpeechRecognitionEvent) => {
        const transcript = event.results[0][0].transcript;
        resolveRef.current?.(transcript);
      };
      recognition.onerror = () => {
        setListening(false);
        resolveRef.current?.(null);
      };

      recognitionRef.current = recognition;
      recognition.start();
    });
  };

  const stop = () => {
    recognitionRef.current?.stop();
    setListening(false);
  };

  return { supported, listening, start, stop };
}

/** Whether this browser can read text aloud on its own (the fallback for cloud TTS). */
export const browserCanSpeak = typeof window !== 'undefined' && 'speechSynthesis' in window;

/**
 * Read a reply aloud with the browser's own voice — used when cloud TTS is
 * unavailable (no key, or the key was rejected). Cancels anything still being
 * spoken so two replies never overlap.
 */
export function speakWithBrowser(text: string, language: SessionLanguage): void {
  if (!browserCanSpeak || !text.trim()) return;
  window.speechSynthesis.cancel();
  const utterance = new SpeechSynthesisUtterance(stripMarkdown(text));
  utterance.lang = RECOGNITION_LOCALE[language] ?? RECOGNITION_LOCALE.en;
  window.speechSynthesis.speak(utterance);
}

export function stopBrowserSpeech(): void {
  if (browserCanSpeak) window.speechSynthesis.cancel();
}

/** Replies are markdown; reading "asterisk asterisk" aloud is worse than useless. */
function stripMarkdown(text: string): string {
  return text
    .replace(/```[\s\S]*?```/g, ' ')
    .replace(/[*_`#>|]/g, '')
    .replace(/\[([^\]]+)\]\([^)]+\)/g, '$1')
    .replace(/\s+/g, ' ')
    .trim();
}
