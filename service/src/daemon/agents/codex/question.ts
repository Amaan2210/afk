import type { Pending, QuestionItem } from "../../../protocol/index.js";
import { isRecord } from "../../../util/is-record.js";
import { optionFrom } from "../claude/question.js";

type QuestionPending = Extract<Pending, { kind: "question" }>;

/**
 * Codex's question tools. `request_user_input` (Plan mode) waits for the answers and returns them
 * as its output; `request_user_input_async` returns at once, and each answer comes later as a user
 * message of its own (see `questionRepliesOf`).
 */
export const QUESTION_TOOLS = new Set(["request_user_input", "request_user_input_async"]);
export const ASYNC_QUESTION_TOOL = "request_user_input_async";

const REPLY =
  /^\s*<send_user_message_question_reply>\s*([\s\S]*?)\s*<\/send_user_message_question_reply>\s*$/;

/**
 * The pending question of a Codex question call (its first question, the rest in `more`), or
 * undefined when its arguments are not well formed. Codex names a question `question` (Plan mode)
 * or `title` (async), and lists options as objects or as plain labels.
 */
export function codexQuestionFrom(callId: string, args: unknown): QuestionPending | undefined {
  const input = typeof args === "string" ? parseJson(args) : args;
  if (!isRecord(input) || !Array.isArray(input.questions)) return undefined;
  const items = input.questions.map(itemFrom);
  if (items.length === 0 || items.some((item) => item === undefined)) return undefined;
  const [first, ...more] = items as QuestionItem[];
  return {
    kind: "question",
    id: callId,
    ...(first as QuestionItem),
    ...(more.length > 0 && { more }),
  };
}

function itemFrom(question: unknown): QuestionItem | undefined {
  if (!isRecord(question)) return undefined;
  const text = typeof question.question === "string" ? question.question : question.title;
  if (typeof text !== "string") return undefined;
  const options = Array.isArray(question.options) ? question.options : [];
  return {
    ...(typeof question.header === "string" &&
      question.header !== "" && { header: question.header }),
    text,
    multiSelect: false,
    allowsText: true, // Codex always offers "Other"
    options: options.flatMap((option) => optionFrom(option)),
  };
}

export interface QuestionReply {
  callId: string;
  /** Which question of the call it answers, counted from 0. */
  index: number;
  answer: string;
}

/**
 * The answers in a user message Codex writes for an async question, or undefined when the text is
 * not such a message. Each names its question by `questionItemId`, a JSON list of the tool, the
 * call id and the question's index.
 */
export function questionRepliesOf(text: string): QuestionReply[] | undefined {
  const body = REPLY.exec(text)?.[1];
  if (body === undefined) return undefined;
  const list = parseJson(body);
  if (!Array.isArray(list)) return [];
  return list.flatMap((entry): QuestionReply[] => {
    if (!isRecord(entry) || typeof entry.questionItemId !== "string") return [];
    const item = parseJson(entry.questionItemId);
    if (!Array.isArray(item)) return [];
    const [, callId, index] = item as unknown[];
    if (typeof callId !== "string" || typeof index !== "number") return [];
    const answer = typeof entry.answer === "string" ? entry.answer : "";
    return [{ callId, index, answer }];
  });
}

function parseJson(text: string): unknown {
  try {
    return JSON.parse(text) as unknown;
  } catch {
    return undefined;
  }
}
