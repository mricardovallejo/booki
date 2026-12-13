import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { createSession } from '../api/sessions';
import { useAgents } from '../hooks/useAgents';
import { LANGUAGE_LABELS, getDefaultLanguage, setDefaultLanguage, toSessionLanguage } from '../lib/preferences';
import { ROUTES } from '../config/routes';
import { getErrorMessage } from '../lib/errors';
import Button from './ui/Button';
import { Field, Select } from './ui/FormField';
import type { Document, SessionLanguage } from '../types';

interface Props {
  document: Document | null;
  onClose: () => void;
}

export default function CreateSessionModal({ document, onClose }: Props) {
  const navigate = useNavigate();
  const { agents, error: agentsError } = useAgents();
  const [agentId, setAgentId] = useState<number | undefined>(undefined);
  const [language, setLanguage] = useState<SessionLanguage>(getDefaultLanguage());
  const [rememberLanguage, setRememberLanguage] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (document) {
      setLanguage(getDefaultLanguage());
      setRememberLanguage(false);
    }
  }, [document]);

  // Preselect the account's default agent (BooKI unless the user picked another).
  useEffect(() => {
    if (agentId === undefined && agents.length > 0) {
      setAgentId((agents.find((a) => a.isDefault) ?? agents[0]).id);
    }
  }, [agents, agentId]);

  if (!document) return null;

  const onSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setLoading(true);
    setError(null);
    try {
      if (rememberLanguage) {
        setDefaultLanguage(language);
      }
      // No starting page here on purpose — the session just opens at page 1;
      // the actual range that matters (chat/quiz/summary) is chosen per task,
      // not here.
      const session = await createSession({
        documentId: document.id,
        title: document.title,
        agentId,
        language
      });
      navigate(ROUTES.session(session.id));
    } catch (err) {
      setError(getErrorMessage(err, 'Could not create this session.'));
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 p-4 backdrop-blur-sm">
      <div className="w-full max-w-md rounded-2xl bg-booki-surface p-6 shadow-2xl">
        <h2 className="text-2xl font-bold text-white">Create session</h2>
        <p className="mt-1 text-sm text-booki-muted">{document.title}</p>

        <form onSubmit={onSubmit} className="mt-6 space-y-4">
          <Field label="Agent — who reads with you">
            <Select value={agentId ?? ''} onChange={(e) => setAgentId(e.target.value !== '' ? Number(e.target.value) : undefined)}>
              {agents.map((a) => (
                <option key={a.id} value={a.id}>
                  {a.name}
                  {a.isDefault ? ' — default' : ''}
                </option>
              ))}
            </Select>
            {agentsError && <p className="mt-1 text-xs text-rose-400">{agentsError}</p>}
            <p className="mt-1 text-xs text-white/50">
              The agent defines tone, who is reading, difficulty and its skills.{' '}
              <Link to={ROUTES.agents} className="text-booki-accent hover:underline">
                Manage agents →
              </Link>
            </p>
          </Field>

          <Field label="BooKI's interaction language">
            <Select value={language} onChange={(e) => setLanguage(toSessionLanguage(e.target.value))}>
              {(Object.keys(LANGUAGE_LABELS) as SessionLanguage[]).map((lang) => (
                <option key={lang} value={lang}>
                  {LANGUAGE_LABELS[lang]}
                </option>
              ))}
            </Select>
            <label className="mt-2 flex items-center gap-2 text-xs text-white/60">
              <input
                type="checkbox"
                checked={rememberLanguage}
                onChange={(e) => setRememberLanguage(e.target.checked)}
                className="rounded border-white/20 bg-booki-card"
              />
              Set as my default language for new sessions
            </label>
          </Field>

          {error && <p className="text-sm text-rose-400">{error}</p>}

          <div className="flex gap-3 pt-2">
            <Button type="button" variant="secondary" onClick={onClose} className="flex-1">
              Cancel
            </Button>
            <Button type="submit" disabled={loading} className="flex-1">
              {loading ? 'Creating…' : 'Start reading'}
            </Button>
          </div>
        </form>
      </div>
    </div>
  );
}
