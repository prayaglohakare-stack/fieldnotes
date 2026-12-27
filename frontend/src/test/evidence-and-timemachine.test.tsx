import { describe, expect, it } from "vitest";
import { fireEvent, render, screen } from "@testing-library/react";
import { EvidenceStrip } from "@/components/shell/EvidenceStrip";
import type { EvidenceRecord } from "@/lib/types";

describe("EvidenceStrip", () => {
  it("surfaces LOW confidence attribution coverage and expands source ledger", () => {
    const records: EvidenceRecord[] = [
      {
        metricKey: "district_ownership",
        label: "Commit-to-module attribution",
        dataSource: "GET /repos/{owner}/{repo}/commits/{sha} (SHA-cached)",
        sampleSize: 12,
        populationSize: 190,
        coveragePct: 6.3,
        analysisWindow: "2023-09-08 to 2026-12-26",
        confidence: "LOW",
        relationshipType: "PARTIALLY_OBSERVED",
        note: "Only 12 of 190 commits (6.3%) carry file-level attribution."
      }
    ];

    render(<EvidenceStrip evidence={records} />);
    expect(screen.getByText(/Attribution: 12\/190 \(6.3%\) · LOW/)).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: /Inspect ledger/i }));
    expect(screen.getByText("Commit-to-module attribution")).toBeInTheDocument();
    expect(screen.getByText(/Only 12 of 190 commits/)).toBeInTheDocument();
  });
});
