import { EventEmitter } from "node:events";
import { readdir } from "node:fs/promises";
import { join } from "node:path";
import { isRecord } from "../../../util/is-record.js";
import { readFirstLine } from "./locate.js";

const DEFAULT_POLL_MS = 1000;
const DAY_MS = 24 * 60 * 60 * 1000;

/** A sub-agent's rollout, as its first line describes it. */
export interface CodexChild {
  path: string;
  threadId: string;
  /** Where it sits in the agent tree, such as `/root/planning`: what `spawn_agent` returned. */
  agentPath?: string;
  /** The name Codex gave it, such as "Halley". */
  nickname?: string;
}

export interface CodexSubagentWatcherEvents {
  /** A sub-agent of the watched thread, seen for the first time. */
  child: [child: CodexChild];
}

/**
 * The sub-agent a rollout's first line (its `session_meta`) describes, when its parent is
 * `parentThreadId`; undefined otherwise.
 */
export function childOf(
  line: unknown,
  path: string,
  parentThreadId: string,
): CodexChild | undefined {
  if (!isRecord(line) || line.type !== "session_meta" || !isRecord(line.payload)) return undefined;
  const meta = line.payload;
  const spawn =
    isRecord(meta.source) && isRecord(meta.source.subagent)
      ? meta.source.subagent.thread_spawn
      : undefined;
  if (!isRecord(spawn) || spawn.parent_thread_id !== parentThreadId) return undefined;
  if (typeof meta.id !== "string") return undefined;
  return {
    path,
    threadId: meta.id,
    ...(typeof spawn.agent_path === "string" && { agentPath: spawn.agent_path }),
    ...(typeof spawn.agent_nickname === "string" && { nickname: spawn.agent_nickname }),
  };
}

/**
 * Polls Codex's day folders (`sessions/YYYY/MM/DD`, from the day before `since` to today) for the
 * rollouts of a thread's sub-agents. Codex writes each sub-agent to a rollout of its own, whose
 * first line names the thread that spawned it. A file whose first line is not complete yet is
 * read again on a later poll.
 */
export class CodexSubagentWatcher extends EventEmitter<CodexSubagentWatcherEvents> {
  private readonly seen = new Set<string>();
  private running = false;
  private timer: NodeJS.Timeout | undefined;

  constructor(
    private readonly sessionsDir: string,
    private readonly parentThreadId: string,
    private readonly since: Date,
    private readonly pollMs: () => number = () => DEFAULT_POLL_MS,
    private readonly now: () => Date = () => new Date(),
  ) {
    super();
  }

  start(): void {
    if (this.running) return;
    this.running = true;
    this.schedule(0);
  }

  stop(): void {
    this.running = false;
    clearTimeout(this.timer);
    this.timer = undefined;
  }

  private schedule(delayMs: number): void {
    this.timer = setTimeout(() => {
      void this.poll().finally(() => {
        if (this.running) this.schedule(this.pollMs());
      });
    }, delayMs);
    this.timer.unref();
  }

  private async poll(): Promise<void> {
    for (const day of this.days()) {
      let names: string[];
      try {
        names = await readdir(day);
      } catch {
        continue;
      }
      for (const name of names) {
        if (!this.running) return;
        if (!name.startsWith("rollout-") || !name.endsWith(".jsonl") || this.seen.has(name))
          continue;
        if (name.includes(this.parentThreadId)) {
          this.seen.add(name);
          continue;
        }
        const path = join(day, name);
        const first = parseJson(await readFirstLine(path));
        if (first === undefined) continue; // still being written
        this.seen.add(name);
        const child = childOf(first, path, this.parentThreadId);
        if (child !== undefined) this.emit("child", child);
      }
    }
  }

  /** The local-date folders a sub-agent of a thread started at `since` can be filed under. */
  private days(): string[] {
    const out: string[] = [];
    const end = this.now().getTime();
    for (let t = this.since.getTime() - DAY_MS; t <= end + DAY_MS; t += DAY_MS) {
      const d = new Date(t);
      const folder = join(
        this.sessionsDir,
        String(d.getFullYear()),
        String(d.getMonth() + 1).padStart(2, "0"),
        String(d.getDate()).padStart(2, "0"),
      );
      if (!out.includes(folder)) out.push(folder);
    }
    return out;
  }
}

function parseJson(text: string): unknown {
  if (text === "") return undefined;
  try {
    return JSON.parse(text) as unknown;
  } catch {
    return undefined;
  }
}
