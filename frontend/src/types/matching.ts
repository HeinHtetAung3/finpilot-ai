/** Matching reason codes (backend `DiscrepancyCode`, business-workflows §4 rules M1–M10). */
export type DiscrepancyCode =
  | 'PO_NOT_FOUND'
  | 'PO_NOT_ISSUED'
  | 'SUPPLIER_MISMATCH'
  | 'CURRENCY_MISMATCH'
  | 'LINE_NOT_FOUND'
  | 'MISSING_GOODS_RECEIPT'
  | 'QUANTITY_EXCEEDS_RECEIPTS'
  | 'UNIT_PRICE_MISMATCH'
  | 'TOTAL_MISMATCH'
  | 'DUPLICATE_INVOICE';

export interface MatchingActor {
  displayName: string;
  title: string | null;
}

/** Mirrors backend `MatchingRunSummaryResponse`. */
export interface MatchingRunSummary {
  id: string;
  runNumber: number;
  rulesVersion: number;
  trigger: 'MANUAL' | 'SUBMIT';
  outcome: 'MATCHED' | 'EXCEPTION';
  discrepancyCount: number;
  checkedAt: string;
  checkedBy: MatchingActor | null;
}

/** One line of the three-way comparison; quantities and prices are fixed-scale strings, null = no PO line. */
export interface MatchingLine {
  invoiceLine: number;
  poLine: number | null;
  invoicedQuantity: string;
  invoiceUnitPrice: string;
  orderedQuantity: string | null;
  poUnitPrice: string | null;
  receivedQuantity: string | null;
  previouslyBilledQuantity: string | null;
  availableQuantity: string | null;
  outcome: 'MATCHED' | 'DISCREPANCY';
}

export interface Discrepancy {
  code: DiscrepancyCode;
  severity: 'BLOCKING' | 'WARNING';
  invoiceLine: number | null;
  poLine: number | null;
  expected: string | null;
  actual: string | null;
  tolerancePercent: string | null;
  message: string;
}

/** Mirrors backend `MatchingResultResponse`; exception counts are only present on the response to a run. */
export interface MatchingResult {
  id: string;
  invoiceId: string;
  invoiceReference: string;
  runNumber: number;
  rulesVersion: number;
  priceTolerancePercent: string;
  invoiceRevision: number;
  invoiceVersion: number;
  trigger: 'MANUAL' | 'SUBMIT';
  outcome: 'MATCHED' | 'EXCEPTION';
  checkedAt: string;
  checkedBy: MatchingActor | null;
  lines: MatchingLine[];
  discrepancies: Discrepancy[];
  exceptionsOpened: number | null;
  exceptionsResolved: number | null;
}

export type ExplanationFallback = 'QUOTA' | 'BUSY' | 'UNAVAILABLE' | 'NOT_GROUNDED';

/** Mirrors backend `ExplanationResponse`: RULES = fixed wording, AI = reworded and checked against the same facts. */
export interface Explanation {
  matchingResultId: string;
  source: 'RULES' | 'AI';
  model: string | null;
  fallback: ExplanationFallback | null;
  summary: string;
  items: { code: DiscrepancyCode; invoiceLine: number | null; cause: string; nextStep: string }[];
}

/** Mirrors backend `ExceptionSummaryResponse`. */
export interface ApExceptionSummary {
  id: string;
  code: DiscrepancyCode;
  severity: 'BLOCKING' | 'WARNING';
  status: 'OPEN' | 'RESOLVED';
  invoice: { id: string; reference: string | null; status: string | null };
  invoiceLine: number | null;
  poLine: number | null;
  expected: string | null;
  actual: string | null;
  message: string;
  openedAt: string;
  resolvedAt: string | null;
  noteCount: number;
}

export type ExceptionEventType = 'OPENED' | 'NOTE_ADDED' | 'ASSIGNED' | 'RESOLVED';

export interface ApExceptionEvent {
  type: ExceptionEventType;
  occurredAt: string;
  /** "Matching" for events written by a matching run. */
  actor: string;
  actorTitle: string | null;
  note: string | null;
  runNumber: number | null;
}

/** Mirrors backend `ExceptionResponse`. */
export interface ApException extends ApExceptionSummary {
  openedByRun: number | null;
  lastSeenRun: number | null;
  resolvedByRun: number | null;
  resolutionType: 'DATA_CORRECTED' | null;
  previousExceptionId: string | null;
  events: ApExceptionEvent[];
}

export interface ExceptionListParams {
  status?: 'OPEN' | 'RESOLVED' | 'ALL';
  code?: DiscrepancyCode;
  page?: number;
}
