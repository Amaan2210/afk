import { describe, expect, it } from "vitest";
import { ClaudeBackground } from "../../../../src/daemon/agents/claude/background.js";

const AT = "2026-12-14T10:00:00.000Z";

function call(id: string, name: string, input: Record<string, unknown>) {
  return {
    type: "assistant",
    timestamp: AT,
    message: { role: "assistant", content: [{ type: "tool_use", id, name, input }] },
  };
}

function result(id: string, toolUseResult: unknown, at = AT) {
  return {
    type: "user",
    timestamp: at,
    message: {
      role: "user",
      content: [{ type: "tool_result", tool_use_id: id, content: "Command running in background" }],
    },
    toolUseResult,
  };
}

function notice(taskId: string) {
  return `<task-notification>\n<task-id>${taskId}</task-id>\n<status>completed</status>\n</task-notification>`;
}

describe("ClaudeBackground", () => {
  it("a background shell runs from its result until its notice is queued", () => {
    const bg = new ClaudeBackground();
    expect(
      bg.push(
        call("t1", "Bash", {
          command: "npm test",
          description: "Run tests",
          run_in_background: true,
        }),
      ),
    ).toBe(false);
    expect(bg.push(result("t1", { stdout: "", backgroundTaskId: "b1" }))).toBe(true);
    expect(bg.tasks).toEqual([{ id: "b1", kind: "shell", label: "Run tests", startedAt: AT }]);

    expect(bg.push({ type: "queue-operation", operation: "enqueue", content: notice("b1") })).toBe(
      true,
    );
    expect(bg.tasks).toEqual([]);
  });

  it("the notice as a user line ends it too, and a second notice changes nothing", () => {
    const bg = new ClaudeBackground();
    bg.push(call("t1", "Bash", { command: "sleep 60", run_in_background: true }));
    bg.push(result("t1", { backgroundTaskId: "b1" }));
    expect(bg.tasks.map((t) => t.label)).toEqual(["sleep 60"]);

    expect(bg.push({ type: "user", message: { role: "user", content: notice("b1") } })).toBe(true);
    expect(bg.push({ type: "user", message: { role: "user", content: notice("b1") } })).toBe(false);
  });

  it("an agent counts only once its result says it went async", () => {
    const bg = new ClaudeBackground();
    bg.push(call("t1", "Agent", { description: "Review the change", prompt: "…" }));
    bg.push(call("t2", "Agent", { description: "Look something up", prompt: "…" }));
    bg.push(result("t1", { status: "async_launched", agentId: "a1" }));
    bg.push(result("t2", { status: "completed", agentId: "a2" }));

    expect(bg.tasks).toEqual([
      { id: "a1", kind: "agent", label: "Review the change", startedAt: AT },
    ]);
  });

  it("a shell in the foreground is not a background task", () => {
    const bg = new ClaudeBackground();
    bg.push(call("t1", "Bash", { command: "ls" }));
    expect(bg.push(result("t1", { stdout: "a" }))).toBe(false);
    expect(bg.tasks).toEqual([]);
  });

  it("tasks started before the session are an earlier run's and are left out", () => {
    const bg = new ClaudeBackground("2026-12-14T11:00:00.000Z");
    bg.push(call("t1", "Bash", { command: "old", run_in_background: true }));
    bg.push(result("t1", { backgroundTaskId: "b1" }));
    bg.push(call("t2", "Bash", { command: "new", run_in_background: true }));
    bg.push(result("t2", { backgroundTaskId: "b2" }, "2026-12-14T11:05:00.000Z"));

    expect(bg.tasks.map((t) => t.id)).toEqual(["b2"]);
  });

  it("a shell Claude stops itself ends with the stop call's result", () => {
    const bg = new ClaudeBackground();
    bg.push(call("t1", "Bash", { command: "npx tsx src/index.ts", run_in_background: true }));
    bg.push(result("t1", { backgroundTaskId: "b1" }));
    bg.push(call("t2", "Bash", { command: "npm run dev", run_in_background: true }));
    bg.push(result("t2", { backgroundTaskId: "b2" }));

    bg.push(call("t3", "TaskStop", { task_id: "b1" }));
    expect(bg.push(result("t3", { message: "Successfully stopped task: b1", task_id: "b1" }))).toBe(
      true,
    );
    expect(bg.tasks.map((t) => t.id)).toEqual(["b2"]);

    bg.push(call("t4", "KillShell", { shell_id: "b2" }));
    expect(bg.push(result("t4", { message: "Successfully killed shell: b2" }))).toBe(true);
    expect(bg.tasks).toEqual([]);
  });

  it("a stop call that fails leaves the task running", () => {
    const bg = new ClaudeBackground();
    bg.push(call("t1", "Bash", { command: "sleep 600", run_in_background: true }));
    bg.push(result("t1", { backgroundTaskId: "b1" }));
    bg.push(call("t2", "TaskStop", { task_id: "b1" }));
    const failed = result("t2", "Error: no such task");
    failed.message.content[0] = { ...failed.message.content[0], is_error: true } as never;

    expect(bg.push(failed)).toBe(false);
    expect(bg.tasks.map((t) => t.id)).toEqual(["b1"]);
  });

  it("a shell moved to the background when it timed out counts too", () => {
    const bg = new ClaudeBackground();
    bg.push(call("t1", "Bash", { command: "npm run build", description: "Build" }));
    expect(bg.push(result("t1", { stdout: "", backgroundTaskId: "b1" }))).toBe(true);
    expect(bg.tasks).toEqual([{ id: "b1", kind: "shell", label: "Build", startedAt: AT }]);
  });

  it("never throws on odd lines", () => {
    const bg = new ClaudeBackground();
    for (const line of [null, 1, "x", {}, { type: "user" }, { type: "queue-operation" }]) {
      expect(bg.push(line)).toBe(false);
    }
  });
});
