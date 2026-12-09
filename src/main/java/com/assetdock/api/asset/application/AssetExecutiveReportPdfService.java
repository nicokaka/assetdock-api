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
	private static final float MARGIN = 40f;
	private static final float CONTENT_WIDTH = PAGE_WIDTH - (MARGIN * 2);
	private static final float FOOTER_Y = 26f;
	private static final float MIN_CONTENT_Y = 50f;

	private static final Color INK_PRIMARY = new Color(17, 24, 39);       // #111827
	private static final Color INK_SECONDARY = new Color(55, 65, 81);     // #374151
	private static final Color INK_MUTED = new Color(107, 114, 128);      // #6B7280
	private static final Color RULE_STRONG = new Color(31, 41, 55);       // #1F2937
	private static final Color RULE_LIGHT = new Color(229, 231, 235);     // #E5E7EB
	private static final Color SURFACE_SUBTLE = new Color(249, 250, 251); // #F9FAFB
	private static final Color BAR_FILL = new Color(55, 65, 81);          // #374151
	private static final Color BAR_TRACK = new Color(243, 244, 246);      // #F3F4F6

	private static final Color STATUS_ASSIGNED = new Color(4, 120, 87);
	private static final Color STATUS_IN_STOCK = new Color(29, 78, 216);
	private static final Color STATUS_MAINTENANCE = new Color(180, 83, 9);
	private static final Color STATUS_RETIRED = new Color(156, 163, 175);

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

			drawEditorialHeader(cursor, context);
			drawKpiStrip(cursor, context);
			drawDistributionSection(cursor, context);
			drawInventoryTable(cursor, context);
			cursor.closeStream();

			drawFooters(document, fontRegular, context);
			document.save(outputStream, CompressParameters.NO_COMPRESSION);
		}
	}

	private void drawEditorialHeader(PdfCursor cursor, PdfReportContext ctx) throws IOException {
		boolean pt = ctx.portuguese();
		float topY = cursor.y;
		float rightEdge = MARGIN + CONTENT_WIDTH;

		String orgTitle = resolveOrgTitle(ctx);
		String reportTitle = resolveReportTitle(pt);

		String line1 = (pt ? "Emissão: " : "Generated: ") + formatTimestamp(ctx.generatedAt(), ctx.timeZone(), pt);
		String line2 = (pt ? "Emitido por: " : "Issued by: ") + (ctx.issuerEmail() != null ? ctx.issuerEmail() : "—");
		String line3 = ctx.includePersonalData()
			? (pt ? "LGPD: Inclui responsável" : "Privacy: Includes assignee")
			: (pt ? "LGPD: Sem dados pessoais" : "Privacy: Anonymized (No PII)");

		float w1 = measureTextWidth(cursor.fontRegular, 8f, line1);
		float w2 = measureTextWidth(cursor.fontRegular, 8f, line2);
		float w3 = measureTextWidth(cursor.fontBold, 7.8f, line3);
		float rightBlockW = Math.min(270f, Math.max(170f, Math.max(w1, Math.max(w2, w3))));
		float leftMaxWidth = CONTENT_WIDTH - rightBlockW - 24f;

		String eyebrow = "ASSETDOCK  |  " + orgTitle.toUpperCase(Locale.ROOT);
		drawText(
			cursor.stream,
			cursor.fontBold,
			7.5f,
			INK_MUTED,
			MARGIN,
			topY - 8f,
			truncate(cursor.fontBold, 7.5f, eyebrow, leftMaxWidth)
		);

		drawText(
			cursor.stream,
			cursor.fontBold,
			17.5f,
			INK_PRIMARY,
			MARGIN,
			topY - 28f,
			truncate(cursor.fontBold, 17.5f, reportTitle, leftMaxWidth)
		);

		String subtitle = ctx.activeFiltersSummary() != null
			? (pt ? "Filtros ativos: " : "Active filters: ") + ctx.activeFiltersSummary()
			: (pt ? "Visão consolidada do inventário de ativos" : "Consolidated organization asset inventory");
		drawText(
			cursor.stream,
			cursor.fontRegular,
			8.2f,
			INK_MUTED,
			MARGIN,
			topY - 43f,
			truncate(cursor.fontRegular, 8.2f, subtitle, leftMaxWidth)
		);

		drawRightAlignedText(cursor.stream, cursor.fontRegular, 8f, INK_SECONDARY, rightEdge, topY - 10f, line1, rightBlockW);
		drawRightAlignedText(cursor.stream, cursor.fontRegular, 8f, INK_MUTED, rightEdge, topY - 23f, line2, rightBlockW);
		drawRightAlignedText(cursor.stream, cursor.fontBold, 7.8f, INK_SECONDARY, rightEdge, topY - 36f, line3, rightBlockW);

		float ruleY = topY - 54f;
		drawHorizontalLine(cursor.stream, MARGIN, ruleY, rightEdge, RULE_STRONG, 1.2f);
		cursor.y = ruleY - 14f;
	}

	private void drawKpiStrip(PdfCursor cursor, PdfReportContext ctx) throws IOException {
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

		List<KpiMetric> metrics = List.of(
			new KpiMetric(pt ? "TOTAL DE ATIVOS" : "TOTAL ASSETS", String.valueOf(total), null),
			new KpiMetric(pt ? "OPERACIONAIS" : "OPERATIONAL", String.valueOf(operational), "(" + operationalPct + "%)"),
			new KpiMetric(pt ? "ATRIBUÍDOS" : "ASSIGNED", String.valueOf(assigned), null),
			new KpiMetric(pt ? "EM ESTOQUE" : "IN STOCK", String.valueOf(inStock), null),
			new KpiMetric(pt ? "MANUTENÇÃO" : "MAINTENANCE", String.valueOf(inMaintenance), null)
		);

		float stripH = 44f;
		float bottomY = cursor.y - stripH;
		float colW = CONTENT_WIDTH / metrics.size();

		for (int i = 0; i < metrics.size(); i++) {
			float colX = MARGIN + (i * colW);
			if (i > 0) {
				drawVerticalLine(cursor.stream, colX, bottomY + 4f, cursor.y - 4f, RULE_LIGHT, 0.5f);
			}
			float padX = (i == 0) ? 2f : 14f;
			KpiMetric m = metrics.get(i);
			drawText(cursor.stream, cursor.fontBold, 7f, INK_MUTED, colX + padX, cursor.y - 12f, m.label());
			drawText(cursor.stream, cursor.fontBold, 17f, INK_PRIMARY, colX + padX, cursor.y - 34f, m.value());
			if (m.suffix() != null) {
				float valueW = measureTextWidth(cursor.fontBold, 17f, m.value());
				drawText(cursor.stream, cursor.fontRegular, 9.5f, INK_MUTED, colX + padX + valueW + 5f, cursor.y - 34f, m.suffix());
			}
		}

		drawHorizontalLine(cursor.stream, MARGIN, bottomY, MARGIN + CONTENT_WIDTH, RULE_LIGHT, 0.6f);

		String secondarySummary = pt
			? String.format("Aposentados: %d   |   Garantias vencidas ou vencendo em 90 dias: %d", retired, expiringSoonOrExpired)
			: String.format("Retired: %d   |   Warranties expired or expiring within 90 days: %d", retired, expiringSoonOrExpired);
		drawText(
			cursor.stream,
			cursor.fontRegular,
			7.8f,
			INK_MUTED,
			MARGIN,
			bottomY - 13f,
			truncate(cursor.fontRegular, 7.8f, secondarySummary, CONTENT_WIDTH)
		);

		cursor.y = bottomY - 31f;
	}

	private void drawDistributionSection(PdfCursor cursor, PdfReportContext ctx) throws IOException {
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
		float gap = 28f;
		float colW = (CONTENT_WIDTH - gap) / 2f;
		float rowH = 16.5f;
		float headerBlockH = 18f;
		float sectionH = headerBlockH + (maxRows * rowH) + 6f;

		cursor.ensureSpace(sectionH + 14f);

		float topY = cursor.y;
		drawDistributionColumn(
			cursor,
			MARGIN,
			topY,
			colW,
			pt ? "DISTRIBUIÇÃO POR CATEGORIA" : "BREAKDOWN BY CATEGORY",
			byCategory,
			ctx.assets().size(),
			rowH
		);
		drawDistributionColumn(
			cursor,
			MARGIN + colW + gap,
			topY,
			colW,
			pt ? "DISTRIBUIÇÃO POR LOCALIZAÇÃO" : "BREAKDOWN BY LOCATION",
			byLocation,
			ctx.assets().size(),
			rowH
		);

		cursor.y = topY - sectionH - 14f;
	}

	private void drawDistributionColumn(
		PdfCursor cursor,
		float x,
		float topY,
		float width,
		String title,
		List<CountSlice> slices,
		int total,
		float rowH
	) throws IOException {
		drawText(cursor.stream, cursor.fontBold, 8f, INK_PRIMARY, x, topY - 10f, title);
		drawHorizontalLine(cursor.stream, x, topY - 16f, x + width, RULE_STRONG, 0.8f);

		float barW = 56f;
		float barH = 3.2f;
		float statsReservedW = 66f;
		float labelMaxW = width - barW - statsReservedW - 14f;

		float currentTop = topY - 16f;
		for (CountSlice slice : slices) {
			float rowBottom = currentTop - rowH;
			float textY = rowBottom + 5f;
			int pct = total > 0 ? Math.round((slice.count() * 100f) / total) : 0;

			drawText(
				cursor.stream,
				cursor.fontRegular,
				8.2f,
				INK_SECONDARY,
				x + 2f,
				textY,
				truncate(cursor.fontRegular, 8.2f, slice.name(), labelMaxW)
			);

			float barX = x + width - statsReservedW - barW - 4f;
			float barY = rowBottom + 6.5f;
			fillRect(cursor.stream, barX, barY, barW, barH, BAR_TRACK);
			float filledW = total > 0 ? Math.max(2f, (barW * slice.count()) / total) : 0f;
			if (filledW > 0f) {
				fillRect(cursor.stream, barX, barY, filledW, barH, BAR_FILL);
			}

			String pctLabel = " (" + pct + "%)";
			float pctW = measureTextWidth(cursor.fontRegular, 7.8f, pctLabel);
			String countText = String.valueOf(slice.count());
			float countW = measureTextWidth(cursor.fontBold, 8f, countText);

			float rightEdge = x + width - 2f;
			drawText(cursor.stream, cursor.fontRegular, 7.8f, INK_MUTED, rightEdge - pctW, textY, pctLabel);
			drawText(cursor.stream, cursor.fontBold, 8f, INK_PRIMARY, rightEdge - pctW - countW, textY, countText);

			drawHorizontalLine(cursor.stream, x, rowBottom, x + width, RULE_LIGHT, 0.35f);
			currentTop = rowBottom;
		}
	}

	private void drawInventoryTable(PdfCursor cursor, PdfReportContext ctx) throws IOException {
		boolean pt = ctx.portuguese();
		cursor.ensureSpace(58f);

		String sectionTitle = pt ? "INVENTÁRIO DETALHADO" : "ASSET INVENTORY DETAILS";
		int count = ctx.assets().size();
		String countLabel = pt
			? (count == 1 ? "1 registro" : count + " registros")
			: (count == 1 ? "1 record" : count + " records");

		drawText(cursor.stream, cursor.fontBold, 8.5f, INK_PRIMARY, MARGIN, cursor.y - 4f, sectionTitle);
		drawRightAlignedText(
			cursor.stream,
			cursor.fontRegular,
			8f,
			INK_MUTED,
			MARGIN + CONTENT_WIDTH,
			cursor.y - 4f,
			countLabel,
			140f
		);
		cursor.y -= 12f;

		List<ColumnDef> columns = buildColumns(pt, ctx.includePersonalData());
		drawTableHeader(cursor, columns);

		if (ctx.assets().isEmpty()) {
			cursor.y -= 18f;
			drawText(
				cursor.stream,
				cursor.fontRegular,
				8.5f,
				INK_MUTED,
				MARGIN + 6f,
				cursor.y,
				pt ? "Nenhum ativo encontrado para os critérios selecionados." : "No assets found for the selected criteria."
			);
			return;
		}

		float rowHeight = 19.5f;
		for (Asset asset : ctx.assets()) {
			if (cursor.y - rowHeight < MIN_CONTENT_Y) {
				cursor.startNewPage();
				drawContinuationHeader(cursor, ctx);
				drawTableHeader(cursor, columns);
			}

			float rowBottomY = cursor.y - rowHeight;
			float textY = rowBottomY + 6.2f;
			List<String> values = extractRowValues(asset, ctx);

			float cellX = MARGIN;
			for (int c = 0; c < columns.size(); c++) {
				ColumnDef col = columns.get(c);
				String val = c < values.size() && values.get(c) != null && !values.get(c).isBlank() ? values.get(c) : "—";

				if (col.statusColumn()) {
					drawCircle(cursor.stream, cellX + 8.5f, rowBottomY + 8.8f, 2.2f, statusColor(asset.status()));
					String fitted = truncate(cursor.fontRegular, 7.8f, val, col.width() - 21f);
					drawText(cursor.stream, cursor.fontRegular, 7.8f, INK_PRIMARY, cellX + 15f, textY, fitted);
				} else if (col.rightAligned()) {
					drawRightAlignedText(
						cursor.stream,
						cursor.fontRegular,
						7.8f,
						INK_SECONDARY,
						cellX + col.width() - 6f,
						textY,
						val,
						col.width() - 12f
					);
				} else {
					PDType1Font rowFont = (c == 0) ? cursor.fontBold : cursor.fontRegular;
					float fontSize = (c == 1) ? 8f : 7.8f;
					Color textColor = (c <= 1) ? INK_PRIMARY : INK_SECONDARY;
					String fitted = truncate(rowFont, fontSize, val, col.width() - 12f);
					drawText(cursor.stream, rowFont, fontSize, textColor, cellX + 6f, textY, fitted);
				}
				cellX += col.width();
			}

			drawHorizontalLine(cursor.stream, MARGIN, rowBottomY, MARGIN + CONTENT_WIDTH, RULE_LIGHT, 0.4f);
			cursor.y = rowBottomY;
		}
	}

	private void drawContinuationHeader(PdfCursor cursor, PdfReportContext ctx) throws IOException {
		boolean pt = ctx.portuguese();
		String orgTitle = resolveOrgTitle(ctx);
		String reportTitle = resolveReportTitle(pt);
		String rightLabel = pt ? "Inventário Detalhado (continuação)" : "Asset Inventory Details (continued)";

		float rightW = measureTextWidth(cursor.fontRegular, 7.8f, rightLabel);
		drawText(
			cursor.stream,
			cursor.fontBold,
			8f,
			INK_SECONDARY,
			MARGIN,
			cursor.y - 6f,
			truncate(cursor.fontBold, 8f, orgTitle + " — " + reportTitle, CONTENT_WIDTH - rightW - 20f)
		);
		drawRightAlignedText(
			cursor.stream,
			cursor.fontRegular,
			7.8f,
			INK_MUTED,
			MARGIN + CONTENT_WIDTH,
			cursor.y - 6f,
			rightLabel,
			220f
		);
		drawHorizontalLine(cursor.stream, MARGIN, cursor.y - 13f, MARGIN + CONTENT_WIDTH, RULE_LIGHT, 0.6f);
		cursor.y -= 21f;
	}

	private void drawTableHeader(PdfCursor cursor, List<ColumnDef> columns) throws IOException {
		float headerH = 22f;
		float bottomY = cursor.y - headerH;
		fillRect(cursor.stream, MARGIN, bottomY, CONTENT_WIDTH, headerH, SURFACE_SUBTLE);
		drawHorizontalLine(cursor.stream, MARGIN, cursor.y, MARGIN + CONTENT_WIDTH, RULE_STRONG, 1.0f);
		drawHorizontalLine(cursor.stream, MARGIN, bottomY, MARGIN + CONTENT_WIDTH, RULE_STRONG, 0.8f);

		float cellX = MARGIN;
		for (ColumnDef col : columns) {
			String upperLabel = col.label().toUpperCase(Locale.ROOT);
			if (col.rightAligned()) {
				drawRightAlignedText(
					cursor.stream,
					cursor.fontBold,
					7.2f,
					INK_SECONDARY,
					cellX + col.width() - 6f,
					bottomY + 7.5f,
					upperLabel,
					col.width() - 12f
				);
			} else {
				String fitted = truncate(cursor.fontBold, 7.2f, upperLabel, col.width() - 12f);
				drawText(cursor.stream, cursor.fontBold, 7.2f, INK_SECONDARY, cellX + 6f, bottomY + 7.5f, fitted);
			}
			cellX += col.width();
		}

		cursor.y = bottomY;
	}

	private List<ColumnDef> buildColumns(boolean pt, boolean includePersonalData) {
		if (includePersonalData) {
			return List.of(
				new ColumnDef(pt ? "Tag" : "Tag", 68f, false, false),
				new ColumnDef(pt ? "Ativo" : "Asset", 138f, false, false),
				new ColumnDef(pt ? "Categoria" : "Category", 90f, false, false),
				new ColumnDef(pt ? "Fabricante" : "Manufacturer", 84f, false, false),
				new ColumnDef(pt ? "Localização" : "Location", 94f, false, false),
				new ColumnDef(pt ? "Status" : "Status", 78f, true, false),
				new ColumnDef(pt ? "Responsável" : "Assignee", 124f, false, false),
				new ColumnDef(pt ? "Garantia" : "Warranty", CONTENT_WIDTH - 676f, false, true)
			);
		}
		return List.of(
			new ColumnDef(pt ? "Tag" : "Tag", 74f, false, false),
			new ColumnDef(pt ? "Ativo" : "Asset", 182f, false, false),
			new ColumnDef(pt ? "Categoria" : "Category", 110f, false, false),
			new ColumnDef(pt ? "Fabricante" : "Manufacturer", 102f, false, false),
			new ColumnDef(pt ? "Localização" : "Location", 114f, false, false),
			new ColumnDef(pt ? "Status" : "Status", 92f, true, false),
			new ColumnDef(pt ? "Garantia" : "Warranty", CONTENT_WIDTH - 674f, false, true)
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
			? String.format("Uso interno  |  Emitido por %s em %s  |  Conformidade LGPD (Lei nº 13.709/2018)", ctx.issuerEmail(), formattedTs)
			: String.format("Internal use  |  Issued by %s at %s  |  Subject to LGPD / Data Protection", ctx.issuerEmail(), formattedTs);

		for (int i = 0; i < totalPages; i++) {
			PDPage page = document.getPage(i);
			try (PDPageContentStream footerStream = new PDPageContentStream(
				document, page, PDPageContentStream.AppendMode.APPEND, true, true
			)) {
				drawHorizontalLine(footerStream, MARGIN, FOOTER_Y + 12f, MARGIN + CONTENT_WIDTH, RULE_LIGHT, 0.5f);
				drawText(
					footerStream,
					fontRegular,
					7.5f,
					INK_MUTED,
					MARGIN,
					FOOTER_Y,
					truncate(fontRegular, 7.5f, governanceNotice, CONTENT_WIDTH - 100f)
				);
				String pageLabel = pt
					? String.format("Página %d de %d", i + 1, totalPages)
					: String.format("Page %d of %d", i + 1, totalPages);
				float w = measureTextWidth(fontRegular, 7.5f, pageLabel);
				drawText(footerStream, fontRegular, 7.5f, INK_MUTED, MARGIN + CONTENT_WIDTH - w, FOOTER_Y, pageLabel);
			}
		}
	}

	private static String resolveOrgTitle(PdfReportContext ctx) {
		return ctx.organizationName() != null && !ctx.organizationName().isBlank()
			? ctx.organizationName().trim()
			: "AssetDock";
	}

	private static String resolveReportTitle(boolean pt) {
		return pt ? "Relatório Executivo do Parque de Ativos" : "Asset Inventory Executive Report";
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

	private static Color statusColor(AssetStatus status) {
		return switch (status) {
			case ASSIGNED -> STATUS_ASSIGNED;
			case IN_STOCK -> STATUS_IN_STOCK;
			case IN_MAINTENANCE -> STATUS_MAINTENANCE;
			case RETIRED -> STATUS_RETIRED;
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

	private static void drawHorizontalLine(PDPageContentStream stream, float x1, float y, float x2, Color color, float lineWidth) throws IOException {
		stream.setStrokingColor(color);
		stream.setLineWidth(lineWidth);
		stream.moveTo(x1, y);
		stream.lineTo(x2, y);
		stream.stroke();
	}

	private static void drawVerticalLine(PDPageContentStream stream, float x, float y1, float y2, Color color, float lineWidth) throws IOException {
		stream.setStrokingColor(color);
		stream.setLineWidth(lineWidth);
		stream.moveTo(x, y1);
		stream.lineTo(x, y2);
		stream.stroke();
	}

	private static void drawCircle(PDPageContentStream stream, float cx, float cy, float r, Color color) throws IOException {
		float k = 0.55228475f * r;
		stream.setNonStrokingColor(color);
		stream.moveTo(cx + r, cy);
		stream.curveTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r);
		stream.curveTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy);
		stream.curveTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r);
		stream.curveTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy);
		stream.fill();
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

	private static void drawRightAlignedText(
		PDPageContentStream stream,
		PDType1Font font,
		float size,
		Color color,
		float rightEdge,
		float y,
		String text,
		float maxWidth
	) throws IOException {
		String fitted = truncate(font, size, text, maxWidth);
		float w = measureTextWidth(font, size, fitted);
		drawText(stream, font, size, color, rightEdge - w, y, fitted);
	}

	private static float measureTextWidth(PDType1Font font, float fontSize, String text) throws IOException {
		String safe = sanitizeWinAnsi(font, text);
		return (font.getStringWidth(safe) / 1000f) * fontSize;
	}

	private static String truncate(PDType1Font font, float fontSize, String rawText, float maxWidth) throws IOException {
		String text = sanitizeWinAnsi(font, rawText);
		if (maxWidth <= 0f) {
			return "";
		}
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

	private record KpiMetric(String label, String value, String suffix) {}
	private record CountSlice(String name, int count) {}
	private record ColumnDef(String label, float width, boolean statusColumn, boolean rightAligned) {}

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
