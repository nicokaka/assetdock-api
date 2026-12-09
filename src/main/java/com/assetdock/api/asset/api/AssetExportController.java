package com.assetdock.api.asset.api;

import com.assetdock.api.asset.application.AssetExportFormat;
import com.assetdock.api.asset.application.AssetExportRequest;
import com.assetdock.api.asset.application.AssetExportService;
import com.assetdock.api.security.auth.AuthenticatedUserPrincipal;
import java.io.IOException;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/assets/export")
public class AssetExportController {

	private final AssetExportService assetExportService;

	public AssetExportController(AssetExportService assetExportService) {
		this.assetExportService = assetExportService;
	}

	@GetMapping
	public ResponseEntity<byte[]> exportAssets(
			@AuthenticationPrincipal AuthenticatedUserPrincipal principal,
			@RequestParam(required = false, defaultValue = "csv") String format,
			@RequestParam(required = false, defaultValue = "false") boolean includePersonalData,
			@RequestParam(required = false, defaultValue = "pt-BR") String lang,
			@RequestParam(required = false) String status,
			@RequestParam(required = false) String search,
			@RequestParam(required = false) UUID categoryId,
			@RequestParam(required = false) UUID locationId,
			@RequestParam(required = false) String tz) throws IOException {
		assetExportService.validateAccess(principal);
		AssetExportFormat exportFormat = AssetExportFormat.fromParam(format);

		AssetExportService.ExportedAssetFile file = assetExportService.exportFile(
				principal,
				new AssetExportRequest(
						exportFormat,
						includePersonalData,
						lang,
						status,
						search,
						categoryId,
						locationId,
						tz));

		return ResponseEntity.ok()
				.contentType(MediaType.parseMediaType(file.contentType()))
				.contentLength(file.content().length)
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.fileName() + "\"")
				.body(file.content());
	}
}
