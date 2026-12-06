import type { PredictionStatusSlug } from "../api/types";

export function statusTone(status: PredictionStatusSlug | string): "success" | "warning" | "danger" | "neutral" {
  switch (status) {
    case "COMPLETED":
      return "success";
    case "PENDING":
      return "warning";
    case "FAILED":
      return "danger";
    default:
      return "neutral";
  }
}
