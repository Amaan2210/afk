import type { Pending, QuestionItem, SessionKind } from "../../protocol/index.js";

/** How one question is answered: the options picked, or a typed text. */
export interface QuestionAnswer {
  choiceIndices?: number[];
  text?: string;
}

export interface Answer extends QuestionAnswer {
  decision?: "allow" | "allow_always" | "deny";
  /** One answer per question, for a question with `more`. */
  answers?: QuestionAnswer[];
}

type Decision = NonNullable<Answer["decision"]>;
type Question = Extract<Pending, { kind: "question" }>;

const DOWN = "\x1b[B";
const ESC = "\x1b";
/** Shift+Left: opens the question Codex has queued. */
const SHIFT_LEFT = "\x1b[1;2D";

/**
 * How to drive one agent's prompts. Each builder returns *chunks*: byte groups that must be typed
 * one after another with a short pause (the caller waits for a re-render between chunks), because
 * a TUI that changes mode on a key drops keys that arrive in the same write.
 */
interface PromptKeys {
  /** The chunks that answer every question of [q], one [answers] entry per question. */
  questions: (q: Question, answers: QuestionAnswer[]) => string[];
  permission: Record<Decision, string>;
}

/** Digit keys address options 1-9 only. */
const MAX_DIGIT_OPTIONS = 9;

function hasControlChar(text: string): boolean {
  return [...text].some((ch) => {
    const c = ch.codePointAt(0) ?? 0;
    return c < 0x20 || c === 0x7f;
  });
}

function digit(index: number): string {
  if (index >= MAX_DIGIT_OPTIONS)
    throw badRequest(`option ${index + 1} cannot be addressed by digit`);
  return String(index + 1);
}

/** The questions of [q] in order: the first one, then each of `more`. */
function itemsOf(q: Question): QuestionItem[] {
  return [q, ...(q.more ?? [])];
}

/**
 * Claude Code AskUserQuestion, as probed against 2.1.353 on Windows (docs/notes/prompt-keystrokes.md):
 * - single-select: the digit picks the option. With one question it also sends the answer; with
 *   several it moves to the next question's tab.
 * - free text: the row after the last option is "Type something else"; its digit focuses it, then
 *   the text and Enter. The digit must be a separate chunk or the text is lost.
 * - multi-select: digits do NOT toggle; Down moves, Space toggles, Enter on the row after "Type
 *   something else" (Submit with one question, Next with several) sends it or moves on.
 * - several questions end on a review tab whose highlighted "Submit answers" takes Enter.
 * - permission: "1" yes (verified), "2" yes-always (UNVERIFIED, not pressed). "No" is "3" normally
 *   but "4" when the switch-to-auto-mode option is offered (and "3" would then change the mode), so
 *   deny is Esc (UNVERIFIED: the footer says "Esc to cancel", not pressed).
 */
function claudeQuestion(item: QuestionItem, a: QuestionAnswer): string[] {
  if (a.text !== undefined) return [digit(item.options.length), a.text + "\r"];
  const picks = a.choiceIndices ?? [];
  if (!item.multiSelect) return [digit(picks[0] ?? 0)];
  let cursor = 0;
  let nav = "";
  for (const i of picks) {
    nav += DOWN.repeat(i - cursor) + " ";
    cursor = i;
  }
  // The "Type something else" row (our parsers always set allowsText) comes before Submit/Next.
  const lastRow = item.options.length + (item.allowsText ? 1 : 0);
  return [nav + DOWN.repeat(lastRow - cursor) + "\r"];
}

const CLAUDE: PromptKeys = {
  questions: (q, answers) => {
    const chunks = itemsOf(q).flatMap((item, i) => claudeQuestion(item, answers[i] ?? {}));
    return q.more?.length ? [...chunks, "\r"] : chunks;
  },
  permission: { allow: "1", allow_always: "2", deny: ESC },
};

/**
 * Codex 0.179 (docs/notes/prompt-keystrokes.md): a question waits in a queue until Shift+Left opens
 * it; then a digit answers the question shown and the next one follows. Free text picks "Other"
 * (the row after the options) and types (UNVERIFIED). Codex has no multi-select question. The
 * approval prompt takes `y` (verified), `p` for don't-ask-again (its label's key, not pressed), and
 * Esc to say no (verified).
 */
const CODEX: PromptKeys = {
  questions: (q, answers) => {
    const chunks = itemsOf(q).flatMap((item, i) => {
      const a = answers[i] ?? {};
      if (a.text !== undefined) return [digit(item.options.length), a.text + "\r"];
      return [digit(a.choiceIndices?.[0] ?? 0)];
    });
    return [SHIFT_LEFT, ...chunks];
  },
  permission: { allow: "y", allow_always: "p", deny: ESC },
};

const KEYSTROKES: Record<Exclude<SessionKind, "shell">, PromptKeys> = {
  claude: CLAUDE,
  codex: CODEX,
};

function badRequest(message: string): Error {
  return new Error(`bad_request: ${message}`);
}

/** Throws `bad_request:` unless [a] is one valid answer to [item]. */
function checkAnswer(item: QuestionItem, a: QuestionAnswer): void {
  if ((a.choiceIndices === undefined) === (a.text === undefined)) {
    throw badRequest("give exactly one of choiceIndices or text");
  }
  if (a.text !== undefined) {
    if (!item.allowsText) throw badRequest("this question does not accept free text");
    if (item.multiSelect) {
      throw badRequest(
        "free text on a multi-select question is not supported yet; use the terminal view",
      );
    }
    if (a.text.trim() === "") throw badRequest("text must not be empty");
    if (hasControlChar(a.text)) throw badRequest("text must not contain control characters");
    return;
  }
  const picks = a.choiceIndices ?? [];
  if (picks.length === 0) throw badRequest("choiceIndices must not be empty");
  if (!item.multiSelect && picks.length > 1) {
    throw badRequest("this question accepts a single choice");
  }
  if (new Set(picks).size !== picks.length) throw badRequest("duplicate choice index");
  for (const i of picks) {
    if (!Number.isInteger(i) || i < 0 || i >= item.options.length) {
      throw badRequest(`choice ${i} out of range`);
    }
  }
}

function questionChunks(kind: Exclude<SessionKind, "shell">, q: Question, a: Answer): string[] {
  if (a.decision !== undefined) throw badRequest("decision is only valid for a permission prompt");
  const items = itemsOf(q);
  let answers: QuestionAnswer[];
  if (a.answers !== undefined) {
    if (a.choiceIndices !== undefined || a.text !== undefined) {
      throw badRequest("give answers, or choiceIndices or text, not both");
    }
    answers = a.answers;
  } else {
    answers = [{ choiceIndices: a.choiceIndices, text: a.text }];
  }
  if (answers.length !== items.length) {
    throw badRequest(`give one answer per question (${items.length})`);
  }
  for (const [i, item] of items.entries()) {
    if (kind === "codex" && item.multiSelect) {
      throw badRequest("Codex multi-select questions are not supported; use the terminal view");
    }
    checkAnswer(item, answers[i] ?? {});
  }
  const sorted = answers.map((x) =>
    x.choiceIndices === undefined
      ? x
      : { choiceIndices: [...x.choiceIndices].sort((m, n) => m - n) },
  );
  return KEYSTROKES[kind].questions(q, sorted);
}

function permissionChunks(keys: PromptKeys, a: Answer): string[] {
  if (a.choiceIndices !== undefined || a.text !== undefined || a.answers !== undefined) {
    throw badRequest("a permission prompt takes only a decision");
  }
  if (a.decision === undefined) throw badRequest("decision is required for a permission prompt");
  const out = keys.permission[a.decision] as string | undefined;
  if (out === undefined) throw badRequest(`unknown decision ${String(a.decision)}`);
  return [out];
}

/**
 * The answer as chunks to type into the agent's PTY in order, pausing for a re-render between
 * chunks. Throws `bad_request:` errors for invalid combinations.
 */
export function chunksForAnswer(kind: SessionKind, pending: Pending, a: Answer): Buffer[] {
  if (kind === "shell") throw badRequest("shell sessions have no prompts");
  const chunks =
    pending.kind === "question"
      ? questionChunks(kind, pending, a)
      : permissionChunks(KEYSTROKES[kind], a);
  return chunks.map((c) => Buffer.from(c, "utf8"));
}

/** All of the answer's keystrokes as one buffer (chunk boundaries lost; see `chunksForAnswer`). */
export function keystrokesForAnswer(kind: SessionKind, pending: Pending, a: Answer): Buffer {
  return Buffer.concat(chunksForAnswer(kind, pending, a));
}
