import { EventEmitter } from "node:events";
import os from "node:os";
import type { Battery, Stats } from "../protocol/index.js";
import { createBatteryReader, type ReadBattery } from "./battery.js";

interface StatsSamplerOpts {
  intervalMs?: number;
  os?: Pick<typeof os, "freemem" | "totalmem" | "cpus">;
  now?: () => Date;
  readBattery?: ReadBattery;
  /** How often the battery is read; samples in between repeat the last reading. */
  batteryEveryMs?: number;
}

interface CpuTotals {
  idle: number;
  total: number;
}

function totals(cpus: os.CpuInfo[]): CpuTotals {
  let idle = 0;
  let total = 0;
  for (const { times } of cpus) {
    idle += times.idle;
    total += times.user + times.nice + times.sys + times.idle + times.irq;
  }
  return { idle, total };
}

/** Samples laptop RAM, CPU and battery; emits "sample" (Stats) every interval while started. */
export class StatsSampler extends EventEmitter {
  private readonly intervalMs: number;
  private readonly os: Pick<typeof os, "freemem" | "totalmem" | "cpus">;
  private readonly now: () => Date;
  private readonly readBattery: ReadBattery;
  private readonly batteryEveryMs: number;
  private battery: { value: Battery | undefined; at: number } | undefined;
  private timer: NodeJS.Timeout | undefined;
  private prev: CpuTotals | undefined;

  constructor(opts: StatsSamplerOpts = {}) {
    super();
    this.intervalMs = opts.intervalMs ?? 5000;
    this.os = opts.os ?? os;
    this.now = opts.now ?? (() => new Date());
    this.readBattery = opts.readBattery ?? createBatteryReader();
    this.batteryEveryMs = opts.batteryEveryMs ?? 60_000;
  }

  start(getKeepAwake: () => boolean = () => false): void {
    if (this.timer) return;
    this.timer = setInterval(
      () => this.emit("sample", this.current(getKeepAwake())),
      this.intervalMs,
    );
    this.timer.unref();
  }

  stop(): void {
    if (!this.timer) return;
    clearInterval(this.timer);
    this.timer = undefined;
  }

  current(keepAwakeActive: boolean): Stats {
    const totalmem = this.os.totalmem();
    const now = this.now();
    const stats: Stats = {
      at: now.toISOString(),
      ramUsedBytes: totalmem - this.os.freemem(),
      ramTotalBytes: totalmem,
      cpuPercent: this.cpuPercent(),
      keepAwakeActive,
    };
    const battery = this.batteryAt(now.getTime());
    if (battery) stats.battery = battery;
    return stats;
  }

  private batteryAt(now: number): Battery | undefined {
    if (!this.battery || now - this.battery.at >= this.batteryEveryMs) {
      this.battery = { value: this.readBattery(), at: now };
    }
    return this.battery.value;
  }

  private cpuPercent(): number {
    const cur = totals(this.os.cpus());
    const prev = this.prev ?? { idle: 0, total: 0 };
    this.prev = cur;
    const total = cur.total - prev.total;
    if (total <= 0) return 0;
    const busy = (1 - (cur.idle - prev.idle) / total) * 100;
    return Math.round(Math.min(100, Math.max(0, busy)) * 10) / 10;
  }
}
