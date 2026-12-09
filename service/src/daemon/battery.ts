import { createRequire } from "node:module";
import type { Battery } from "../protocol/index.js";

/** Reads the laptop's battery; undefined when there is none or it cannot be read. */
export type ReadBattery = () => Battery | undefined;

interface SystemPowerStatus {
  ACLineStatus: number;
  BatteryFlag: number;
  BatteryLifePercent: number;
}

const AC_ONLINE = 1;
const FLAG_CHARGING = 8;
const FLAG_NO_BATTERY = 128;
const FLAG_UNKNOWN = 255;
const PERCENT_UNKNOWN = 255;

/** The battery from a Windows SYSTEM_POWER_STATUS; undefined for no battery or unknown values. */
export function batteryFromStatus(status: SystemPowerStatus): Battery | undefined {
  const { ACLineStatus, BatteryFlag, BatteryLifePercent } = status;
  if (BatteryFlag === FLAG_UNKNOWN || (BatteryFlag & FLAG_NO_BATTERY) !== 0) return undefined;
  if (BatteryLifePercent === PERCENT_UNKNOWN) return undefined;
  return {
    percent: BatteryLifePercent,
    pluggedIn: ACLineStatus === AC_ONLINE,
    charging: (BatteryFlag & FLAG_CHARGING) !== 0,
  };
}

/**
 * Reads the battery through kernel32 GetSystemPowerStatus on Windows; elsewhere, or when the call
 * fails, it reads nothing. koffi is loaded lazily, as in power-request.ts.
 */
export function createBatteryReader(platform: NodeJS.Platform = process.platform): ReadBattery {
  if (platform !== "win32") return () => undefined;
  let fn: ((out: Partial<SystemPowerStatus>) => number) | undefined;
  return () => {
    try {
      if (!fn) {
        const koffi = createRequire(import.meta.url)("koffi") as typeof import("koffi");
        const status = koffi.struct("SYSTEM_POWER_STATUS", {
          ACLineStatus: "uint8",
          BatteryFlag: "uint8",
          BatteryLifePercent: "uint8",
          SystemStatusFlag: "uint8",
          BatteryLifeTime: "uint32",
          BatteryFullLifeTime: "uint32",
        });
        fn = koffi
          .load("kernel32.dll")
          .func("__stdcall", "GetSystemPowerStatus", "int", [koffi.out(koffi.pointer(status))]);
      }
      const out: Partial<SystemPowerStatus> = {};
      if (fn(out) === 0) return undefined;
      return batteryFromStatus(out as SystemPowerStatus);
    } catch {
      return undefined;
    }
  };
}
