import { mkdir, mkdtemp, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { frontMatter, listCommands, type CommandDirs } from "../../src/daemon/commands.js";

let root: string;
let dirs: CommandDirs;
let cwd: string;

async function put(file: string, text: string): Promise<void> {
  await mkdir(join(file, ".."), { recursive: true });
  await writeFile(file, text, "utf8");
}

beforeEach(async () => {
  root = await mkdtemp(join(tmpdir(), "afk-commands-"));
  dirs = { claudeDir: join(root, "claude"), codexDir: join(root, "codex") };
  cwd = join(root, "project");
  await mkdir(cwd, { recursive: true });
});

afterEach(async () => {
  await rm(root, { recursive: true, force: true });
});

describe("listCommands", () => {
  it("lists Claude's built-ins with nothing else installed", async () => {
    const names = (await listCommands("claude", cwd, dirs)).map((c) => c.name);
    expect(names).toContain("clear");
    expect(names).toContain("model");
    expect(names).toEqual([...names].sort((a, b) => a.localeCompare(b)));
  });

  it("adds the user's and the project's commands and skills", async () => {
    await put(join(dirs.claudeDir, "commands", "deploy.md"), "---\ndescription: Ship it\n---\nGo");
    await put(join(dirs.claudeDir, "commands", "frontend", "test.md"), "# Run the tests\n");
    await put(join(dirs.claudeDir, "skills", "pdf", "SKILL.md"), "---\nname: pdf\n---\n");
    await put(join(dirs.claudeDir, "skills", ".trash", "old", "SKILL.md"), "x");
    await put(join(cwd, ".claude", "commands", "local.md"), "Local one");
    await put(
      join(cwd, ".claude", "skills", "docs", "SKILL.md"),
      "---\ndescription: >\n  Writes docs\n  for you\n---\n",
    );

    const found = await listCommands("claude", cwd, dirs);
    const byName = Object.fromEntries(found.map((c) => [c.name, c.description]));
    expect(byName).toMatchObject({
      deploy: "Ship it",
      "frontend:test": "Run the tests",
      local: "Local one",
      docs: "Writes docs for you",
    });
    expect("pdf" in byName).toBe(true);
    expect(Object.keys(byName).some((n) => n.includes("trash") || n === "old")).toBe(false);
  });

  it("adds enabled plugins installed for everyone or for this folder, under their own name", async () => {
    const plugin = (name: string) => join(root, "plugins", name);
    await put(join(plugin("a"), ".claude-plugin", "plugin.json"), '{"name":"alpha"}');
    await put(join(plugin("a"), "commands", "go.md"), "Go");
    await put(join(plugin("b"), "skills", "draw", "SKILL.md"), "Draw");
    await put(join(plugin("c"), "commands", "off.md"), "Off");
    await put(join(plugin("d"), "commands", "elsewhere.md"), "Elsewhere");
    await put(
      join(dirs.claudeDir, "plugins", "installed_plugins.json"),
      JSON.stringify({
        version: 2,
        plugins: {
          "a@m": [{ scope: "user", installPath: plugin("a") }],
          "beta@m": [{ scope: "local", projectPath: cwd.toUpperCase(), installPath: plugin("b") }],
          "c@m": [{ scope: "user", installPath: plugin("c") }],
          "d@m": [{ scope: "local", projectPath: join(root, "other"), installPath: plugin("d") }],
        },
      }),
    );
    await put(join(cwd, ".claude", "settings.json"), '{"enabledPlugins":{"c@m":false}}');

    const names = (await listCommands("claude", cwd, dirs)).map((c) => c.name);
    expect(names).toContain("alpha:go");
    expect(names).toContain("beta:draw");
    expect(names.some((n) => n.startsWith("c:") || n.startsWith("d:"))).toBe(false);
  });

  it("lists Codex's built-ins and the user's prompts, and nothing for a shell", async () => {
    await put(join(dirs.codexDir, "prompts", "fix.md"), "Fix it");
    const names = (await listCommands("codex", cwd, dirs)).map((c) => c.name);
    expect(names).toContain("model");
    expect(names).toContain("prompts:fix");
    expect(await listCommands("shell", cwd, dirs)).toEqual([]);
  });
});

describe("frontMatter", () => {
  it("reads quoted values and leaves text without front matter alone", () => {
    expect(frontMatter("---\nname: 'x'\ndescription: \"y\"\n---\nbody")).toEqual({
      name: "x",
      description: "y",
      body: "body",
    });
    expect(frontMatter("no front matter")).toEqual({ body: "no front matter" });
  });
});
