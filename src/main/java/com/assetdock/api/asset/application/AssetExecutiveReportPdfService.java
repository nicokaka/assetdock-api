package com.assetdock.api.asset.application;

import com.assetdock.api.asset.domain.Asset;
import com.assetdock.api.asset.domain.AssetStatus;
import java.awt.Color;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.springframework.stereotype.Service;

@Service
public class AssetExecutiveReportPdfService {

	private static final float PAGE_WIDTH = PDRectangle.A4.getHeight();  // ~841.89pt (Landscape)
	private static final float PAGE_HEIGHT = PDRectangle.A4.getWidth();  // ~595.28pt
	private static final float MARGIN = 32f;
	private static final float CONTENT_WIDTH = PAGE_WIDTH - (MARGIN * 2);
	private static final float FOOTER_Y = 24f;
	private static final float MIN_CONTENT_Y = 44f;

	private static final Color SLATE_900 = new Color(15, 23, 42);
	private static final Color SLATE_700 = new Color(51, 65, 85);
	private static final Color SLATE_500 = new Color(100, 116, 139);
	private static final Color SLATE_200 = new Color(226, 232, 240);
	private static final Color SLATE_100 = new Color(241, 245, 249);
	private static final Color SLATE_50 = new Color(248, 250, 252);
	private static final Color EMERALD_700 = new Color(4, 120, 87);
	private static final Color AMBER_700 = new Color(180, 83, 9);

	private static final DateTimeFormatter PT_BASE_TS_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
	private static final DateTimeFormatter EN_BASE_TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
	private static final DateTimeFormatter OFFSET_FMT = DateTimeFormatter.ofPattern("xxx");
	private static final DateTimeFormatter PT_DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
	private static final DateTimeFormatter EN_DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

	public record PdfReportContext(
		String organizationName,
		String issuerEmail,
		Instant generatedAt,
		ZoneId timeZone,
		boolean portuguese,
		boolean includePersonalData,
		String activeFiltersSummary,
		List<Asset> assets,
		Map<UUID, String> categoriesById,
		Map<UUID, String> manufacturersById,
		Map<UUID, String> locationsById
	) {
		public PdfReportContext(
			String organizationName,
			String issuerEmail,
			Instant generatedAt,
			boolean portuguese,
			boolean includePersonalData,
			String activeFiltersSummary,
			List<Asset> assets,
			Map<UUID, String> categoriesById,
			Map<UUID, String> manufacturersById,
			Map<UUID, String> locationsById
		) {
			this(
				organizationName,
				issuerEmail,
				generatedAt,
				ZoneOffset.UTC,
				portuguese,
				includePersonalData,
				activeFiltersSummary,
				assets,
				categoriesById,
				manufacturersById,
				locationsById
			);
		}
	}

	public void generate(OutputStream outputStream, PdfReportContext context) throws IOException {
		PDType1Font fontBold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
		PDType1Font fontRegular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

		try (PDDocument document = new PDDocument()) {
			PdfCursor cursor = new PdfCursor(document, fontBold, fontRegular);
			cursor.startNewPage();

			drawExecutiveHeader(cursor, context);
			drawKpiRow(cursor, context);
			drawBreakdownSection(cursor, context);
			drawInventoryTable(cursor, context);
			cursor.closeStream();

			drawFooters(document, fontRegular, context);
			document.save(outputStream, CompressParameters.NO_COMPRESSION);
		}
	}

	private void drawExecutiveHeader(PdfCursor cursor, PdfReportContext ctx) throws IOException {
		boolean pt = ctx.portuguese();
		float headerHeight = ctx.activeFiltersSummary() != null ? 68f : 56f;
		float topY = cursor.y;
		float rectY = topY - headerHeight;

		fillRect(cursor.stream, MARGIN, rectY, CONTENT_WIDTH, headerHeight, SLATE_900);

		String orgTitle = ctx.organizationName() != null && !ctx.organizationName().isBlank()
			? ctx.organizationName()
			: "AssetDock";
		String reportTitle = pt
			? "Relatório Executivo do Parque de Ativos"
			: "Asset Inventory Executive Report";
		String privacyBadge = ctx.includePersonalData()
			? (pt ? "LGPD: Inclui responsável" : "Privacy: Includes assignee")
			: (pt ? "LGPD: Sem dados pessoais" : "Privacy: Anonymized (No PII)");
		float badgeW = measureTextWidth(cursor.fontBold, 8f, privacyBadge) + 18f;
		float badgeX = MARGIN + CONTENT_WIDTH - badgeW - 12f;

		drawText(
			cursor.stream,
			cursor.fontBold,
			15f,
			Color.WHITE,
			MARGIN + 14f,
			topY - 22f,
			truncate(cursor.fontBold, 15f, orgTitle + " — " + reportTitle, CONTENT_WIDTH - badgeW - 36f)
		);

		fillRect(cursor.stream, badgeX, topY - 27f, badgeW, 18f, SLATE_700);
		drawText(
			cursor.stream,
			cursor.fontBold,
			8f,
			Color.WHITE,
			badgeX + 9f,
			topY - 21f,
			privacyBadge
		);

		String formattedTs = formatTimestamp(ctx.generatedAt(), ctx.timeZone(), pt);
		String metaLine = (pt ? "Emissão: " : "Generated: ") + formattedTs
			+ "   •   " + (pt ? "Emitido por: " : "Issued by: ") + ctx.issuerEmail()
			+ "   •   " + (pt ? "Total listado: " : "Listed assets: ") + ctx.assets().size();
		drawText(
			cursor.stream,
			cursor.fontRegular,
			8.5f,
			SLATE_200,
			MARGIN + 14f,
			topY - 40f,
			truncate(cursor.fontRegular, 8.5f, metaLine, CONTENT_WIDTH - 28f)
		);

		if (ctx.activeFiltersSummary() != null) {
			String filterLine = (pt ? "Filtros ativos: " : "Active filters: ") + ctx.activeFiltersSummary();
			drawText(
				cursor.stream,
				cursor.fontRegular,
				8f,
				SLATE_200,
				MARGIN + 14f,
				topY - 54f,
				truncate(cursor.fontRegular, 8f, filterLine, CONTENT_WIDTH - 28f)
			);
		}

		cursor.y = rectY - 14f;
	}

	private void drawKpiRow(PdfCursor cursor, PdfReportContext ctx) throws IOException {
		boolean pt = ctx.portuguese();
		List<Asset> assets = ctx.assets();
		int total = assets.size();
		int assigned = 0;
		int inStock = 0;
		int inMaintenance = 0;
		int retired = 0;
		int expiringSoonOrExpired = 0;

		ZoneId zone = ctx.timeZone() != null ? ctx.timeZone() : ZoneOffset.UTC;
		LocalDate today = LocalDate.ofInstant(ctx.generatedAt(), zone);
		LocalDate in90Days = today.plusDays(90);

		for (Asset a : assets) {
			switch (a.status()) {
				case ASSIGNED -> assigned++;
				case IN_STOCK -> inStock++;
				case IN_MAINTENANCE -> inMaintenance++;
				case RETIRED -> retired++;
			}
			if (a.warrantyExpiryDate() != null && !a.warrantyExpiryDate().isAfter(in90Days)) {
				expiringSoonOrExpired++;
			}
		}

		int operational = assigned + inStock;
		int operationalPct = total > 0 ? Math.round((operational * 100f) / total) : 0;

		List<KpiItem> cards = List.of(
			new KpiItem(pt ? "TOTAL DE ATIVOS" : "TOTAL ASSETS", String.valueOf(total), SLATE_900),
			new KpiItem(pt ? "OPERACIONAIS" : "OPERATIONAL", operational + " (" + operationalPct + "%)", EMERALD_700),
			new KpiItem(pt ? "ATRIBUÍDOS" : "ASSIGNED", String.valueOf(assigned), SLATE_900),
			new KpiItem(pt ? "EM ESTOQUE" : "IN STOCK", String.valueOf(inStock), SLATE_900),
			new KpiItem(pt ? "MANUTENÇÃO" : "MAINTENANCE", String.valueOf(inMaintenance), inMaintenance > 0 ? AMBER_700 : SLATE_900)
		);

		float gap = 10f;
		float cardWidth = (CONTENT_WIDTH - (gap * (cards.size() - 1))) / cards.size();
		float cardHeight = 46f;
		float bottomY = cursor.y - cardHeight;

		for (int i = 0; i < cards.size(); i++) {
			KpiItem item = cards.get(i);
			float x = MARGIN + (i * (cardWidth + gap));
			fillRect(cursor.stream, x, bottomY, cardWidth, cardHeight, SLATE_50);
			strokeRect(cursor.stream, x, bottomY, cardWidth, cardHeight, SLATE_200, 0.7f);
			drawText(cursor.stream, cursor.fontBold, 7.5f, SLATE_500, x + 10f, cursor.y - 14f, item.label());
			drawText(cursor.stream, cursor.fontBold, 15f, item.accent(), x + 10f, cursor.y - 34f, item.value());
		}

		cursor.y = bottomY - 12f;

		String secondarySummary = pt
			? String.format("Aposentados: %d   •   Garantias vencidas ou vencendo em até 90 dias: %d", retired, expiringSoonOrExpired)
			: String.format("Retired: %d   •   Warranties expired or expiring within 90 days: %d", retired, expiringSoonOrExpired);
		drawText(cursor.stream, cursor.fontRegular, 8f, SLATE_500, MARGIN, cursor.y, secondarySummary);
		cursor.y -= 14f;
	}

	private void drawBreakdownSection(PdfCursor cursor, PdfReportContext ctx) throws IOException {
		if (ctx.assets().isEmpty()) {
			return;
		}
		boolean pt = ctx.portuguese();
		String unassignedCategory = pt ? "Sem categoria" : "Uncategorized";
		String unassignedLocation = pt ? "Sem localização" : "Unassigned location";

		List<CountSlice> byCategory = aggregateTopSlices(
			ctx.assets(),
			a -> a.categoryId() != null ? ctx.categoriesById().getOrDefault(a.categoryId(), unassignedCategory) : unassignedCategory,
			pt ? "Outros" : "Other"
		);
		List<CountSlice> byLocation = aggregateTopSlices(
			ctx.assets(),
			a -> a.currentLocationId() != null ? ctx.locationsById().getOrDefault(a.currentLocationId(), unassignedLocation) : unassignedLocation,
			pt ? "Outros" : "Other"
		);

		int maxRows = Math.max(byCategory.size(), byLocation.size());
		float gap = 14f;
		float boxW = (CONTENT_WIDTH - gap) / 2f;
		float rowH = 14f;
		float boxH = 22f + (maxRows * rowH) + 6f;

		cursor.ensureSpace(boxH + 16f);

		float topY = cursor.y;
		drawBreakdownBox(cursor, MARGIN, topY, boxW, boxH, pt ? "Distribuição por Categoria" : "Breakdown by Category", byCategory, ctx.assets().size(), rowH);
		drawBreakdownBox(cursor, MARGIN + boxW + gap, topY, boxW, boxH, pt ? "Distribuição por Localização" : "Breakdown by Location", byLocation, ctx.assets().size(), rowH);

		cursor.y = topY - boxH - 16f;
	}

	private void drawBreakdownBox(
		PdfCursor cursor,
		float x,
		float topY,
		float width,
		float height,
		String title,
		List<CountSlice> slices,
		int total,
		float rowH
	) throws IOException {
		float bottomY = topY - height;
		fillRect(cursor.stream, x, topY - 19f, width, 19f, SLATE_100);
		strokeRect(cursor.stream, x, bottomY, width, height, SLATE_200, 0.7f);
		drawHorizontalLine(cursor.stream, x, topY - 19f, x + width, SLATE_200, 0.5f);
		drawText(cursor.stream, cursor.fontBold, 8.5f, SLATE_900, x + 8f, topY - 13f, title);

		float rowY = topY - 31f;
		for (CountSlice slice : slices) {
			int pct = total > 0 ? Math.round((slice.count() * 100f) / total) : 0;
			drawText(
				cursor.stream,
				cursor.fontRegular,
				8f,
				SLATE_700,
				x + 8f,
				rowY,
				truncate(cursor.fontRegular, 8f, slice.name(), width - 75f)
			);
			String countLabel = slice.count() + " (" + pct + "%)";
			float labelWidth = measureTextWidth(cursor.fontBold, 8f, countLabel);
			drawText(cursor.stream, cursor.fontBold, 8f, SLATE_900, x + width - 8f - labelWidth, rowY, countLabel);
			rowY -= rowH;
		}
	}

	private void drawInventoryTable(PdfCursor cursor, PdfReportContext ctx) throws IOException {
		boolean pt = ctx.portuguese();
		cursor.ensureSpace(50f);

		drawText(
			cursor.stream,
			cursor.fontBold,
			10.5f,
			SLATE_900,
			MARGIN,
			cursor.y,
			pt ? "Inventário Detalhado" : "Asset Inventory Details"
		);
		cursor.y -= 10f;

		List<ColumnDef> columns = buildColumns(pt, ctx.includePersonalData());
		drawTableHeader(cursor, columns);

		if (ctx.assets().isEmpty()) {
			cursor.y -= 16f;
			drawText(
				cursor.stream,
				cursor.fontRegular,
				8.5f,
				SLATE_500,
				MARGIN + 6f,
				cursor.y,
				pt ? "Nenhum ativo encontrado para os critérios selecionados." : "No assets found for the selected criteria."
			);
			return;
		}

		float rowHeight = 17f;
		for (int i = 0; i < ctx.assets().size(); i++) {
			if (cursor.y - rowHeight < MIN_CONTENT_Y) {
				cursor.startNewPage();
				drawTableHeader(cursor, columns);
			}

			Asset asset = ctx.assets().get(i);
			float rowBottomY = cursor.y - rowHeight;
			if (i % 2 == 1) {
				fillRect(cursor.stream, MARGIN, rowBottomY, CONTENT_WIDTH, rowHeight, SLATE_50);
			}

			List<String> values = extractRowValues(asset, ctx);
			float cellX = MARGIN;
			for (int c = 0; c < columns.size(); c++) {
				ColumnDef col = columns.get(c);
				String val = c < values.size() && values.get(c) != null ? values.get(c) : "—";
				String fitted = truncate(cursor.fontRegular, 7.8f, val, col.width() - 8f);
				drawText(cursor.stream, cursor.fontRegular, 7.8f, SLATE_900, cellX + 4f, rowBottomY + 5f, fitted);
				cellX += col.width();
			}

			drawHorizontalLine(cursor.stream, MARGIN, rowBottomY, MARGIN + CONTENT_WIDTH, SLATE_200, 0.4f);
			cursor.y = rowBottomY;
		}
	}

	private void drawTableHeader(PdfCursor cursor, List<ColumnDef> columns) throws IOException {
		float headerH = 20f;
		float bottomY = cursor.y - headerH;
		fillRect(cursor.stream, MARGIN, bottomY, CONTENT_WIDTH, headerH, SLATE_900);

		float cellX = MARGIN;
		for (ColumnDef col : columns) {
			String label = truncate(cursor.fontBold, 8f, col.label(), col.width() - 8f);
			drawText(cursor.stream, cursor.fontBold, 8f, Color.WHITE, cellX + 4f, bottomY + 6.5f, label);
			cellX += col.width();
		}

		cursor.y = bottomY;
	}

	private List<ColumnDef> buildColumns(boolean pt, boolean includePersonalData) {
		if (includePersonalData) {
			return List.of(
				new ColumnDef(pt ? "Tag" : "Tag", 72f),
				new ColumnDef(pt ? "Ativo" : "Asset", 142f),
				new ColumnDef(pt ? "Categoria" : "Category", 92f),
				new ColumnDef(pt ? "Fabricante" : "Manufacturer", 86f),
				new ColumnDef(pt ? "Localização" : "Location", 96f),
				new ColumnDef(pt ? "Status" : "Status", 78f),
				new ColumnDef(pt ? "Responsável" : "Assignee", 125f),
				new ColumnDef(pt ? "Garantia" : "Warranty", CONTENT_WIDTH - 691f)
			);
		}
		return List.of(
			new ColumnDef(pt ? "Tag" : "Tag", 78f),
			new ColumnDef(pt ? "Ativo" : "Asset", 185f),
			new ColumnDef(pt ? "Categoria" : "Category", 112f),
			new ColumnDef(pt ? "Fabricante" : "Manufacturer", 104f),
			new ColumnDef(pt ? "Localização" : "Location", 116f),
			new ColumnDef(pt ? "Status" : "Status", 92f),
			new ColumnDef(pt ? "Garantia" : "Warranty", CONTENT_WIDTH - 687f)
		);
	}

	private List<String> extractRowValues(Asset asset, PdfReportContext ctx) {
		boolean pt = ctx.portuguese();
		String category = asset.categoryId() != null ? ctx.categoriesById().getOrDefault(asset.categoryId(), "—") : "—";
		String manufacturer = asset.manufacturerId() != null ? ctx.manufacturersById().getOrDefault(asset.manufacturerId(), "—") : "—";
		String location = asset.currentLocationId() != null ? ctx.locationsById().getOrDefault(asset.currentLocationId(), "—") : "—";
		String statusLabel = localizeStatus(asset.status(), pt);
		String warranty = asset.warrantyExpiryDate() != null
			? (pt ? PT_DATE_FMT : EN_DATE_FMT).format(asset.warrantyExpiryDate())
			: "—";

		List<String> row = new ArrayList<>(8);
		row.add(asset.assetTag());
		row.add(asset.displayName() != null && !asset.displayName().isBlank() ? asset.displayName() : asset.assetTag());
		row.add(category);
		row.add(manufacturer);
		row.add(location);
		row.add(statusLabel);
		if (ctx.includePersonalData()) {
			row.add(asset.currentAssignedPersonName() != null ? asset.currentAssignedPersonName() : "—");
		}
		row.add(warranty);
		return row;
	}

	private void drawFooters(PDDocument document, PDType1Font fontRegular, PdfReportContext ctx) throws IOException {
		boolean pt = ctx.portuguese();
		int totalPages = document.getNumberOfPages();
		String formattedTs = formatTimestamp(ctx.generatedAt(), ctx.timeZone(), pt);
		String governanceNotice = pt
			? String.format("Uso interno  •  Emitido por %s em %s  •  Sujeito à LGPD (Lei nº 13.709/2018)", ctx.issuerEmail(), formattedTs)
			: String.format("Internal use  •  Issued by %s at %s  •  Subject to LGPD / Data Protection", ctx.issuerEmail(), formattedTs);

		for (int i = 0; i < totalPages; i++) {
			PDPage page = document.getPage(i);
			try (PDPageContentStream footerStream = new PDPageContentStream(
				document, page, PDPageContentStream.AppendMode.APPEND, true, true
			)) {
				drawHorizontalLine(footerStream, MARGIN, FOOTER_Y + 12f, MARGIN + CONTENT_WIDTH, SLATE_200, 0.5f);
				drawText(
					footerStream,
					fontRegular,
					7.5f,
					SLATE_500,
					MARGIN,
					FOOTER_Y,
					truncate(fontRegular, 7.5f, governanceNotice, CONTENT_WIDTH - 100f)
				);
				String pageLabel = pt
					? String.format("Página %d de %d", i + 1, totalPages)
					: String.format("Page %d of %d", i + 1, totalPages);
				float w = measureTextWidth(fontRegular, 7.5f, pageLabel);
				drawText(footerStream, fontRegular, 7.5f, SLATE_500, MARGIN + CONTENT_WIDTH - w, FOOTER_Y, pageLabel);
			}
		}
	}

	private static String formatTimestamp(Instant generatedAt, ZoneId timeZone, boolean pt) {
		ZoneId zone = timeZone != null ? timeZone : ZoneOffset.UTC;
		String base = (pt ? PT_BASE_TS_FMT : EN_BASE_TS_FMT).withZone(zone).format(generatedAt);
		if (ZoneOffset.UTC.equals(zone) || "UTC".equalsIgnoreCase(zone.getId()) || "Z".equalsIgnoreCase(zone.getId())) {
			return base + " UTC";
		}
		String offset = OFFSET_FMT.withZone(zone).format(generatedAt);
		return base + " (" + offset + ")";
	}

	private static String localizeStatus(AssetStatus status, boolean pt) {
		return switch (status) {
			case ASSIGNED -> pt ? "Atribuído" : "Assigned";
			case IN_STOCK -> pt ? "Em Estoque" : "In Stock";
			case IN_MAINTENANCE -> pt ? "Em Manutenção" : "Maintenance";
			case RETIRED -> pt ? "Aposentado" : "Retired";
		};
	}

	private List<CountSlice> aggregateTopSlices(
		List<Asset> assets,
		java.util.function.Function<Asset, String> labelFn,
		String otherLabel
	) {
		Map<String, Integer> counts = new LinkedHashMap<>();
		for (Asset asset : assets) {
			String key = labelFn.apply(asset);
			counts.merge(key, 1, Integer::sum);
		}
		List<CountSlice> sorted = counts.entrySet().stream()
			.map(e -> new CountSlice(e.getKey(), e.getValue()))
			.sorted(Comparator.comparingInt(CountSlice::count).reversed().thenComparing(CountSlice::name))
			.toList();

		if (sorted.size() <= 6) {
			return sorted;
		}

		List<CountSlice> top = new ArrayList<>(6);
		for (int i = 0; i < 5; i++) {
			top.add(sorted.get(i));
		}
		int otherSum = 0;
		for (int i = 5; i < sorted.size(); i++) {
			otherSum += sorted.get(i).count();
		}
		top.add(new CountSlice(otherLabel, otherSum));
		return top;
	}

	private static void fillRect(PDPageContentStream stream, float x, float y, float w, float h, Color color) throws IOException {
		stream.setNonStrokingColor(color);
		stream.addRect(x, y, w, h);
		stream.fill();
	}

	private static void strokeRect(PDPageContentStream stream, float x, float y, float w, float h, Color color, float lineWidth) throws IOException {
		stream.setStrokingColor(color);
		stream.setLineWidth(lineWidth);
		stream.addRect(x, y, w, h);
		stream.stroke();
	}

	private static void drawHorizontalLine(PDPageContentStream stream, float x1, float y, float x2, Color color, float lineWidth) throws IOException {
		stream.setStrokingColor(color);
		stream.setLineWidth(lineWidth);
		stream.moveTo(x1, y);
		stream.lineTo(x2, y);
		stream.stroke();
	}

	private static void drawText(
		PDPageContentStream stream,
		PDType1Font font,
		float size,
		Color color,
		float x,
		float y,
		String text
	) throws IOException {
		String safe = sanitizeWinAnsi(font, text);
		stream.beginText();
		stream.setFont(font, size);
		stream.setNonStrokingColor(color);
		stream.newLineAtOffset(x, y);
		stream.showText(safe);
		stream.endText();
	}

	private static float measureTextWidth(PDType1Font font, float fontSize, String text) throws IOException {
		String safe = sanitizeWinAnsi(font, text);
		return (font.getStringWidth(safe) / 1000f) * fontSize;
	}

	private static String truncate(PDType1Font font, float fontSize, String rawText, float maxWidth) throws IOException {
		String text = sanitizeWinAnsi(font, rawText);
		if (measureTextWidth(font, fontSize, text) <= maxWidth) {
			return text;
		}
		String ellipsis = "...";
		int len = text.length();
		while (len > 0 && measureTextWidth(font, fontSize, text.substring(0, len) + ellipsis) > maxWidth) {
			len--;
		}
		return len > 0 ? text.substring(0, len) + ellipsis : ellipsis;
	}

	private static String sanitizeWinAnsi(PDType1Font font, String value) {
		if (value == null) {
			return "—";
		}
		String normalized = value.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
		StringBuilder sanitized = new StringBuilder(normalized.length());
		int index = 0;
		while (index < normalized.length()) {
			int codePoint = normalized.codePointAt(index);
			index += Character.charCount(codePoint);
			if (Character.isISOControl(codePoint)) {
				sanitized.append(' ');
				continue;
			}
			String glyph = new String(Character.toChars(codePoint));
			try {
				font.encode(glyph);
				sanitized.append(glyph);
			} catch (Exception ignored) {
				sanitized.append('-');
			}
		}
		return sanitized.toString();
	}

	private record KpiItem(String label, String value, Color accent) {}
	private record CountSlice(String name, int count) {}
	private record ColumnDef(String label, float width) {}

	private static final class PdfCursor {
		private final PDDocument document;
		private final PDType1Font fontBold;
		private final PDType1Font fontRegular;
		private PDPageContentStream stream;
		private float y;

		private PdfCursor(PDDocument document, PDType1Font fontBold, PDType1Font fontRegular) {
			this.document = document;
			this.fontBold = fontBold;
			this.fontRegular = fontRegular;
		}

		private void startNewPage() throws IOException {
			closeStream();
			PDPage page = new PDPage(new PDRectangle(PAGE_WIDTH, PAGE_HEIGHT));
			document.addPage(page);
			this.stream = new PDPageContentStream(document, page);
			this.y = PAGE_HEIGHT - MARGIN;
		}

		private void ensureSpace(float neededHeight) throws IOException {
			if (y - neededHeight < MIN_CONTENT_Y) {
				startNewPage();
			}
		}

		private void closeStream() throws IOException {
			if (stream != null) {
				stream.close();
				stream = null;
			}
		}
	}
}
