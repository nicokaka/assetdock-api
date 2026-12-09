package com.assetdock.api.asset.application;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.springframework.stereotype.Service;

@Service
public class AssetLabelService {

	private static final int QR_SIZE = 250;
	private static final float LABEL_WIDTH = 300f;
	private static final float LABEL_HEIGHT = 150f;
	private static final float CARD_MARGIN = 8f;
	private static final float TEXT_X = 20f;
	private static final float TEXT_MAX_WIDTH = 158f;

	private static final Color INK_PRIMARY = new Color(17, 24, 39);
	private static final Color INK_SECONDARY = new Color(55, 65, 81);
	private static final Color INK_MUTED = new Color(107, 114, 128);
	private static final Color BORDER_OUTER = new Color(203, 213, 225);
	private static final Color RULE_LIGHT = new Color(229, 231, 235);

	public byte[] generateQrCodePng(String assetTag) {
		try {
			QRCodeWriter qrCodeWriter = new QRCodeWriter();
			BitMatrix bitMatrix = qrCodeWriter.encode(assetTag, BarcodeFormat.QR_CODE, QR_SIZE, QR_SIZE);

			ByteArrayOutputStream pngOutputStream = new ByteArrayOutputStream();
			MatrixToImageWriter.writeToStream(bitMatrix, "PNG", pngOutputStream);
			return pngOutputStream.toByteArray();
		} catch (Exception e) {
			throw new RuntimeException("Failed to generate QR Code", e);
		}
	}

	public byte[] generateLabelPdf(String assetTag, String displayName, String serialNumber) {
		try (PDDocument document = new PDDocument()) {
			PDPage page = new PDPage(new PDRectangle(LABEL_WIDTH, LABEL_HEIGHT));
			document.addPage(page);

			PDType1Font fontBold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
			PDType1Font fontRegular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

			try (PDPageContentStream contentStream = new PDPageContentStream(document, page)) {
				// Outer crisp hairline card & left industrial stripe
				float cardW = LABEL_WIDTH - (CARD_MARGIN * 2);
				float cardH = LABEL_HEIGHT - (CARD_MARGIN * 2);
				contentStream.setStrokingColor(BORDER_OUTER);
				contentStream.setLineWidth(0.6f);
				contentStream.addRect(CARD_MARGIN, CARD_MARGIN, cardW, cardH);
				contentStream.stroke();

				contentStream.setNonStrokingColor(INK_PRIMARY);
				contentStream.addRect(CARD_MARGIN, CARD_MARGIN, 3.5f, cardH);
				contentStream.fill();

				// Micro eyebrow & divider rule
				drawText(contentStream, fontBold, 6.5f, INK_MUTED, TEXT_X, 127f, "ASSETDOCK  |  ASSET TAG");
				contentStream.setStrokingColor(RULE_LIGHT);
				contentStream.setLineWidth(0.5f);
				contentStream.moveTo(TEXT_X, 120f);
				contentStream.lineTo(TEXT_X + TEXT_MAX_WIDTH, 120f);
				contentStream.stroke();

				// Asset tag & display name safely truncated away from QR box
				String safeTag = assetTag != null && !assetTag.isBlank() ? assetTag : "N/A";
				drawText(
					contentStream,
					fontBold,
					14.5f,
					INK_PRIMARY,
					TEXT_X,
					95f,
					truncate(fontBold, 14.5f, safeTag, TEXT_MAX_WIDTH)
				);

				String safeDisplayName = displayName != null && !displayName.isBlank() ? displayName : "—";
				drawText(
					contentStream,
					fontRegular,
					8.8f,
					INK_SECONDARY,
					TEXT_X,
					75f,
					truncate(fontRegular, 8.8f, safeDisplayName, TEXT_MAX_WIDTH)
				);

				// Bottom serial block
				drawText(contentStream, fontBold, 6.2f, INK_MUTED, TEXT_X, 40f, "SERIAL");
				String safeSerial = serialNumber != null && !serialNumber.isBlank() ? serialNumber : "N/A";
				drawText(
					contentStream,
					fontRegular,
					8.5f,
					INK_PRIMARY,
					TEXT_X,
					28f,
					truncate(fontRegular, 8.5f, safeSerial, TEXT_MAX_WIDTH)
				);

				// Framed QR code with 4pt quiet padding
				contentStream.setStrokingColor(RULE_LIGHT);
				contentStream.setLineWidth(0.5f);
				contentStream.addRect(188f, 24f, 96f, 96f);
				contentStream.stroke();

				byte[] qrCodeBytes = generateQrCodePng(safeTag);
				PDImageXObject pdImage = PDImageXObject.createFromByteArray(document, qrCodeBytes, "QR Code");
				contentStream.drawImage(pdImage, 192f, 28f, 88f, 88f);
			}

			ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
			document.save(outputStream, CompressParameters.NO_COMPRESSION);
			return outputStream.toByteArray();
		} catch (Exception e) {
			throw new RuntimeException("Failed to generate Label PDF", e);
		}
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

	private static String truncate(PDType1Font font, float fontSize, String rawText, float maxWidth) throws IOException {
		String text = sanitizeWinAnsi(font, rawText);
		if (maxWidth <= 0f) {
			return "";
		}
		if ((font.getStringWidth(text) / 1000f) * fontSize <= maxWidth) {
			return text;
		}
		String ellipsis = "...";
		int len = text.length();
		while (len > 0 && (font.getStringWidth(text.substring(0, len) + ellipsis) / 1000f) * fontSize > maxWidth) {
			len--;
		}
		return len > 0 ? text.substring(0, len) + ellipsis : ellipsis;
	}

	private static String sanitizeWinAnsi(PDType1Font font, String value) {
		if (value == null) {
			return "N/A";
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
				sanitized.append('?');
			}
		}
		return sanitized.toString();
	}
}
