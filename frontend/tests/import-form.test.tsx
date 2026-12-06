import { act, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";

const listSeries = vi.fn();
const listRules = vi.fn();
const createRule = vi.fn();
const updateRule = vi.fn();
const setRuleEnabled = vi.fn();

vi.mock("../src/api/measurement", () => ({
  measurementApi: {
    listSeries: (...args: unknown[]) => listSeries(...args),
  },
}));

vi.mock("../src/api/alert", () => ({
  alertApi: {
    listRules: (...args: unknown[]) => listRules(...args),
    createRule: (...args: unknown[]) => createRule(...args),
    updateRule: (...args: unknown[]) => updateRule(...args),
    setRuleEnabled: (...args: unknown[]) => setRuleEnabled(...args),
  },
}));

import { ImportPage } from "../src/pages/ImportPage";
import { renderWithProviders } from "./helpers";

beforeEach(() => {
  listSeries.mockReset();
  listRules.mockReset();
});

describe("Import form (rendered)", () => {
  it("labels the required controls and lists every missing field on submit", () => {
    renderWithProviders(<ImportPage />);

    expect(screen.getByRole("heading", { level: 1, name: /import measurements/i })).toBeInTheDocument();
    const fileInput = document.querySelector('input[type="file"]') as HTMLInputElement;
    expect(fileInput).toBeTruthy();
    expect(fileInput).toHaveAttribute("accept");

    act(() => {
      screen.getByRole("button", { name: /import file/i }).click();
    });

    const alerts = screen.getAllByRole("alert");
    const alert = alerts.find((element) => /Please fix \d+ fields? before importing/.test(element.textContent ?? ""));
    expect(alert).toBeDefined();
    expect(alert).toHaveTextContent(/File: Choose a CSV or JSON file/);
    expect(alert).toHaveTextContent(/Dataset name: Dataset name is required/);
    expect(alert).toHaveTextContent(/Frequency: Select the sampling frequency/);

    // The inline message is rendered next to the control and wired through
    // aria-describedby, so screen readers announce it with the input.
    const inline = screen.getAllByText(
      (content) => content.includes("Dataset name is required"),
      { selector: "p[role='alert']" },
    );
    expect(inline).toHaveLength(1);
    const input = screen.getByLabelText(/dataset name/i);
    expect((input.getAttribute("aria-describedby") ?? "").split(" ")).toContain(inline[0].id);
    expect(input).toHaveAttribute("aria-invalid", "true");
  });

  it("prefills the form from a quick-start guide without importing anything", () => {
    renderWithProviders(<ImportPage />);
    const buttons = screen.getAllByRole("button", { name: /prefill form/i });
    act(() => {
      buttons[0].click();
    });
    const name = screen.getByLabelText(/dataset name/i) as HTMLInputElement;
    expect(name.value).toMatch(/KIT \/ Siemens/);
    const kind = screen.getByLabelText(/physical meaning/i) as HTMLSelectElement;
    expect(kind.value).toBe("WATER_CONSUMPTION");
    const unit = screen.getByLabelText(/^unit/i) as HTMLInputElement;
    expect(unit.value).toBe("m³");
    expect(createRule).not.toHaveBeenCalled();
  });
});
