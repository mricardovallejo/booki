import { useCallback, useEffect, useState, type ReactNode } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { useAgents } from '../hooks/useAgents';
import { useSkills } from '../hooks/useSkills';
import { getAgent, getAgentTemplate } from '../api/agents';
import { ROUTES } from '../config/routes';
import { getErrorMessage } from '../lib/errors';
import Button from '../components/ui/Button';
import ConfirmDialog from '../components/ConfirmDialog';
import SkillsTab from '../components/SkillsTab';
import { Field, Input, Select, TextArea } from '../components/ui/FormField';
import type { Agent, SkillKey } from '../types';

type Tab = 'agents' | 'skills';

function Explainer({ children, label = 'More info' }: { children: ReactNode; label?: string }) {
  return (
    <details className="max-w-2xl text-[11px] text-white/40">
      <summary
        title={label}
        aria-label={label}
        className="inline-flex h-4 w-4 cursor-pointer list-none items-center justify-center rounded-full bg-white/10 text-[10px] font-bold text-white/50 transition hover:bg-white/20 hover:text-white [&::-webkit-details-marker]:hidden"
      >
        ?
      </summary>
      <div className="mt-1.5 leading-relaxed">{children}</div>
    </details>
  );
}

function SkillChips({ keys }: { keys: SkillKey[] }) {
  if (!keys.length) return <span className="text-xs text-white/40">none</span>;
  return (
    <span className="inline-flex flex-wrap gap-1">
      {keys.map((k) => (
        <span key={k} className="rounded-full bg-white/10 px-2 py-0.5 text-[10px] font-semibold text-white/70">
          {k}
        </span>
      ))}
    </span>
  );
}

export default function AgentsPage() {
  const { id } = useParams();
  const [searchParams, setSearchParams] = useSearchParams();
  const navigate = useNavigate();
  const tab: Tab = searchParams.get('tab') === 'skills' ? 'skills' : 'agents';
  const { agents, loading, error: listError, create, duplicate, update, remove, makeDefault } = useAgents();
  const { skills, error: skillsError, reload: reloadSkills } = useSkills();
  const skillParam = searchParams.get('skill');
  const selectedSkillId = skillParam !== null && skillParam !== '' ? Number(skillParam) : null;
  const [skillsDirty, setSkillsDirty] = useState(false);
  const onSkillsDirty = useCallback((dirty: boolean) => setSkillsDirty(dirty), []);

  // BooKI's id is 0, so compare against null — never test the id for truthiness.
  const selectedId = id !== undefined ? Number(id) : null;
  const selected = agents.find((a) => a.id === selectedId) ?? null;

  const [agent, setAgent] = useState<Agent | null>(null);
  const [name, setName] = useState('');
  const [draft, setDraft] = useState('');
  const [maxChars, setMaxChars] = useState(4000);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [confirmDelete, setConfirmDelete] = useState(false);

  useEffect(() => {
    getAgentTemplate()
      .then((t) => setMaxChars(t.maxChars))
      .catch(() => undefined);
  }, []);

  // Land on the default agent when no id is in the URL.
  useEffect(() => {
    if (tab !== 'agents' || selectedId !== null || loading || agents.length === 0) return;
    const fallback = agents.find((a) => a.isDefault) ?? agents[0];
    navigate(ROUTES.agent(fallback.id), { replace: true });
  }, [tab, selectedId, loading, agents, navigate]);

  useEffect(() => {
    if (selectedId === null) return;
    let cancelled = false;
    getAgent(selectedId)
      .then((a) => {
        if (cancelled) return;
        setAgent(a);
        setName(a.name);
        setDraft(a.content ?? '');
        setError(null);
      })
      .catch((err) => !cancelled && setError(getErrorMessage(err, 'Could not load this agent.')));
    return () => {
      cancelled = true;
    };
  }, [selectedId]);

  const agentDirty = !!agent && !agent.system && (draft !== (agent.content ?? '') || name.trim() !== agent.name);
  const isDirty = tab === 'skills' ? skillsDirty : agentDirty;

  const confirmLeave = () => !isDirty || window.confirm('You have unsaved changes. Discard them?');

  const run = async (action: () => Promise<void>, fallback: string) => {
    setBusy(true);
    setError(null);
    try {
      await action();
    } catch (err) {
      setError(getErrorMessage(err, fallback));
    } finally {
      setBusy(false);
    }
  };

  const onNew = () =>
    confirmLeave() &&
    run(async () => {
      const created = await create();
      navigate(ROUTES.agent(created.id));
    }, 'Could not create an agent.');

  const onDuplicate = () =>
    agent &&
    confirmLeave() &&
    run(async () => {
      const created = await duplicate(agent.id);
      navigate(ROUTES.agent(created.id));
    }, 'Could not duplicate this agent.');

  const onSave = () =>
    agent &&
    run(async () => {
      const saved = await update(agent.id, { name: name.trim(), content: draft });
      setAgent(saved);
      setName(saved.name);
      setDraft(saved.content ?? '');
    }, 'Could not save this agent.');

  const onDelete = () =>
    agent &&
    run(async () => {
      setConfirmDelete(false);
      await remove(agent.id);
      navigate(ROUTES.agents, { replace: true });
    }, 'Could not delete this agent.');

  const onMakeDefault = () => agent && run(() => makeDefault(agent.id), 'Could not change the default agent.');

  const setTab = (next: Tab) => {
    if (next === tab || !confirmLeave()) return;
    setSkillsDirty(false);
    setSearchParams(next === 'skills' ? { tab: 'skills' } : {});
  };

  const selectSkill = (skillId: number | null) =>
    setSearchParams(skillId === null ? { tab: 'skills' } : { tab: 'skills', skill: String(skillId) });

  return (
    <div className="mx-auto min-h-screen max-w-5xl px-6 py-10">
      <h1 className="text-2xl font-bold text-white">Agents</h1>
      <div className="mt-1 flex items-baseline gap-1.5 text-sm text-booki-muted">
        <span>Who reads with you in each session, and the skills they can use.</span>
        <Explainer label="What an agent is">
          An <span className="text-white/70">agent</span> is a reading companion described in one Markdown
          text: its personality, how it explains, who is reading, and how demanding it is. It decides which{' '}
          <span className="text-white/70">skill</span> to use among the ones listed in its{' '}
          <code>skills</code> line (explain, summary, memory aid, quiz, discussion, or your own). Skills under{' '}
          <code>fixed-skills</code> are always loaded; the rest only when needed. BooKI is the built-in
          companion: it's always available and can't be edited or copied. A session keeps the agent and its
          skills as they were when the session started.
        </Explainer>
      </div>

      {(listError || skillsError) && <p className="mt-4 text-sm text-rose-400">{listError || skillsError}</p>}

      <div className="mt-6 inline-flex rounded-lg bg-booki-bg/60 p-1 text-xs font-bold">
        {(['agents', 'skills'] as Tab[]).map((t) => (
          <button
            key={t}
            onClick={() => setTab(t)}
            className={`rounded-md px-4 py-1.5 capitalize transition ${
              tab === t ? 'bg-booki-accent text-white' : 'text-white/60 hover:text-white'
            }`}
          >
            {t}
            {(t === 'agents' ? agentDirty : skillsDirty) && (
              <span className="ml-1.5 inline-block h-1.5 w-1.5 rounded-full bg-white/80 align-middle" title="Unsaved changes" />
            )}
          </button>
        ))}
      </div>

      {tab === 'skills' ? (
        <SkillsTab
          skills={skills}
          reload={reloadSkills}
          selectedId={selectedSkillId}
          onSelect={selectSkill}
          onDirtyChange={onSkillsDirty}
        />
      ) : (
        <>
          <div className="mt-6 flex flex-wrap items-end gap-3">
            <div className="min-w-[16rem] flex-1">
              <Field label="Agent">
                <Select
                  value={selectedId ?? ''}
                  onChange={(e) => {
                    if (e.target.value === '') return;
                    const next = Number(e.target.value);
                    if (confirmLeave()) navigate(ROUTES.agent(next));
                  }}
                >
                  {agents.map((a) => (
                    <option key={a.id} value={a.id}>
                      {a.name}
                      {a.system ? ' (built-in)' : ''}
                      {a.isDefault ? ' — default' : ''}
                    </option>
                  ))}
                </Select>
              </Field>
            </div>
            <Button variant="secondary" size="sm" disabled={busy} onClick={onNew}>
              New
            </Button>
            {agent && !agent.system && (
              <Button variant="secondary" size="sm" disabled={busy} onClick={onDuplicate}>
                Duplicate
              </Button>
            )}
            {selected && !selected.isDefault && (
              <Button variant="ghost" size="sm" disabled={busy} onClick={onMakeDefault}>
                Make default
              </Button>
            )}
            {agent && !agent.system && (
              <Button variant="ghost" size="sm" disabled={busy} onClick={() => setConfirmDelete(true)}>
                Delete
              </Button>
            )}
          </div>

          {error && <p className="mt-4 text-sm text-rose-400">{error}</p>}

          {loading || !agent ? (
            <p className="mt-8 text-sm text-booki-muted">Loading…</p>
          ) : agent.system ? (
            <div className="mt-6 rounded-xl bg-booki-card p-5">
              <p className="text-sm font-bold text-white">{agent.name} — the built-in companion</p>
              <p className="mt-2 text-sm text-white/60">
                BooKI is always available and is the default unless you pick another agent. Its instructions are
                private: they can't be viewed, edited, or copied. To make your own agent, use{' '}
                <span className="font-semibold text-white">New</span> — it starts from a guided template.
              </p>
              <p className="mt-3 text-xs text-white/50">
                Always-loaded skills: <SkillChips keys={agent.fixedSkills} />
              </p>
            </div>
          ) : (
            <>
              <div className="mt-6 sm:max-w-sm">
                <Field label="Agent name">
                  <Input value={name} maxLength={120} onChange={(e) => setName(e.target.value)} />
                </Field>
              </div>

              <div className="mt-6">
                <div className="flex items-center justify-between gap-3">
                  <h2 className="text-sm font-bold text-white">Instructions (Markdown)</h2>
                  <span className={`text-[11px] ${draft.length > maxChars ? 'text-rose-400' : 'text-white/40'}`}>
                    {draft.length}/{maxChars}
                  </span>
                </div>
                <TextArea
                  value={draft}
                  onChange={(e) => setDraft(e.target.value)}
                  rows={18}
                  className="mt-2 font-mono text-[13px] leading-relaxed"
                />
                <p className="mt-2 text-xs text-white/50">
                  Always-loaded skills: <SkillChips keys={agent.fixedSkills} /> — the agent can use the skills in
                  its <code>skills</code> line, and always loads those in <code>fixed-skills</code> (options:{' '}
                  {skills.map((s) => s.key).join(', ')}).
                </p>
              </div>

              <Button
                className="mt-6"
                onClick={onSave}
                disabled={!agentDirty || busy || !name.trim() || !draft.trim() || draft.length > maxChars}
              >
                {busy ? 'Saving…' : agentDirty ? 'Save changes' : 'Saved'}
              </Button>
              <p className="mt-2 text-xs text-white/40">Changes apply to sessions you start after saving.</p>
            </>
          )}
        </>
      )}

      <ConfirmDialog
        open={confirmDelete}
        title={`Delete "${agent?.name ?? ''}"?`}
        description="Sessions already using it keep working. If it was your default, new sessions go back to BooKI."
        onConfirm={onDelete}
        onCancel={() => setConfirmDelete(false)}
      />
    </div>
  );
}
