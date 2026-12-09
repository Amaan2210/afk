import { describe, expect, it } from "vitest";
import { batteryFromStatus, createBatteryReader } from "../../src/daemon/battery.js";

describe("batteryFromStatus", () => {
  it("reads percent, mains power and charging", () =>
    expect(batteryFromStatus({ ACLineStatus: 1, BatteryFlag: 8, BatteryLifePercent: 82 })).toEqual({
      percent: 82,
      pluggedIn: true,
      charging: true,
    }));

  it("is undefined without a battery or with unknown values", () => {
    expect(batteryFromStatus({ ACLineStatus: 1, BatteryFlag: 128, BatteryLifePercent: 255 })).toBe(
      undefined,
    );
    expect(batteryFromStatus({ ACLineStatus: 0, BatteryFlag: 255, BatteryLifePercent: 50 })).toBe(
      undefined,
    );
    expect(batteryFromStatus({ ACLineStatus: 0, BatteryFlag: 1, BatteryLifePercent: 255 })).toBe(
      undefined,
    );
  });

  it("reads nothing off Windows", () => expect(createBatteryReader("linux")()).toBeUndefined());
});
