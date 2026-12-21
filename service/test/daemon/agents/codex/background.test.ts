import { CodexShells } from "../../../../src/daemon/agents/codex/background.js";

const T = "2026-10-31T10:00:05.000Z";
const cell = (callId: string, input: string) => ({
  timestamp: T,
  type: "response_item",
  payload: { type: "custom_tool_call", name: "exec", call_id: callId, input },
});
const cellOutput = (callId: string, ...chunks: object[]) => ({
  timestamp: T,
  type: "response_item",
  payload: {
    type: "custom_tool_call_output",
    call_id: callId,
    output: [
      { type: "input_text", text: "Script completed\nWall time 5.6 seconds\nOutput:\n" },
      ...chunks.map((c) => ({ type: "input_text", text: JSON.stringify(c) })),
    ],
  },
});
const completed = (processId: string) => ({
  timestamp: T,
  type: "event_msg",
  payload: {
    type: "item_completed",
    item: { type: "CommandExecution", process_id: processId, status: "completed" },
  },
});

describe("CodexShells", () => {
  it("a command still running when its cell returns is listed until Codex reports it done", () => {
    const s = new CodexShells();
    s.push(
      cell(
        "c1",
        'text(await tools.exec_command({cmd:"node run-all.mjs --watch","yield_time_ms":5000}))',
      ),
    );
    expect(s.push(cellOutput("c1", { chunk_id: "a", session_id: 84765, output: "Starting" }))).toBe(
      true,
    );
    expect(s.tasks).toEqual([
      { id: "84765", kind: "shell", label: "node run-all.mjs --watch", startedAt: T },
    ]);
    // Polling it again changes nothing.
    expect(s.push(cellOutput("c2", { chunk_id: "b", session_id: 84765, output: "Saved" }))).toBe(
      false,
    );
    expect(s.push(completed("84765"))).toBe(true);
    expect(s.tasks).toEqual([]);
  });

  it("names each command a cell starts, in order", () => {
    const s = new CodexShells();
    s.push(
      cell(
        "c1",
        'text(await tools.exec_command({cmd:"npm test"})); text(await tools.exec_command({cmd:"npm run dev"}))',
      ),
    );
    s.push(
      cellOutput("c1", { session_id: 1, exit_code: 0, output: "" }, { session_id: 2, output: "" }),
    );
    expect(s.tasks.map((t) => t.label)).toEqual(["npm run dev"]);
  });

  it("a chunk with an exit code is a command that ended", () => {
    const s = new CodexShells();
    s.push(cellOutput("c1", { session_id: 5, output: "" }));
    expect(s.tasks.map((t) => t.label)).toEqual(["Command 5"]);
    expect(s.push(cellOutput("c2", { session_id: 5, exit_code: 0, output: "done" }))).toBe(true);
    expect(s.tasks).toEqual([]);
  });

  it("commands that finish within the call, and other completions, list nothing", () => {
    const s = new CodexShells();
    expect(s.push(cellOutput("c1", { chunk_id: "a", exit_code: 0, output: "ok" }))).toBe(false);
    expect(s.push(completed("999"))).toBe(false);
    expect(s.push("junk")).toBe(false);
  });

  it("takes a function call's cmd as the label", () => {
    const s = new CodexShells();
    s.push({
      timestamp: T,
      type: "response_item",
      payload: {
        type: "function_call",
        name: "exec_command",
        call_id: "f",
        arguments: '{"cmd":"npm run dev"}',
      },
    });
    s.push({
      timestamp: T,
      type: "response_item",
      payload: {
        type: "function_call_output",
        call_id: "f",
        output: '{"session_id":7,"output":""}',
      },
    });
    expect(s.tasks.map((t) => t.label)).toEqual(["npm run dev"]);
  });

  it("ignores commands started before the session (an older run of a resumed conversation)", () => {
    const s = new CodexShells("2026-10-31T11:00:00.000Z");
    expect(s.push(cellOutput("c1", { session_id: 5, output: "" }))).toBe(false);
    expect(s.tasks).toEqual([]);
  });
});
