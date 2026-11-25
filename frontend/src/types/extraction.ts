export type ConfidenceLevel = 'HIGH' | 'MEDIUM' | 'LOW' | 'UNKNOWN';

/** One value read from the document. `path` is e.g. `invoiceNumber` or `lines[0].quantity`. */
export interface ExtractedField {
  path: string;
  /** null = not found in the document. */
  value: string | null;
  confidence: number | null;
  confidenceLevel: ConfidenceLevel;
  reviewState: 'UNREVIEWED' | 'ACCEPTED' | 'CORRECTED' | 'REJECTED';
  correctedValue: string | null;
}

/** Mirrors backend `ExtractionResponse`. */
export interface Extraction {
  id: string;
  filename: string;
  mediaType: 'application/pdf' | 'image/png' | 'image/jpeg';
  sizeBytes: number;
  provider: string;
  model: string;
  /** Fixed example results, not AI. */
  simulated: boolean;
  status: 'PENDING' | 'SUCCEEDED' | 'FAILED' | 'TIMED_OUT';
  reviewStatus: 'NOT_REVIEWED' | 'CONFIRMED' | 'DISCARDED';
  errorCode: string | null;
  errorMessage: string | null;
  requestedBy: string | null;
  reviewedBy: string | null;
  createdAt: string;
  reviewedAt: string | null;
  documentAvailable: boolean;
  /** The draft it became; null again if that draft was discarded. */
  invoice: { id: string; reference: string } | null;
  fields: ExtractedField[];
}

export interface ExtractionOptions {
  available: boolean;
  simulated: boolean;
  remaining: number;
  samples: { id: string; title: string; description: string }[];
}
