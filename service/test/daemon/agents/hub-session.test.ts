import { HubSession } from "../../../src/daemon/agents/hub-session.js";
import type { ChatEvent } from "../../../src/protocol/index.js";

const at = "2026-12-15T10:00:00.000Z";
const event = (id: string, text = id): ChatEvent => ({
  id,
  threadId: "main",
  at,
  kind: "assistant",
  text,
});

describe("HubSession pages", () => {
  const session = (): HubSession => {
    const s = new HubSession();
    for (const id of ["a", "b", "c", "d", "e"]) s.upsert("main", event(id));
    return s;
  };

  it("gives the latest events and where they start, then the ones before", () => {
    const s = session();
    expect(s.page("main", 2)).toEqual({ events: [event("d"), event("e")], start: 3 });
    expect(s.page("main", 2, 3)).toEqual({ events: [event("b"), event("c")], start: 1 });
    expect(s.page("main", 2, 1)).toEqual({ events: [event("a")], start: 0 });
    expect(s.page("main", 9, 99).events).toHaveLength(5);
    expect(s.page("other", 2)).toEqual({ events: [], start: 0 });
  });

  it("keeps an updated event where it stood, and says where", () => {
    const s = session();
    expect(s.upsert("main", event("b", "newer"))).toBe(1);
    expect(s.upsert("main", event("f"))).toBe(5);
    expect(s.history("main").map((e) => e.text)).toEqual(["a", "newer", "c", "d", "e", "f"]);
    expect(s.find("main", "b")?.text).toBe("newer");
  });

  it("starts positions over when a thread is cleared", () => {
    const s = session();
    s.clear("main");
    expect(s.upsert("main", event("x"))).toBe(0);
    expect(s.find("main", "a")).toBeUndefined();
  });
});
