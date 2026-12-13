# BooKI Vision

BooKI is a cloud-based conversational reading assistant. You open a PDF, pick a
starting page, and read as far as you want — with BooKI alongside you to discuss,
quiz, summarize, and explain by text or voice, without ever leaving the reading.

Primary clients: Android, Windows and Linux, all through one responsive web /
PWA application.

## Guiding principles

- Reading is never blocked: BooKI accompanies, it doesn't turn reading into homework.
- The core unit is the **session**: an open-ended reading journey with its own context and a recorded reading-progress marker. AI activities run on a separate, reader-controlled page range.
- Text and voice are the **same** conversation — one engine, one history, one context.
- A session runs one **agent**: a reading companion described in one short text (personality, how it explains, who reads, difficulty, which skills it uses). **BooKI** is the built-in companion; users can write their own agents and skills, and later share them through LibraryIA (`docs/prompts.md`, ADR-036).
- Explanation, summary, memory aids and quizzes are **skills** the agent picks during the conversation, not separate destinations.
- The PDF stays the visual protagonist; the UI never becomes an LMS or a dashboard.

## Core flow

1. Upload a PDF.
2. Create a session (agent and language).
3. Open the reader.
4. Read, type, or speak with BooKI.
5. Get contextual answers grounded in the activity page range (it starts as the
   pages read so far and follows along; the reader can set it).
6. Let the agent pick a skill, or ask for one with a quick action or a command
   (`/explicar`, `/resumen`, `/mnemotecnia`, `/quiz`) in the same conversation.

## Deliberately out of scope

- Social network, public library, recommendation feeds.
- Gamification, badges, rankings.
- Multiple family profiles.
- Native mobile apps — one responsive PWA instead.
- Background wake-word / always-listening voice.
