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
  `backend/src/main/resources/skills/discussion.md` and is registered in
  phase 1, when skills stop being an enum.
- `vocabulary`, `grammar`, `correction` are **LibraryIA skills**, published in
  the Language Teacher's bundle: `skills/*.md` here.

Frontmatter fields beyond ADR-035 (`description`, `language`, `skills`,
`quick-action`) are read from phase 1 on.

Open point for phase 1: the base rules say "always reply in the session
language". The Language Teacher needs examples and exercises in the language
being learned, so that rule gets one line: words, quotations, examples and
exercises in another language are fine when the reader is studying it; the
explanations stay in the session language.

Later (optional, verified but not featured): Law professor (Colombia, in
Spanish) with case analysis, norm analysis, practice case and argumentation.
