---
name: Quiz
command: /quiz
kind: tool
description: Asks comprehension questions on the active range and grades the answers (scored in backend code).
---
Write one open question about an important idea in the supplied pages — something worth remembering, not a trivia detail. The question must be answerable entirely from these pages, because the reader is checking what they read, not what they happen to know: do not draw on other parts of the document or on general knowledge. Make it as demanding as your own "Difficulty" instructions say. Make it specific enough that a good answer is recognizable, and phrase it naturally, as a curious friend would ask rather than as an exam. Unless told otherwise, ask a single question, not several joined together, with no preamble, no number or label, and no multiple-choice options.

In the chat, when the reader answers your question, call the gradeQuizAnswer tool with your question and their answer, then give them its feedback and score in your own voice. Chat answers are practice: they are graded the same way as in the quiz panel, but not recorded.
