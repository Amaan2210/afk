import { readFileSync } from "node:fs";
import { join } from "node:path";
import { startHarness, type Harness } from "./harness.js";

let h: Harness;

beforeEach(async () => {
  h = await startHarness();
});

afterEach(async () => {
  await h.stop();
});

describe("upload", () => {
  it("upload.begin → upload.ready; upload.chunk → upload.received, the last one completes it", async () => {
    const { session } = await h.session("claude");
    const c = await h.client();
    c.send({ type: "upload.begin", id: "u1", sessionId: session.id, name: "shot.png", size: 5 });
    const ready = await c.next("upload.ready");
    expect(ready.id).toBe("u1");
    expect(ready.path).toBe(join(h.dir, "sessions", session.id, "uploads", "shot.png"));

    const chunk = (id: string, offset: number, text: string) =>
      c.send({
        type: "upload.chunk",
        id,
        uploadId: ready.uploadId,
        offset,
        data: Buffer.from(text).toString("base64"),
      });
    chunk("u2", 0, "hel");
    expect(await c.next("upload.received", (f) => f.id === "u2")).toMatchObject({ received: 3 });
    chunk("u3", 3, "lo");
    expect(await c.next("upload.received", (f) => f.id === "u3")).toMatchObject({ received: 5 });
    expect(readFileSync(ready.path, "utf8")).toBe("hello");
  });

  it("refuses an unknown session, an unknown upload and a file over 50 MB", async () => {
    const { session } = await h.session("claude");
    const c = await h.client();
    expect(
      await c.request({ type: "upload.begin", sessionId: "s_nope", name: "a", size: 1 }),
    ).toMatchObject({ type: "error", code: "not_found" });
    expect(
      await c.request({ type: "upload.chunk", uploadId: "u_nope", offset: 0, data: "" }),
    ).toMatchObject({ type: "error", code: "not_found" });
    expect(
      await c.request({
        type: "upload.begin",
        sessionId: session.id,
        name: "big",
        size: 51 * 1024 * 1024,
      }),
    ).toMatchObject({ type: "error", code: "bad_request" });
  });
});
