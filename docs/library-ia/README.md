# LibraryIA — first featured agents (drafts)

Drafts of the agents that ship as **featured** in LibraryIA (ADR-036), next to
BooKI. They are not loaded by the backend: once LibraryIA exists (phase 3)
they are published through the normal flow, verified and marked featured.

| Agent | File | Always loaded | Other skills |
|---|---|---|---|
| Explainer | `agents/explainer.md` | explain | summary, mnemonic |
| Examiner | `agents/examiner.md` | quiz | explain, discussion |
| Subject Expert | `agents/subject-expert.md` | discussion | explain, summary |
| Language Teacher | `agents/language-teacher.md` | correction | vocabulary, grammar, explain, quiz |

Skills:

- `discussion` is a **core** skill (every agent, BooKI included): it lives in
  `backend/src/main/resources/skills/discussion.md` (live since phase 1).
- `vocabulary`, `grammar`, `correction` are **LibraryIA skills**, published in
  the Language Teacher's bundle: `skills/*.md` here.

Since phase 1 the backend reads `skills` and `description` on agents and
`quick-action-label` / `quick-action-text` on skills; `language` is read by
LibraryIA (phase 3). The base rules allow examples and exercises in the
language being learned, with explanations in the session language.

Later (optional, verified but not featured): Law professor (Colombia, in
Spanish) with case analysis, norm analysis, practice case and argumentation.
