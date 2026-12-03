package com.assetdock.api.asset.api;

import com.assetdock.api.asset.application.AssetExportFormat;
import com.assetdock.api.asset.application.AssetExportRequest;
import com.assetdock.api.asset.application.AssetExportService;
import com.assetdock.api.security.auth.AuthenticatedUserPrincipal;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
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
	public void exportAssets(
		@AuthenticationPrincipal AuthenticatedUserPrincipal principal,
		@RequestParam(required = false, defaultValue = "csv") String format,
		@RequestParam(required = false, defaultValue = "false") boolean includePersonalData,
		@RequestParam(required = false, defaultValue = "pt-BR") String lang,
		@RequestParam(required = false) String status,
		@RequestParam(required = false) String search,
		@RequestParam(required = false) UUID categoryId,
		@RequestParam(required = false) UUID locationId,
		HttpServletResponse response
	) throws IOException {
		assetExportService.validateAccess(principal);
		AssetExportFormat exportFormat = AssetExportFormat.fromParam(format);

		String fileName = switch (exportFormat) {
			case PDF -> "assets-report.pdf";
			case XLSX -> "assets-export.xlsx";
			case CSV -> "assets-export.csv";
		};

		response.setContentType(exportFormat.contentType());
		response.setHeader("Content-Disposition", "attachment; filename=\"" + fileName + "\"");

		assetExportService.export(
			principal,
			new AssetExportRequest(
				exportFormat,
				includePersonalData,
				lang,
				status,
				search,
				categoryId,
				locationId
			),
			response.getOutputStream()
		);
	}
}
