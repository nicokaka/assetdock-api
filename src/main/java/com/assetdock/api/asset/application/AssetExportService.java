package com.assetdock.api.asset.application;

import com.assetdock.api.asset.domain.Asset;
import com.assetdock.api.asset.domain.AssetRepository;
import com.assetdock.api.asset.domain.AssetStatus;
import com.assetdock.api.audit.application.AuditLogCommand;
import com.assetdock.api.audit.application.AuditLogService;
import com.assetdock.api.audit.domain.AuditEventType;
import com.assetdock.api.catalog.domain.Category;
import com.assetdock.api.catalog.domain.CategoryRepository;
import com.assetdock.api.catalog.domain.Location;
import com.assetdock.api.catalog.domain.LocationRepository;
import com.assetdock.api.catalog.domain.Manufacturer;
import com.assetdock.api.catalog.domain.ManufacturerRepository;
import com.assetdock.api.organization.domain.Organization;
import com.assetdock.api.organization.domain.OrganizationRepository;
import com.assetdock.api.security.auth.AuthenticatedUserPrincipal;
import com.assetdock.api.security.auth.TenantAccessService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AssetExportService {

	private static final int CHUNK_SIZE = 500;
	private static final int CATALOG_LIMIT = 500;
	private static final int MAX_PDF_XLSX_ROWS = 10_000;
	private static final byte[] UTF8_BOM = new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF };
	private static final DateTimeFormatter PT_DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
	private static final DateTimeFormatter EN_DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

	private final AssetRepository assetRepository;
	private final CategoryRepository categoryRepository;
	private final ManufacturerRepository manufacturerRepository;
	private final LocationRepository locationRepository;
	private final OrganizationRepository organizationRepository;
	private final TenantAccessService tenantAccessService;
	private final AuditLogService auditLogService;
	private final AssetExecutiveReportPdfService pdfReportService;
	private final Clock clock;

	public AssetExportService(
			AssetRepository assetRepository,
			CategoryRepository categoryRepository,
			ManufacturerRepository manufacturerRepository,
			LocationRepository locationRepository,
			OrganizationRepository organizationRepository,
			TenantAccessService tenantAccessService,
			AuditLogService auditLogService,
			AssetExecutiveReportPdfService pdfReportService,
			Clock clock) {
		this.assetRepository = assetRepository;
		this.categoryRepository = categoryRepository;
		this.manufacturerRepository = manufacturerRepository;
		this.locationRepository = locationRepository;
		this.organizationRepository = organizationRepository;
		this.tenantAccessService = tenantAccessService;
		this.auditLogService = auditLogService;
		this.pdfReportService = pdfReportService;
		this.clock = clock;
	}

	public record ExportedAssetFile(byte[] content, String contentType, String fileName) {
	}

	@Transactional(readOnly = true)
	public void validateAccess(AuthenticatedUserPrincipal actor) {
		UUID organizationId = requireActorOrganizationId(actor);
		tenantAccessService.requireAssetExportAccess(actor, organizationId);
	}

	@Transactional
	public void exportCsv(AuthenticatedUserPrincipal actor, OutputStream outputStream) throws IOException {
		ExportedAssetFile file = executeExport(
				actor,
				new AssetExportRequest(AssetExportFormat.CSV, false, "en", null, null, null, null));
		outputStream.write(file.content());
		outputStream.flush();
	}

	@Transactional
	public void export(
			AuthenticatedUserPrincipal actor,
			AssetExportRequest request,
			OutputStream outputStream) throws IOException {
		ExportedAssetFile file = executeExport(actor, request);
		outputStream.write(file.content());
		outputStream.flush();
	}

	@Transactional
	public ExportedAssetFile exportFile(
			AuthenticatedUserPrincipal actor,
			AssetExportRequest request) throws IOException {
		return executeExport(actor, request);
	}

	private ExportedAssetFile executeExport(
			AuthenticatedUserPrincipal actor,
			AssetExportRequest request) throws IOException {
		UUID organizationId = requireActorOrganizationId(actor);
		tenantAccessService.requireAssetExportAccess(actor, organizationId);

		String normalizedStatus = normalizeStatusFilter(request.status());
		String normalizedSearch = request.search() != null && !request.search().isBlank()
				? request.search().trim()
				: null;
		boolean pt = isPortuguese(request.lang());

		Map<UUID, String> categories = categoryRepository.findAllByOrganizationId(organizationId, CATALOG_LIMIT)
				.stream()
				.collect(Collectors.toMap(Category::id, Category::name, (a, b) -> a));
		Map<UUID, String> manufacturers = manufacturerRepository.findAllByOrganizationId(organizationId, CATALOG_LIMIT)
				.stream()
				.collect(Collectors.toMap(Manufacturer::id, Manufacturer::name, (a, b) -> a));
		Map<UUID, String> locations = locationRepository.findAllByOrganizationId(organizationId, CATALOG_LIMIT)
				.stream()
				.collect(Collectors.toMap(Location::id, Location::name, (a, b) -> a));

		List<Asset> assets = loadFilteredAssets(
				organizationId,
				normalizedStatus,
				normalizedSearch,
				request.categoryId(),
				request.locationId(),
				request.format() == AssetExportFormat.CSV ? Integer.MAX_VALUE : MAX_PDF_XLSX_ROWS);

		ByteArrayOutputStream buffer = new ByteArrayOutputStream();
		switch (request.format()) {
			case CSV ->
				writeCsv(buffer, assets, categories, manufacturers, locations, pt, request.includePersonalData());
			case XLSX ->
				writeXlsx(buffer, assets, categories, manufacturers, locations, pt, request.includePersonalData());
			case PDF -> writePdf(
					buffer,
					organizationId,
					actor,
					request,
					normalizedStatus,
					normalizedSearch,
					assets,
					categories,
					manufacturers,
					locations,
					pt);
		}

		recordExportAudit(
				organizationId,
				actor,
				request,
				normalizedStatus,
				normalizedSearch,
				assets.size());

		String fileName = switch (request.format()) {
			case PDF -> "assets-report.pdf";
			case XLSX -> "assets-export.xlsx";
			case CSV -> "assets-export.csv";
		};
		return new ExportedAssetFile(buffer.toByteArray(), request.format().contentType(), fileName);
	}

	private List<Asset> loadFilteredAssets(
			UUID organizationId,
			String status,
			String search,
			UUID categoryId,
			UUID locationId,
			int maxRows) {
		List<Asset> all = new ArrayList<>();
		int offset = 0;
		List<Asset> chunk;
		do {
			int remaining = maxRows == Integer.MAX_VALUE ? CHUNK_SIZE : Math.min(CHUNK_SIZE, maxRows - all.size());
			if (remaining <= 0) {
				break;
			}
			chunk = assetRepository.findAllPaginated(
					organizationId,
					remaining,
					offset,
					status,
					search,
					categoryId,
					locationId);
			all.addAll(chunk);
			offset += chunk.size();
		} while (chunk.size() == CHUNK_SIZE && all.size() < maxRows);
		return all;
	}

	private void writeCsv(
			OutputStream outputStream,
			List<Asset> assets,
			Map<UUID, String> categories,
			Map<UUID, String> manufacturers,
			Map<UUID, String> locations,
			boolean pt,
			boolean includePersonalData) throws IOException {
		outputStream.write(UTF8_BOM);
		List<String> headers = buildTabularHeaders(pt, includePersonalData);
		CSVFormat format = CSVFormat.DEFAULT.builder()
				.setDelimiter(pt ? ';' : ',')
				.setHeader(headers.toArray(String[]::new))
				.get();

		try (OutputStreamWriter writer = new OutputStreamWriter(outputStream, StandardCharsets.UTF_8);
				CSVPrinter printer = new CSVPrinter(writer, format)) {
			for (Asset asset : assets) {
				List<String> row = buildTabularRow(asset, categories, manufacturers, locations, pt,
						includePersonalData);
				List<Object> sanitized = row.stream().map(this::sanitizeCsvCell).collect(Collectors.toList());
				printer.printRecord(sanitized);
			}
		}
	}

	private void writeXlsx(
			OutputStream outputStream,
			List<Asset> assets,
			Map<UUID, String> categories,
			Map<UUID, String> manufacturers,
			Map<UUID, String> locations,
			boolean pt,
			boolean includePersonalData) throws IOException {
		List<String> headers = buildTabularHeaders(pt, includePersonalData);
		List<List<String>> rows = new ArrayList<>(assets.size());
		for (Asset asset : assets) {
			rows.add(buildTabularRow(asset, categories, manufacturers, locations, pt, includePersonalData));
		}
		SimpleXlsxWriter.write(
				outputStream,
				pt ? "Parque de Ativos" : "Asset Inventory",
				headers,
				rows);
	}

	private void writePdf(
			OutputStream outputStream,
			UUID organizationId,
			AuthenticatedUserPrincipal actor,
			AssetExportRequest request,
			String normalizedStatus,
			String normalizedSearch,
			List<Asset> assets,
			Map<UUID, String> categories,
			Map<UUID, String> manufacturers,
			Map<UUID, String> locations,
			boolean pt) throws IOException {
		String orgName = organizationRepository.findById(organizationId)
				.map(Organization::name)
				.orElse("AssetDock");

		String filterSummary = buildActiveFiltersSummary(
				normalizedStatus,
				normalizedSearch,
				request.categoryId(),
				request.locationId(),
				categories,
				locations,
				pt);

		ZoneId reportZone = resolveTimeZone(request.timeZone());

		pdfReportService.generate(
				outputStream,
				new AssetExecutiveReportPdfService.PdfReportContext(
						orgName,
						actor.email(),
						Instant.now(clock),
						reportZone,
						pt,
						request.includePersonalData(),
						filterSummary,
						assets,
						categories,
						manufacturers,
						locations));
	}

	private List<String> buildTabularHeaders(boolean pt, boolean includePersonalData) {
		List<String> headers = new ArrayList<>(12);
		headers.add(pt ? "Tag" : "Asset Tag");
		headers.add(pt ? "Nome" : "Display Name");
		headers.add(pt ? "Status" : "Status");
		headers.add(pt ? "Número de Série" : "Serial Number");
		headers.add(pt ? "Hostname" : "Hostname");
		headers.add(pt ? "Descrição" : "Description");
		headers.add(pt ? "Categoria" : "Category");
		headers.add(pt ? "Fabricante" : "Manufacturer");
		headers.add(pt ? "Localização" : "Location");
		if (includePersonalData) {
			headers.add(pt ? "Responsável" : "Assigned To");
		}
		headers.add(pt ? "Data de Compra" : "Purchase Date");
		headers.add(pt ? "Validade da Garantia" : "Warranty Expiry");
		return headers;
	}

	private List<String> buildTabularRow(
			Asset asset,
			Map<UUID, String> categories,
			Map<UUID, String> manufacturers,
			Map<UUID, String> locations,
			boolean pt,
			boolean includePersonalData) {
		DateTimeFormatter dateFmt = pt ? PT_DATE_FMT : EN_DATE_FMT;
		List<String> row = new ArrayList<>(12);
		row.add(asset.assetTag());
		row.add(asset.displayName());
		row.add(localizeStatus(asset.status(), pt));
		row.add(asset.serialNumber());
		row.add(asset.hostname());
		row.add(asset.description());
		row.add(asset.categoryId() != null ? categories.getOrDefault(asset.categoryId(), "") : "");
		row.add(asset.manufacturerId() != null ? manufacturers.getOrDefault(asset.manufacturerId(), "") : "");
		row.add(asset.currentLocationId() != null ? locations.getOrDefault(asset.currentLocationId(), "") : "");
		if (includePersonalData) {
			row.add(asset.currentAssignedPersonName() != null ? asset.currentAssignedPersonName() : "");
		}
		row.add(asset.purchaseDate() != null ? dateFmt.format(asset.purchaseDate()) : "");
		row.add(asset.warrantyExpiryDate() != null ? dateFmt.format(asset.warrantyExpiryDate()) : "");
		return row;
	}

	private String buildActiveFiltersSummary(
			String status,
			String search,
			UUID categoryId,
			UUID locationId,
			Map<UUID, String> categories,
			Map<UUID, String> locations,
			boolean pt) {
		List<String> parts = new ArrayList<>();
		if (status != null) {
			String label = "OPERATIONAL".equalsIgnoreCase(status)
					? (pt ? "Operacionais" : "Operational")
					: localizeStatus(AssetStatus.valueOf(status), pt);
			parts.add((pt ? "Status: " : "Status: ") + label);
		}
		if (categoryId != null) {
			parts.add((pt ? "Categoria: " : "Category: ") + categories.getOrDefault(categoryId, categoryId.toString()));
		}
		if (locationId != null) {
			parts.add(
					(pt ? "Localização: " : "Location: ") + locations.getOrDefault(locationId, locationId.toString()));
		}
		if (search != null) {
			parts.add((pt ? "Busca: " : "Search: ") + search);
		}
		return parts.isEmpty() ? null : String.join("  •  ", parts);
	}

	private void recordExportAudit(
			UUID organizationId,
			AuthenticatedUserPrincipal actor,
			AssetExportRequest request,
			String normalizedStatus,
			String normalizedSearch,
			int recordCount) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("format", request.format().name());
		details.put("recordCount", recordCount);
		details.put("includePersonalData", request.includePersonalData());
		if (normalizedStatus != null)
			details.put("statusFilter", normalizedStatus);
		if (normalizedSearch != null)
			details.put("searchFilter", normalizedSearch);
		if (request.categoryId() != null)
			details.put("categoryId", request.categoryId().toString());
		if (request.locationId() != null)
			details.put("locationId", request.locationId().toString());

		auditLogService.recordInCurrentTransaction(new AuditLogCommand(
				organizationId,
				actor.userId(),
				AuditEventType.ASSET_EXPORTED,
				"organization",
				organizationId,
				"SUCCESS",
				details));
	}

	private static String localizeStatus(AssetStatus status, boolean pt) {
		return switch (status) {
			case ASSIGNED -> pt ? "Atribuído" : "Assigned";
			case IN_STOCK -> pt ? "Em Estoque" : "In Stock";
			case IN_MAINTENANCE -> pt ? "Em Manutenção" : "Maintenance";
			case RETIRED -> pt ? "Aposentado" : "Retired";
		};
	}

	private static boolean isPortuguese(String lang) {
		return lang != null && lang.trim().toLowerCase(Locale.ROOT).startsWith("pt");
	}

	private static ZoneId resolveTimeZone(String rawTimeZone) {
		if (rawTimeZone == null || rawTimeZone.isBlank() || rawTimeZone.trim().length() > 64) {
			return ZoneOffset.UTC;
		}
		try {
			return ZoneId.of(rawTimeZone.trim());
		} catch (DateTimeException ignored) {
			return ZoneOffset.UTC;
		}
	}

	private String normalizeStatusFilter(String status) {
		if (status == null || status.isBlank()) {
			return null;
		}
		String normalized = status.trim().toUpperCase(Locale.ROOT);
		if ("OPERATIONAL".equals(normalized)) {
			return normalized;
		}
		try {
			return AssetStatus.valueOf(normalized).name();
		} catch (IllegalArgumentException exception) {
			throw new InvalidAssetRequestException("Invalid asset status filter: " + status.trim());
		}
	}

	private Object sanitizeCsvCell(String value) {
		if (value == null || value.isEmpty()) {
			return value;
		}
		char first = value.charAt(0);
		if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
			return "'" + value;
		}
		return value;
	}

	private UUID requireActorOrganizationId(AuthenticatedUserPrincipal actor) {
		if (actor.organizationId() == null) {
			throw new InvalidAssetRequestException("Tenant organization context is required for export.");
		}
		return actor.organizationId();
	}
}
