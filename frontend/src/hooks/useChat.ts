import { useCallback, useEffect, useState } from 'react';
import { listMessages, sendMessage } from '../api/sessions';
import { sendVoiceTurn, type VoiceTurnResult } from '../api/voice';
import { getErrorMessage } from '../lib/errors';
import type { SkillKey, Message } from '../types';

export function useChat(sessionId: number, onActivity?: () => void) {
  const [messages, setMessages] = useState<Message[]>([]);
  const [sending, setSending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const refresh = useCallback(
    () =>
      listMessages(sessionId)
        .then((result) => {
          setMessages(result);
          setError(null);
        })
        .catch((err) => setError(getErrorMessage(err, 'Could not load this conversation.'))),
    [sessionId]
  );

  useEffect(() => {
    refresh();
  }, [refresh]);

  const send = useCallback(
    async (
      text: string,
      pageRange: { start: number; end: number },
      inputType: 'TEXT' | 'VOICE' = 'TEXT',
      skill?: SkillKey
    ): Promise<Message | null> => {
      if (!text.trim()) return null;
      setSending(true);
      setError(null);
      try {
        const reply = await sendMessage(sessionId, text.trim(), inputType, skill, pageRange);
        await refresh();
        onActivity?.();
        return reply;
      } catch (err) {
        setError(getErrorMessage(err, 'BooKI could not reply. Try again.'));
        return null;
      } finally {
        setSending(false);
      }
    },
    [sessionId, refresh, onActivity]
  );

  // Cloud voice path: upload the recorded clip; the backend transcribes, runs
  // the same conversation pipeline, and returns the persisted messages plus an
  // optional spoken reply for the caller to play.
  const sendVoice = useCallback(
    async (
      audio: Blob,
      pageRange: { start: number; end: number },
      skill?: SkillKey,
      wantsAudioReply = true
    ): Promise<VoiceTurnResult | null> => {
      setSending(true);
      setError(null);
      try {
        const result = await sendVoiceTurn(sessionId, audio, pageRange, skill, wantsAudioReply);
        await refresh();
        onActivity?.();
        return result;
      } catch (err) {
        setError(getErrorMessage(err, 'BooKI could not hear you. Try again.'));
        return null;
      } finally {
        setSending(false);
      }
    },
    [sessionId, refresh, onActivity]
  );

  return { messages, sending, error, send, sendVoice, refresh };
}
