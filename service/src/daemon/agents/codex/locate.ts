import { open, readFile, readdir } from "node:fs/promises";
import { basename, dirname, join } from "node:path";
import { isRecord } from "../../../util/is-record.js";

/** Bytes read per step while looking for the end of a rollout's first line. */
const CHUNK = 64 * 1024;
/** A first line longer than this is not a session_meta we can use. */
const MAX_FIRST_LINE = 4 * 1024 * 1024;
const NAME_TIME = /^rollout-(\d{4}-\d{2}-\d{2})T(\d{2})-(\d{2})-(\d{2})-/;

export interface RolloutQuery {
  threadId?: string;
  cwd?: string;
  since?: Date;
}

export interface SessionIndexEntry {
  id: string;
  threadName?: string;
  updatedAt?: string;
}

const DAY_MS = 24 * 60 * 60 * 1000;

/**
 * The first day folder that can hold a rollout started at or after `since`: Codex files a rollout
 * under its local date, which can be a day behind the UTC one.
 */
function firstDay(since: Date | undefined): number | undefined {
  if (since === undefined) return undefined;
  const utcDay = Date.UTC(since.getUTCFullYear(), since.getUTCMonth(), since.getUTCDate());
  return utcDay - DAY_MS;
}

/** A `YYYY/MM/DD` folder's date, as UTC midnight; NaN when the path is not one. */
function dayOf(dayDir: string): number {
  const monthDir = dirname(dayDir);
  const [year, month, day] = [dirname(monthDir), monthDir, dayDir].map((p) => Number(basename(p)));
  return Date.UTC(year ?? NaN, (month ?? NaN) - 1, day ?? NaN);
}

/**
 * Finds the rollout file under `sessionsDir` (`YYYY/MM/DD/rollout-<time>-<thread id>.jsonl`) for a
 * thread id, else for a working directory (and a start no earlier than `since`). Returns the
 * newest match, searching the newest days first, or undefined when nothing matches. With `since`,
 * a cwd search stops at day folders too old to hold a match, rather than read every rollout ever.
 */
export async function findRolloutFile(
  sessionsDir: string,
  q: RolloutQuery,
): Promise<string | undefined> {
  const wantCwd = q.cwd === undefined ? undefined : normalizePath(q.cwd);
  if (q.threadId === undefined && wantCwd === undefined) return undefined;
  const oldest = q.threadId === undefined ? firstDay(q.since) : undefined;
  for (const day of await dayDirs(sessionsDir)) {
    // Newest first: every folder after this one is older still.
    if (oldest !== undefined && dayOf(day) < oldest) break;
    const names = (await listDir(day)).filter(isRollout).sort().reverse();
    for (const name of names) {
      const file = join(day, name);
      if (q.threadId !== undefined) {
        if (name.endsWith(`-${q.threadId}.jsonl`)) return file;
      } else if (wantCwd !== undefined && (await matchesCwd(file, name, wantCwd, q.since))) {
        return file;
      }
    }
  }
  return undefined;
}

/** The entries of Codex's `session_index.jsonl`; malformed lines and a missing file are skipped. */
export async function readSessionIndex(indexPath: string): Promise<SessionIndexEntry[]> {
  let text: string;
  try {
    text = await readFile(indexPath, "utf8");
  } catch {
    return [];
  }
  const entries: SessionIndexEntry[] = [];
  for (const line of text.split(/\r?\n/)) {
    const value = parseJson(line);
    if (!isRecord(value) || typeof value.id !== "string") continue;
    const entry: SessionIndexEntry = { id: value.id };
    if (typeof value.thread_name === "string") entry.threadName = value.thread_name;
    if (typeof value.updated_at === "string") entry.updatedAt = value.updated_at;
    entries.push(entry);
  }
  return entries;
}

const ROLLOUT_THREAD = /-([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})\.jsonl$/i;

/**
 * Where Codex keeps the names of the conversation a rollout holds: the `session_index.jsonl` of
 * the Codex home whose `sessions/YYYY/MM/DD` folder holds it, and the thread id its file name
 * ends in. Undefined for a file outside such a folder or with no thread id in its name.
 */
export function sessionIndexFor(
  rolloutPath: string,
): { indexPath: string; threadId: string } | undefined {
  const threadId = ROLLOUT_THREAD.exec(basename(rolloutPath))?.[1];
  const day = dirname(rolloutPath);
  const sessions = dirname(dirname(dirname(day)));
  if (threadId === undefined || Number.isNaN(dayOf(day)) || basename(sessions) !== "sessions") {
    return undefined;
  }
  return { indexPath: join(dirname(sessions), "session_index.jsonl"), threadId };
}

/** The conversation's name in one `session_index.jsonl` line, if the line is about `threadId`. */
export function threadNameOf(line: unknown, threadId: string): string | undefined {
  if (!isRecord(line) || line.id !== threadId || typeof line.thread_name !== "string") {
    return undefined;
  }
  return line.thread_name;
}

function isRollout(name: string): boolean {
  return name.startsWith("rollout-") && name.endsWith(".jsonl");
}

/** Every `YYYY/MM/DD` directory under `root`, newest first. */
async function dayDirs(root: string): Promise<string[]> {
  const days: string[] = [];
  for (const year of await numericDirs(root)) {
    for (const month of await numericDirs(year)) days.push(...(await numericDirs(month)));
  }
  return days;
}

/** The subdirectories of `dir` named only by digits, newest (highest name) first. */
async function numericDirs(dir: string): Promise<string[]> {
  try {
    const entries = await readdir(dir, { withFileTypes: true });
    return entries
      .filter((e) => e.isDirectory() && /^\d+$/.test(e.name))
      .map((e) => e.name)
      .sort()
      .reverse()
      .map((name) => join(dir, name));
  } catch {
    return [];
  }
}

async function listDir(dir: string): Promise<string[]> {
  try {
    return await readdir(dir);
  } catch {
    return [];
  }
}

async function matchesCwd(
  file: string,
  name: string,
  wantCwd: string,
  since: Date | undefined,
): Promise<boolean> {
  const first = parseJson(await readFirstLine(file));
  if (!isRecord(first) || first.type !== "session_meta" || !isRecord(first.payload)) return false;
  if (typeof first.payload.cwd !== "string" || normalizePath(first.payload.cwd) !== wantCwd) {
    return false;
  }
  if (since === undefined) return true;
  const started = startTime(first, name);
  return started !== undefined && started >= since.getTime();
}

/** When a rollout started: the meta's own timestamp, else the line's, else the file name's. */
function startTime(first: Record<string, unknown>, name: string): number | undefined {
  const payload = first.payload as Record<string, unknown>;
  for (const candidate of [payload.timestamp, first.timestamp]) {
    const ms = typeof candidate === "string" ? Date.parse(candidate) : NaN;
    if (!Number.isNaN(ms)) return ms;
  }
  const m = NAME_TIME.exec(name);
  if (m === null) return undefined;
  const ms = Date.parse(`${m[1]}T${m[2]}:${m[3]}:${m[4]}Z`);
  return Number.isNaN(ms) ? undefined : ms;
}

/** The first line of a file, reading in chunks; "" when it cannot be read. */
export async function readFirstLine(file: string): Promise<string> {
  let handle;
  try {
    handle = await open(file, "r");
    const chunks: Buffer[] = [];
    let total = 0;
    for (;;) {
      const buf = Buffer.alloc(CHUNK);
      const { bytesRead } = await handle.read(buf, 0, CHUNK, total);
      if (bytesRead === 0) break;
      const chunk = buf.subarray(0, bytesRead);
      const newline = chunk.indexOf(0x0a);
      if (newline !== -1) {
        chunks.push(chunk.subarray(0, newline));
        break;
      }
      chunks.push(chunk);
      total += bytesRead;
      if (total > MAX_FIRST_LINE) return "";
    }
    return Buffer.concat(chunks).toString("utf8").replace(/\r$/, "");
  } catch {
    return "";
  } finally {
    await handle?.close().catch(() => undefined);
  }
}

function normalizePath(p: string): string {
  return p.replace(/\\/g, "/").replace(/\/+$/, "").toLowerCase();
}

function parseJson(text: string): unknown {
  try {
    return JSON.parse(text) as unknown;
  } catch {
    return undefined;
  }
}
