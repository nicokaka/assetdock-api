package com.assetdock.api.asset.application;

import java.util.UUID;

public record AssetExportRequest(
	AssetExportFormat format,
	boolean includePersonalData,
	String lang,
	String status,
	String search,
	UUID categoryId,
	UUID locationId,
	String timeZone
) {
	public AssetExportRequest(
		AssetExportFormat format,
		boolean includePersonalData,
		String lang,
		String status,
		String search,
		UUID categoryId,
		UUID locationId
	) {
		this(format, includePersonalData, lang, status, search, categoryId, locationId, null);
	}
}
