package com.assetdock.api.asset.application;

import java.util.Locale;

public enum AssetExportFormat {
	CSV("text/csv; charset=UTF-8", ".csv"),
	XLSX("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", ".xlsx"),
	PDF("application/pdf", ".pdf");

	private final String contentType;
	private final String extension;

	AssetExportFormat(String contentType, String extension) {
		this.contentType = contentType;
		this.extension = extension;
	}

	public String contentType() {
		return contentType;
	}

	public String extension() {
		return extension;
	}

	public static AssetExportFormat fromParam(String value) {
		if (value == null || value.isBlank()) {
			return CSV;
		}
		try {
			return AssetExportFormat.valueOf(value.trim().toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException ex) {
			throw new InvalidAssetRequestException("Unsupported export format: " + value.trim());
		}
	}
}
