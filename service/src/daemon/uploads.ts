import { randomBytes } from "node:crypto";
import { mkdir, open, rename, rm, stat, type FileHandle } from "node:fs/promises";
import path from "node:path";
import { badRequest, notFound } from "./ws/errors.js";

/** The largest file the phone may send. */
export const UPLOAD_MAX_BYTES = 50 * 1024 * 1024;

/** An upload with no chunk for this long is dropped: its phone went away. */
const IDLE_MS = 2 * 60_000;

/** The longest file name kept, extension included. */
const NAME_MAX = 120;

/** Names Windows keeps for devices, which no file may take. */
const RESERVED = /^(con|prn|aux|nul|com\d|lpt\d)(\..*)?$/i;

const PART = ".part";

interface Upload {
  id: string;
  /** Where the file goes once complete; until then it is written to `path + PART`. */
  path: string;
  size: number;
  received: number;
  file: FileHandle;
  /** A chunk is being written; the phone waits for each reply, so a second one is a fault. */
  busy: boolean;
  timer: NodeJS.Timeout;
}

/** A file name from the phone made safe to write here: no folders, no characters Windows refuses. */
export function cleanName(name: string): string {
  let s = (name.split(/[\\/]/).pop() ?? "")
    // eslint-disable-next-line no-control-regex
    .replace(/[<>:"|?*\u0000-\u001f]/g, "_")
    .trim()
    .replace(/[. ]+$/, "");
  if (RESERVED.test(s)) s = `_${s}`;
  if (s === "" || /^\.+$/.test(s)) s = "file";
  if (s.length > NAME_MAX) {
    const ext = path.extname(s).slice(0, 20);
    s = s.slice(0, NAME_MAX - ext.length) + ext;
  }
  return s;
}

async function exists(file: string): Promise<boolean> {
  return stat(file).then(
    () => true,
    () => false,
  );
}

/**
 * Files sent from the phone, written into a session's uploads folder one chunk at a time. A file
 * shows under its own name only once complete; a name already taken gets a number, `photo (2).jpg`.
 */
export class Uploads {
  private readonly uploads = new Map<string, Upload>();
  /** Final paths of uploads in progress, lower-cased, so two at once never pick the same name. */
  private readonly taken = new Set<string>();
  private readonly idleMs: number;

  constructor(opts: { idleMs?: number } = {}) {
    this.idleMs = opts.idleMs ?? IDLE_MS;
  }

  /** Starts an upload of `size` bytes named `name` into `dir`; an empty file is complete at once. */
  async begin(
    dir: string,
    name: string,
    size: number,
  ): Promise<{ uploadId: string; path: string }> {
    if (size > UPLOAD_MAX_BYTES) {
      throw badRequest(`the file is larger than ${UPLOAD_MAX_BYTES / 1024 / 1024} MB`);
    }
    await mkdir(dir, { recursive: true });
    const target = await this.reservePath(dir, cleanName(name));
    const key = target.toLowerCase();
    try {
      const file = await open(size === 0 ? target : target + PART, "w");
      if (size === 0) {
        await file.close();
        return { uploadId: newUploadId(), path: target };
      }
      const id = newUploadId();
      const timer = setTimeout(() => void this.cancel(id), this.idleMs).unref();
      this.uploads.set(id, { id, path: target, size, received: 0, file, busy: false, timer });
      return { uploadId: id, path: target };
    } catch (err) {
      this.taken.delete(key);
      throw err;
    } finally {
      if (size === 0) this.taken.delete(key);
    }
  }

  /** Writes the next chunk, which must start where the last one ended; the last one completes it. */
  async chunk(uploadId: string, offset: number, data: Buffer): Promise<{ received: number }> {
    const u = this.uploads.get(uploadId);
    if (u === undefined) throw notFound(`no upload ${uploadId}`);
    if (u.busy) throw badRequest("the previous chunk is still being written");
    if (offset !== u.received) throw badRequest(`expected offset ${u.received}, got ${offset}`);
    if (u.received + data.length > u.size) {
      await this.cancel(uploadId);
      throw badRequest("more bytes than announced");
    }
    u.busy = true;
    try {
      await u.file.write(data, 0, data.length, offset);
      u.received += data.length;
      u.timer.refresh();
      if (u.received === u.size) await this.complete(u);
      return { received: u.received };
    } catch (err) {
      await this.cancel(uploadId);
      throw err;
    } finally {
      u.busy = false;
    }
  }

  /** Drops an unfinished upload and its partial file; an unknown id is ignored. */
  async cancel(uploadId: string): Promise<void> {
    const u = this.uploads.get(uploadId);
    if (u === undefined) return;
    this.forget(u);
    await u.file.close().catch(() => undefined);
    await rm(u.path + PART, { force: true }).catch(() => undefined);
  }

  /** Drops every unfinished upload, when the daemon stops. */
  async dispose(): Promise<void> {
    await Promise.all([...this.uploads.keys()].map((id) => this.cancel(id)));
  }

  private async complete(u: Upload): Promise<void> {
    this.forget(u);
    await u.file.close();
    await rename(u.path + PART, u.path);
  }

  private forget(u: Upload): void {
    clearTimeout(u.timer);
    this.uploads.delete(u.id);
    this.taken.delete(u.path.toLowerCase());
  }

  /** A free path for `name` in `dir`, marked taken before anything else can look. */
  private async reservePath(dir: string, name: string): Promise<string> {
    const ext = path.extname(name);
    const stem = name.slice(0, name.length - ext.length);
    for (let n = 1; ; n += 1) {
      const candidate = path.join(dir, n === 1 ? name : `${stem} (${n})${ext}`);
      const key = candidate.toLowerCase();
      if (this.taken.has(key) || (await exists(candidate)) || (await exists(candidate + PART))) {
        continue;
      }
      // Checked again after the awaits, then taken with none in between.
      if (this.taken.has(key)) continue;
      this.taken.add(key);
      return candidate;
    }
  }
}

function newUploadId(): string {
  return `u_${randomBytes(8).toString("hex")}`;
}
