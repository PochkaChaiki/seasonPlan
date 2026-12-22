package com.seasonplan.reporting.adapter.out.export;

import com.seasonplan.reporting.application.port.SeasonReportExporter;
import com.seasonplan.reporting.domain.SeasonReport;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

/** Renders stored approved facts only. No policy formula or live query is hidden in export. */
public final class SnapshotReportExporter implements SeasonReportExporter {
  /** Renders the snapshot report exporter. */
  public byte[] render(SeasonReport report, String format) {
    if (report.status() != SeasonReport.Status.APPROVED) {
      throw new IllegalArgumentException("approved report required");
    }
    var lines =
        new java.util.ArrayList<>(
            java.util.List.of(
                "Season report " + report.id(),
                "Version " + report.version(),
                report.title(),
                "Season " + report.snapshot().seasonType(),
                "Catalog " + report.snapshot().catalogVersion(),
                "Approved by " + report.approvedBy() + " at " + report.approvedAt(),
                "Tasks " + report.snapshot().tasks(),
                "Metrics " + report.snapshot().metrics(),
                "Incidents " + report.snapshot().incidents(),
                "Corrections " + report.snapshot().actions(),
                "Rituals " + report.snapshot().rituals(),
                "Pollen " + report.snapshot().pollen()));
    if (report.kpiEvidence() != null) {
      var kpis = report.kpiEvidence();
      lines.add("KPI policy " + kpis.policyVersion());
      for (var value : kpis.values().roleKpis()) {
        lines.add(
            "Role KPI "
                + value.role()
                + " / "
                + value.key()
                + ": "
                + value.value().toPlainString()
                + " "
                + value.unit());
      }
    }
    if ("html".equals(format)) {
      StringBuilder html =
          new StringBuilder(
              "<!doctype html><html><head><meta "
                  + "charset=\"UTF-8\"><title>Season report</title></head><body>");
      for (String line : lines) {
        html.append("<p>").append(escape(line)).append("</p>");
      }
      return html.append("</body></html>").toString().getBytes(StandardCharsets.UTF_8);
    }
    if (!"pdf".equals(format)) {
      throw new IllegalArgumentException("unsupported report format");
    }
    try (PDDocument doc = new PDDocument();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
      // PDFBox redistributes Liberation Sans under its bundled font license. Embed it from
      // the dependency resource, never from the operating system. Unknown glyphs fail explicitly.
      PDFont font;
      try (InputStream resource =
          SnapshotReportExporter.class.getResourceAsStream(
              "/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf")) {
        if (resource == null) {
          throw new IllegalStateException("bundled report font unavailable");
        }
        font = PDType0Font.load(doc, resource, true);
      }
      java.util.List<String> wrapped = new java.util.ArrayList<>();
      for (String line : lines) {
        StringBuilder current = new StringBuilder();
        for (int codepoint : line.codePoints().toArray()) {
          if (codepoint == 10 || codepoint == 13) {
            wrapped.add(current.toString());
            current.setLength(0);
            continue;
          }
          String ch = new String(Character.toChars(codepoint));
          try {
            font.encode(ch);
          } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                "report font does not support U+"
                    + Integer.toHexString(codepoint).toUpperCase(java.util.Locale.ROOT),
                e);
          }
          if (font.getStringWidth(current.toString() + ch) * 9 / 1000 > 540 && !current.isEmpty()) {
            wrapped.add(current.toString());
            current.setLength(0);
          }
          current.append(ch);
        }
        wrapped.add(current.toString());
      }
      for (int start = 0; start < wrapped.size(); start += 50) {
        PDPage page = new PDPage();
        doc.addPage(page);
        try (PDPageContentStream stream = new PDPageContentStream(doc, page)) {
          stream.beginText();
          stream.setFont(font, 9);
          stream.setLeading(14);
          stream.newLineAtOffset(35, 750);
          for (int i = start; i < Math.min(start + 50, wrapped.size()); i++) {
            stream.showText(wrapped.get(i));
            stream.newLine();
          }
          stream.endText();
        }
      }
      doc.save(bytes);
      return bytes.toByteArray();
    } catch (IOException e) {
      throw new IllegalStateException("report export failed", e);
    }
  }

  private static String escape(String s) {
    return s.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;");
  }
}
