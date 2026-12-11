import { useState } from 'react';
import { useSessionContext } from '../hooks/useSessionContext';
import { useSession } from '../hooks/useSession';
import { useOutsideDismiss } from '../hooks/useOutsideDismiss';
import { useActivityRange } from '../context/ActivityRangeContext';
import { AI_PROVIDER_LABELS } from '../lib/aiProviders';
import type { Skill } from '../types';

interface Props {
  sessionId: number;
}

function SkillRow({ skill }: { skill: Skill }) {
  return (
    <li>
      <p className="flex items-center gap-1.5 font-bold text-white/70">
        {skill.name}
        <span className="font-normal text-booki-accent">{skill.command}</span>
        {skill.kind === 'tool' && (
          <span className="rounded bg-white/10 px-1 py-px text-[9px] font-bold uppercase text-white/40">code</span>
        )}
      </p>
      <p className="mt-0.5 text-white/60">{skill.description}</p>
    </li>
  );
}

/** What the agent works with in this session: its snapshot, its skills, and the active range. */
export default function ContextInfoButton({ sessionId }: Props) {
  const { context, error } = useSessionContext(sessionId);
  const { session } = useSession(sessionId);
  const { range } = useActivityRange();
  const [open, setOpen] = useState(false);
  const ref = useOutsideDismiss<HTMLDivElement>(open, () => setOpen(false));

  return (
    <div ref={ref} className="relative">
      <button
        onClick={() => setOpen((o) => !o)}
        aria-haspopup="dialog"
        aria-expanded={open}
        className="rounded-full bg-white/5 p-2 text-white/80 transition hover:bg-white/10 hover:text-white"
        title="What BooKI works with in this session"
      >
        <svg className="h-4 w-4" fill="none" stroke="currentColor" strokeWidth="2" viewBox="0 0 24 24">
          <path strokeLinecap="round" strokeLinejoin="round" d="M13 16h-1v-4h-1m1-4h.01M21 12a9 9 0 11-18 0 9 9 0 0118 0z" />
        </svg>
      </button>
      {open && !context && (
        <div className="absolute right-0 top-full z-20 mt-2 w-96 rounded-lg bg-booki-surface p-4 text-sm shadow-2xl ring-1 ring-white/10">
          {error ? <p className="text-rose-400">{error}</p> : <p className="text-booki-muted">Loading…</p>}
        </div>
      )}
      {open && context && (
        <div className="absolute right-0 top-full z-20 mt-2 max-h-[75vh] w-96 overflow-y-auto rounded-lg bg-booki-surface p-4 shadow-2xl ring-1 ring-white/10">
          <p className="mb-1 text-xs font-semibold uppercase tracking-wide text-booki-muted">This session</p>
          <div className="mb-4 space-y-0.5 text-xs text-white/70">
            <p>
              Agent: <span className="font-bold text-white">{context.agentName}</span>
              {context.agentSystem && <span className="text-white/40"> (system)</span>}
            </p>
            <p className="text-[11px] text-white/40">
              Snapshot from {new Date(context.agentSnapshotAt).toLocaleString()} — edits to the agent apply to new
              sessions.
            </p>
            <p>Active range: {range ? `pages ${range.start}–${range.end}` : '…'}</p>
            <p>AI model: {session ? AI_PROVIDER_LABELS[session.aiProvider] : '…'}</p>
          </div>

          <div className="space-y-4 text-xs">
            <div>
              <p className="mb-1.5 text-[10px] font-semibold uppercase tracking-wide text-booki-muted">
                Always loaded ({context.fixedSkills.length})
              </p>
              {context.fixedSkills.length ? (
                <ul className="space-y-3">
                  {context.fixedSkills.map((sk) => (
                    <SkillRow key={sk.key} skill={sk} />
                  ))}
                </ul>
              ) : (
                <p className="text-white/40">None.</p>
              )}
            </div>
            <div>
              <p className="mb-1.5 text-[10px] font-semibold uppercase tracking-wide text-booki-muted">
                Loaded when needed ({context.onDemandSkills.length})
              </p>
              <ul className="space-y-3">
                {context.onDemandSkills.map((sk) => (
                  <SkillRow key={sk.key} skill={sk} />
                ))}
              </ul>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
