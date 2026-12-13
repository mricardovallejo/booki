import { useEffect, useState } from 'react';
import { createUserSkill, deleteUserSkill, getSkillTemplate, getUserSkill, updateUserSkill } from '../api/skills';
import { getErrorMessage } from '../lib/errors';
import Button from './ui/Button';
import ConfirmDialog from './ConfirmDialog';
import { TextArea } from './ui/FormField';
import type { Skill, UserSkill } from '../types';

interface Props {
  skills: Skill[];
  /** Refresh the shared skill list after a create / save / delete. */
  reload: () => Promise<unknown>;
  /** The user skill open in the editor (from the URL), or null. */
  selectedId: number | null;
  onSelect: (id: number | null) => void;
  /** Lets the page warn before leaving with unsaved changes. */
  onDirtyChange: (dirty: boolean) => void;
}

function SkillCard({ skill, active, onClick }: { skill: Skill; active?: boolean; onClick?: () => void }) {
  const body = (
    <>
      <p className="flex flex-wrap items-center gap-2 text-sm font-bold text-white">
        {skill.name}
        <code className="text-xs font-semibold text-booki-accent">{skill.command}</code>
        <span className="rounded bg-white/10 px-1.5 py-px text-[9px] font-bold uppercase text-white/50">
          {skill.kind === 'tool' ? 'backend code' : 'instructions'}
        </span>
        <code className="text-[10px] text-white/40">{skill.key}</code>
      </p>
      <p className="mt-1 text-xs text-white/60">{skill.description || 'No description yet.'}</p>
    </>
  );
  if (!onClick) return <li className="rounded-xl bg-booki-card p-4">{body}</li>;
  return (
    <li>
      <button
        onClick={onClick}
        className={`w-full rounded-xl p-4 text-left transition ${
          active ? 'bg-booki-accent/20 ring-1 ring-booki-accent' : 'bg-booki-card hover:bg-white/10'
        }`}
      >
        {body}
      </button>
    </li>
  );
}

/**
 * The Skills tab of the Agents page (ADR-036): BooKI's built-in skills,
 * read-only, and the user's own, editable as one Markdown text each. An agent
 * uses a skill by listing its key in the `skills: [...]` line of its Markdown.
 */
export default function SkillsTab({ skills, reload, selectedId, onSelect, onDirtyChange }: Props) {
  const core = skills.filter((s) => s.core);
  const mine = skills.filter((s) => !s.core);

  const [skill, setSkill] = useState<UserSkill | null>(null);
  const [draft, setDraft] = useState('');
  const [maxChars, setMaxChars] = useState(4000);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [confirmDelete, setConfirmDelete] = useState(false);

  useEffect(() => {
    getSkillTemplate()
      .then((t) => setMaxChars(t.maxChars))
      .catch(() => undefined);
  }, []);

  useEffect(() => {
    if (selectedId === null) {
      setSkill(null);
      setDraft('');
      return;
    }
    let cancelled = false;
    getUserSkill(selectedId)
      .then((s) => {
        if (cancelled) return;
        setSkill(s);
        setDraft(s.content);
        setError(null);
      })
      .catch((err) => !cancelled && setError(getErrorMessage(err, 'Could not load this skill.')));
    return () => {
      cancelled = true;
    };
  }, [selectedId]);

  const isDirty = !!skill && draft !== skill.content;
  useEffect(() => onDirtyChange(isDirty), [isDirty, onDirtyChange]);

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

  const confirmLeave = () => !isDirty || window.confirm('You have unsaved changes. Discard them?');

  const onNew = () =>
    confirmLeave() &&
    run(async () => {
      const created = await createUserSkill();
      await reload();
      onSelect(created.id);
    }, 'Could not create a skill.');

  const onSave = () =>
    skill &&
    run(async () => {
      const saved = await updateUserSkill(skill.id, { content: draft });
      setSkill(saved);
      setDraft(saved.content);
      await reload();
    }, 'Could not save this skill.');

  const onDelete = () =>
    skill &&
    run(async () => {
      setConfirmDelete(false);
      await deleteUserSkill(skill.id);
      await reload();
      onSelect(null);
    }, 'Could not delete this skill.');

  return (
    <div className="mt-6 grid gap-8 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.4fr)]">
      <div>
        <div className="flex items-center justify-between gap-3">
          <h2 className="text-sm font-bold text-white">Your skills</h2>
          <Button variant="secondary" size="sm" disabled={busy} onClick={onNew}>
            New skill
          </Button>
        </div>
        {mine.length === 0 ? (
          <p className="mt-3 text-xs text-white/50">
            None yet. A skill is a set of instructions an agent can use — for example "Vocabulary" for a
            language teacher.
          </p>
        ) : (
          <ul className="mt-3 space-y-2">
            {mine.map((s) => (
              <SkillCard
                key={s.key}
                skill={s}
                active={s.id === selectedId}
                onClick={() => s.id !== selectedId && confirmLeave() && onSelect(s.id)}
              />
            ))}
          </ul>
        )}

        <h2 className="mt-8 text-sm font-bold text-white">Built-in skills</h2>
        <ul className="mt-3 space-y-2">
          {core.map((s) => (
            <SkillCard key={s.key} skill={s} />
          ))}
        </ul>
      </div>

      <div>
        {error && <p className="mb-3 text-sm text-rose-400">{error}</p>}
        {!skill ? (
          <div className="rounded-xl bg-booki-card p-5 text-sm text-white/60">
            <p className="font-bold text-white">How skills work</p>
            <p className="mt-2">
              Each skill is one Markdown text: a short header (name, slash command, description, quick-action
              button) and the instructions the agent follows. Your skills are always instructions — never code.
            </p>
            <p className="mt-2">
              To give a skill to an agent, add its key to the <code>skills: [...]</code> line of the agent. Add
              it to <code>fixed-skills</code> too if the agent should always have it loaded.
            </p>
            <p className="mt-2 text-xs text-white/40">
              Sessions keep the skills as they were when the session started.
            </p>
          </div>
        ) : (
          <>
            <p className="text-xs text-white/50">
              Key <code className="text-white/80">{skill.key}</code> — use it in an agent's{' '}
              <code>skills: [...]</code> line. It can't be changed.
            </p>
            <div className="mt-4 flex items-center justify-between gap-3">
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
            <div className="mt-4 flex flex-wrap gap-3">
              <Button onClick={onSave} disabled={!isDirty || busy || !draft.trim() || draft.length > maxChars}>
                {busy ? 'Saving…' : isDirty ? 'Save changes' : 'Saved'}
              </Button>
              <Button variant="ghost" disabled={busy} onClick={() => setConfirmDelete(true)}>
                Delete
              </Button>
            </div>
            <p className="mt-2 text-xs text-white/40">Changes apply to sessions you start after saving.</p>
          </>
        )}
      </div>

      <ConfirmDialog
        open={confirmDelete}
        title={`Delete "${skill?.name ?? ''}"?`}
        description="Agents that list it stop using it. Sessions already running keep their copy."
        onConfirm={onDelete}
        onCancel={() => setConfirmDelete(false)}
      />
    </div>
  );
}
