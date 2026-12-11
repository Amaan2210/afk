import { mkdtempSync, readdirSync, readFileSync, writeFileSync } from "node:fs";
import { rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { cleanName, UPLOAD_MAX_BYTES, Uploads } from "../../src/daemon/uploads.js";

let dir: string;
let uploads: Uploads;

beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "afk-up-"));
  uploads = new Uploads();
});

afterEach(async () => {
  await uploads.dispose();
  await rm(dir, { recursive: true, force: true });
});

describe("cleanName", () => {
  it("keeps a plain name and drops folders and characters Windows refuses", () => {
    expect(cleanName("photo.jpg")).toBe("photo.jpg");
    expect(cleanName("..\\..\\evil.txt")).toBe("evil.txt");
    expect(cleanName("a/b/c:d?.png")).toBe("c_d_.png");
    expect(cleanName("notes. ")).toBe("notes");
  });

  it("never gives an empty, dot-only or device name, and cuts a long one keeping its extension", () => {
    expect(cleanName("")).toBe("file");
    expect(cleanName("..")).toBe("file");
    expect(cleanName("CON.txt")).toBe("_CON.txt");
    const long = cleanName(`${"x".repeat(300)}.jpeg`);
    expect(long).toHaveLength(120);
    expect(long.endsWith(".jpeg")).toBe(true);
  });
});

describe("Uploads", () => {
  it("writes the chunks in order and shows the file under its name once complete", async () => {
    const { uploadId, path } = await uploads.begin(dir, "a.txt", 6);
    expect(path).toBe(join(dir, "a.txt"));
    expect(await uploads.chunk(uploadId, 0, Buffer.from("abc"))).toEqual({ received: 3 });
    expect(readdirSync(dir)).toEqual(["a.txt.part"]);
    expect(await uploads.chunk(uploadId, 3, Buffer.from("def"))).toEqual({ received: 6 });
    expect(readdirSync(dir)).toEqual(["a.txt"]);
    expect(readFileSync(path, "utf8")).toBe("abcdef");
    await expect(uploads.chunk(uploadId, 6, Buffer.from("x"))).rejects.toThrow(/no upload/);
  });

  it("numbers a name already taken, on disk or by an upload in progress", async () => {
    writeFileSync(join(dir, "p.jpg"), "old");
    const a = await uploads.begin(dir, "p.jpg", 1);
    const b = await uploads.begin(dir, "P.JPG", 1);
    expect(a.path).toBe(join(dir, "p (2).jpg"));
    // Names differing only in case are one file on Windows, where AFK runs, and two elsewhere.
    const caseBlind = process.platform === "win32" || process.platform === "darwin";
    expect(b.path).toBe(join(dir, caseBlind ? "P (3).JPG" : "P.JPG"));
  });

  it("two uploads of one name begun together get different paths", async () => {
    const [a, b] = await Promise.all([
      uploads.begin(dir, "same.txt", 1),
      uploads.begin(dir, "same.txt", 1),
    ]);
    expect(a.path).not.toBe(b.path);
  });

  it("an empty file is complete at once", async () => {
    const { path } = await uploads.begin(dir, "empty.txt", 0);
    expect(readFileSync(path, "utf8")).toBe("");
  });

  it("refuses a file over the limit, a wrong offset and more bytes than announced", async () => {
    await expect(uploads.begin(dir, "big.bin", UPLOAD_MAX_BYTES + 1)).rejects.toThrow(/50 MB/);
    const { uploadId } = await uploads.begin(dir, "x.bin", 4);
    await expect(uploads.chunk(uploadId, 2, Buffer.from("ab"))).rejects.toThrow(/offset 0/);
    await expect(uploads.chunk(uploadId, 0, Buffer.from("abcde"))).rejects.toThrow(/announced/);
    // Too many bytes drop the upload and its partial file.
    expect(readdirSync(dir)).toEqual([]);
  });

  it("cancel drops the partial file; an unknown id is ignored", async () => {
    const { uploadId } = await uploads.begin(dir, "x.bin", 4);
    await uploads.chunk(uploadId, 0, Buffer.from("ab"));
    await uploads.cancel(uploadId);
    await uploads.cancel("u_nope");
    expect(readdirSync(dir)).toEqual([]);
  });

  it("drops an upload that gets no chunk for a while", async () => {
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
    try {
      const idle = new Uploads({ idleMs: 1000 });
      const { uploadId } = await idle.begin(dir, "x.bin", 4);
      vi.advanceTimersByTime(1001);
      vi.useRealTimers();
      await vi.waitFor(() => expect(readdirSync(dir)).toEqual([]));
      await expect(idle.chunk(uploadId, 0, Buffer.from("a"))).rejects.toThrow(/no upload/);
    } finally {
      vi.useRealTimers();
    }
  });
});
