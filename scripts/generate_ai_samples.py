"""Generates the synthetic invoices that the demo extraction provider recognises (no third-party packages).

Run from the repository root:  python scripts/generate_ai_samples.py
Output is deterministic. All companies, numbers and amounts are fictional.
"""
import json
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent / "backend/src/main/resources/ai-samples"


def pdf(lines):
    """A minimal one-page PDF. Each line is (x, y, size, text)."""
    def esc(text):
        return text.replace("\\", r"\\").replace("(", r"\(").replace(")", r"\)")

    stream = "".join(f"BT /F1 {size} Tf {x} {y} Td ({esc(text)}) Tj ET\n" for x, y, size, text in lines).encode("cp1252")
    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R "
        b"/Resources << /Font << /F1 5 0 R >> >> >>",
        b"<< /Length %d >>\nstream\n" % len(stream) + stream + b"endstream",
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>",
    ]
    body = b"%PDF-1.4\n%\xe2\xe3\xcf\xd3\n"
    offsets = []
    for number, obj in enumerate(objects, start=1):
        offsets.append(len(body))
        body += b"%d 0 obj\n" % number + obj + b"\nendobj\n"
    xref = len(body)
    body += b"xref\n0 %d\n0000000000 65535 f \n" % (len(objects) + 1)
    body += b"".join(b"%010d 00000 n \n" % offset for offset in offsets)
    body += b"trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (len(objects) + 1, xref)
    return body


def field(value, confidence):
    return {"value": value, "confidence": confidence}


def write(name, lines, answer):
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / f"{name}.pdf").write_bytes(pdf(lines))
    (OUT / f"{name}.json").write_text(json.dumps(answer, indent=2) + "\n", encoding="utf-8", newline="\n")


NOTE = "SYNTHETIC SAMPLE - fictional companies, not a real invoice"

write("docking-stations", [
    (50, 790, 9, NOTE),
    (50, 750, 20, "Bluepeak IT Services Inc."),
    (50, 715, 13, "INVOICE  BP-2026-0455"),
    (50, 690, 11, "Invoice date: 2026-10-20     Due date: 2026-11-19"),
    (50, 672, 11, "Your order: PO-000003     Currency: USD"),
    (50, 630, 11, "Description                                        Qty        Unit price        Amount"),
    (50, 610, 11, "USB-C laptop docking station                5            100.00             500.00"),
    (50, 570, 11, "Subtotal  500.00"),
    (50, 553, 11, "Sales tax  40.00"),
    (50, 534, 13, "Total USD  540.00"),
], {
    "supplierName": field("Bluepeak IT Services Inc.", 0.99),
    "purchaseOrderNumber": field("PO-000003", 0.98),
    "invoiceNumber": field("BP-2026-0455", 0.99),
    "invoiceDate": field("2026-10-20", 0.98),
    "dueDate": field("2026-11-19", 0.97),
    "currency": field("USD", 0.99),
    "subtotalAmount": field("500.00", 0.98),
    "taxAmount": field("40.00", 0.97),
    "totalAmount": field("540.00", 0.99),
    "lines": [{
        "description": field("USB-C laptop docking station", 0.98),
        "quantity": field("5", 0.97),
        "unitPrice": field("100.00", 0.98),
    }],
})

# The printed quantity is 6; the demo answer reads 8 with low confidence, so a reviewer has something real to catch.
write("pallet-transport", [
    (50, 790, 9, NOTE),
    (50, 750, 20, "Copperfield Logistics GmbH"),
    (50, 715, 13, "INVOICE  CF-88274"),
    (50, 690, 11, "Invoice date: 2026-10-22"),
    (50, 672, 11, "Your order: PO-000002     Currency: EUR"),
    (50, 630, 11, "Description                                                      Qty      Unit price      Amount"),
    (50, 610, 8, "Pallet transport, Berlin to Hamburg (fictional route)                              6                  180.00               1080.00"),
    (50, 570, 11, "Subtotal  1080.00"),
    (50, 553, 11, "VAT 19%  205.20"),
    (50, 534, 13, "Total EUR  1285.20"),
    (50, 480, 8, "Poor scan: some figures are hard to read."),
], {
    "supplierName": field("Copperfield Logistics GmbH", 0.95),
    "purchaseOrderNumber": field("PO-000002", 0.91),
    "invoiceNumber": field("CF-88274", 0.88),
    "invoiceDate": field("2026-10-22", 0.86),
    "dueDate": field(None, None),
    "currency": field("EUR", 0.96),
    "subtotalAmount": field("1080.00", 0.81),
    "taxAmount": field("205.20", 0.78),
    "totalAmount": field("1285.20", 0.92),
    "lines": [{
        "description": field("Pallet transport, Berlin to Hamburg (fictional route)", 0.84),
        "quantity": field("8", 0.42),
        "unitPrice": field("180.00", 0.74),
    }],
})

print("Wrote", ", ".join(sorted(p.name for p in OUT.iterdir())))
