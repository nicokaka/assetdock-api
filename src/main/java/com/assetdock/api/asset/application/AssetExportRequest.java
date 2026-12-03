package com.assetdock.api.asset.application;

import java.util.UUID;

public record AssetExportRequest(
	AssetExportFormat format,
	boolean includePersonalData,
	String lang,
	String status,
	String search,
	UUID categoryId,
	UUID locationId
) {
}
