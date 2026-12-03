package com.assetdock.api.asset.application;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class SimpleXlsxWriter {

	private SimpleXlsxWriter() {
	}

	public static void write(
		OutputStream outputStream,
		String sheetName,
		List<String> headers,
		List<List<String>> rows
	) throws IOException {
		String safeSheetName = sanitizeSheetName(sheetName);
		int colCount = headers.size();
		int[] colWidths = computeColumnWidths(headers, rows, colCount);

		try (ZipOutputStream zip = new ZipOutputStream(outputStream, StandardCharsets.UTF_8)) {
			writeEntry(zip, "[Content_Types].xml", contentTypesXml());
			writeEntry(zip, "_rels/.rels", rootRelsXml());
			writeEntry(zip, "xl/workbook.xml", workbookXml(safeSheetName));
			writeEntry(zip, "xl/_rels/workbook.xml.rels", workbookRelsXml());
			writeEntry(zip, "xl/styles.xml", stylesXml());
			writeEntry(zip, "xl/worksheets/sheet1.xml", worksheetXml(headers, rows, colWidths));
		}
	}

	private static int[] computeColumnWidths(List<String> headers, List<List<String>> rows, int colCount) {
		int[] widths = new int[colCount];
		for (int c = 0; c < colCount; c++) {
			String h = headers.get(c);
			widths[c] = Math.max(12, Math.min(48, (h != null ? h.length() : 0) + 4));
		}
		for (List<String> row : rows) {
			for (int c = 0; c < colCount && c < row.size(); c++) {
				String val = row.get(c);
				if (val != null) {
					widths[c] = Math.max(widths[c], Math.min(48, val.length() + 3));
				}
			}
		}
		return widths;
	}

	private static void writeEntry(ZipOutputStream zip, String name, String content) throws IOException {
		zip.putNextEntry(new ZipEntry(name));
		zip.write(content.getBytes(StandardCharsets.UTF_8));
		zip.closeEntry();
	}

	private static String contentTypesXml() {
		return """
			<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
			<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
			  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
			  <Default Extension="xml" ContentType="application/xml"/>
			  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
			  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
			  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
			</Types>
			""";
	}

	private static String rootRelsXml() {
		return """
			<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
			<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
			  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
			</Relationships>
			""";
	}

	private static String workbookXml(String sheetName) {
		return """
			<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
			<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
			  <sheets>
			    <sheet name="%s" sheetId="1" r:id="rId1"/>
			  </sheets>
			</workbook>
			""".formatted(escapeXml(sheetName));
	}

	private static String workbookRelsXml() {
		return """
			<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
			<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
			  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
			  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
			</Relationships>
			""";
	}

	private static String stylesXml() {
		return """
			<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
			<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
			  <fonts count="2">
			    <font><sz val="10"/><name val="Calibri"/></font>
			    <font><b/><sz val="10"/><color rgb="FF0F172A"/><name val="Calibri"/></font>
			  </fonts>
			  <fills count="3">
			    <fill><patternFill patternType="none"/></fill>
			    <fill><patternFill patternType="gray125"/></fill>
			    <fill><patternFill patternType="solid"><fgColor rgb="FFF1F5F9"/></patternFill></fill>
			  </fills>
			  <borders count="2">
			    <border/>
			    <border><bottom style="thin"><color rgb="FFCBD5E1"/></bottom></border>
			  </borders>
			  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
			  <cellXfs count="2">
			    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
			    <xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment vertical="center"/></xf>
			  </cellXfs>
			</styleSheet>
			""";
	}

	private static String worksheetXml(List<String> headers, List<List<String>> rows, int[] colWidths) {
		StringBuilder xml = new StringBuilder(4096);
		xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>");
		xml.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
		xml.append("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>");
		xml.append("<cols>");
		for (int c = 0; c < colWidths.length; c++) {
			int colIndex = c + 1;
			xml.append("<col min=\"").append(colIndex)
				.append("\" max=\"").append(colIndex)
				.append("\" width=\"").append(colWidths[c])
				.append("\" customWidth=\"1\"/>");
		}
		xml.append("</cols>");
		xml.append("<sheetData>");

		appendRow(xml, 1, headers, true);
		for (int r = 0; r < rows.size(); r++) {
			appendRow(xml, r + 2, rows.get(r), false);
		}

		xml.append("</sheetData>");
		xml.append("</worksheet>");
		return xml.toString();
	}

	private static void appendRow(StringBuilder xml, int rowNum, List<String> cells, boolean isHeader) {
		xml.append("<row r=\"").append(rowNum).append("\"");
		if (isHeader) {
			xml.append(" ht=\"22\" customHeight=\"1\"");
		}
		xml.append(">");

		for (int c = 0; c < cells.size(); c++) {
			String ref = columnLetter(c) + rowNum;
			String value = sanitizeCell(cells.get(c), isHeader);
			xml.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"");
			if (isHeader) {
				xml.append(" s=\"1\"");
			}
			xml.append("><is><t>").append(escapeXml(value)).append("</t></is></c>");
		}

		xml.append("</row>");
	}

	private static String columnLetter(int index) {
		StringBuilder sb = new StringBuilder();
		int current = index;
		while (current >= 0) {
			sb.append((char) ('A' + (current % 26)));
			current = (current / 26) - 1;
		}
		return sb.reverse().toString();
	}

	private static String sanitizeCell(String value, boolean isHeader) {
		if (value == null) {
			return "";
		}
		String cleaned = stripIllegalXmlChars(value);
		if (!isHeader && !cleaned.isEmpty()) {
			char first = cleaned.charAt(0);
			if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
				return "'" + cleaned;
			}
		}
		return cleaned;
	}

	private static String stripIllegalXmlChars(String input) {
		StringBuilder out = new StringBuilder(input.length());
		for (int i = 0; i < input.length(); i++) {
			char ch = input.charAt(i);
			if (ch == 0x9 || ch == 0xA || ch == 0xD || (ch >= 0x20 && ch <= 0xD7FF) || (ch >= 0xE000 && ch <= 0xFFFD)) {
				out.append(ch);
			}
		}
		return out.toString();
	}

	private static String sanitizeSheetName(String name) {
		if (name == null || name.isBlank()) {
			return "Assets";
		}
		String cleaned = name.replaceAll("[\\\\/?*\\[\\]:]", " ").trim();
		if (cleaned.length() > 31) {
			cleaned = cleaned.substring(0, 31).trim();
		}
		return cleaned.isEmpty() ? "Assets" : cleaned;
	}

	private static String escapeXml(String value) {
		StringBuilder sb = new StringBuilder(value.length());
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			switch (c) {
				case '&' -> sb.append("&amp;");
				case '<' -> sb.append("&lt;");
				case '>' -> sb.append("&gt;");
				case '"' -> sb.append("&quot;");
				case '\'' -> sb.append("&apos;");
				default -> sb.append(c);
			}
		}
		return sb.toString();
	}
}
