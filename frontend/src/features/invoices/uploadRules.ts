import { describeApiError, problemCode } from '../../lib/problems';

/** Client hints for quick feedback; the server decides the type by content and enforces every limit. */
export const MAX_DOCUMENTS = 3;
export const ACCEPT = '.pdf,.png,.jpg,.jpeg,application/pdf,image/png,image/jpeg';
const MAX_BYTES = 5 * 1024 * 1024;

/** Why this file cannot be uploaded, or undefined. */
export function fileProblem(file: File | undefined): string | undefined {
  if (!file) return 'Choose a file to upload.';
  if (file.size === 0) return 'The file is empty.';
  if (file.size > MAX_BYTES) return 'The file is larger than 5 MB.';
  return undefined;
}

/** Messages for the server's upload rules (security-design §10); anything else uses the generic mapping. */
export function uploadErrorMessage(error: unknown): string {
  switch (problemCode(error)) {
    case 'UNSUPPORTED_FILE_TYPE':
      return 'Only PDF, PNG or JPEG files are accepted. The server checks the file content, not its name.';
    case 'FILE_TOO_LARGE':
      return 'The file is larger than 5 MB.';
    case 'EMPTY_FILE':
      return 'The file is empty.';
    case 'DOCUMENT_LIMIT_REACHED':
      return `An invoice can have at most ${MAX_DOCUMENTS} documents. Remove one first.`;
    case 'DUPLICATE_DOCUMENT':
      return 'This file is already attached to the invoice.';
    case 'INVALID_STATE':
      return 'Documents can only be changed while the invoice is a draft.';
    default:
      return describeApiError(error);
  }
}
