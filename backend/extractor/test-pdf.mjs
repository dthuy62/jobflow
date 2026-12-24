// Synthetic PDFs for tests: never a real CV.

/** A one-page PDF with these lines of text (ASCII). */
export function textPdf(lines) {
  const escaped = lines.map((line) => `(${line.replace(/[\\()]/g, "\\$&")}) Tj T*`);
  const stream = ["BT", "/F1 11 Tf", "50 780 Td", "14 TL", ...escaped, "ET"].join("\n");
  const objects = [
    "<< /Type /Catalog /Pages 2 0 R >>",
    "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
    "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>",
    `<< /Length ${stream.length} >>\nstream\n${stream}\nendstream`,
    "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"
  ];
  let pdf = "%PDF-1.4\n";
  const offsets = objects.map((body, index) => {
    const at = pdf.length;
    pdf += `${index + 1} 0 obj\n${body}\nendobj\n`;
    return at;
  });
  const xrefAt = pdf.length;
  pdf += `xref\n0 ${objects.length + 1}\n0000000000 65535 f \n${offsets.map((at) => `${String(at).padStart(10, "0")} 00000 n \n`).join("")}`;
  pdf += `trailer\n<< /Size ${objects.length + 1} /Root 1 0 R >>\nstartxref\n${xrefAt}\n%%EOF\n`;
  return Buffer.from(pdf, "latin1");
}

/** A CV-sized text: over the 200 characters the API asks for. */
export const SAMPLE_LINES = [
  "Sample Person",
  "Staff nurse with six years on a surgical ward.",
  "Experience",
  "Example Hospital, staff nurse, 2020 to now.",
  "Second Example Clinic, junior nurse, 2018 to 2020.",
  "Education",
  "Bachelor of Nursing, Example University, 2018.",
  "Skills: triage, wound care, patient records (EHR), shift planning."
];
