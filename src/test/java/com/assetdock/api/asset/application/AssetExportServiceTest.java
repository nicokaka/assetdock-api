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
import com.assetdock.api.user.domain.UserRole;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AssetExportServiceTest {

	private static final UUID ORG_1 = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID ASSET_1 = UUID.fromString("22222222-2222-2222-2222-222222222222");
	private static final UUID CAT_1 = UUID.fromString("33333333-3333-3333-3333-333333333333");
	private static final UUID MFG_1 = UUID.fromString("44444444-4444-4444-4444-444444444444");
	private static final UUID LOC_1 = UUID.fromString("55555555-5555-5555-5555-555555555555");
	private static final UUID PERSON_1 = UUID.fromString("66666666-6666-6666-6666-666666666666");
	private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-06-01T14:30:00Z"), ZoneOffset.UTC);

	@Mock
	private AssetRepository assetRepository;

	@Mock
	private CategoryRepository categoryRepository;

	@Mock
	private ManufacturerRepository manufacturerRepository;

	@Mock
	private LocationRepository locationRepository;

	@Mock
	private OrganizationRepository organizationRepository;

	@Mock
	private AuditLogService auditLogService;

	private AssetExportService assetExportService;

	@BeforeEach
	void setUp() {
		assetExportService = new AssetExportService(
			assetRepository,
			categoryRepository,
			manufacturerRepository,
			locationRepository,
			organizationRepository,
			new TenantAccessService(),
			auditLogService,
			new AssetExecutiveReportPdfService(),
			FIXED_CLOCK
		);
	}

	@Test
	void neutralizesFormulaInjectionPrefixesInExportedCsvCellsAndRecordsAudit() throws Exception {
		AuthenticatedUserPrincipal actor = orgAdmin();
		Instant now = Instant.parse("2026-04-01T10:00:00Z");
		Asset asset = new Asset(
			ASSET_1,
			ORG_1,
			"=CMD('calc')",
			"+12345",
			"-host",
			"@SUM(A1:A2)",
			"\tformula",
			null,
			null,
			null,
			null,
			null,
			AssetStatus.IN_STOCK,
			null,
			null,
			null,
			now,
			now
		);
		when(assetRepository.findAllPaginated(ORG_1, 500, 0, null, null, null, null))
			.thenReturn(List.of(asset));

		ByteArrayOutputStream output = new ByteArrayOutputStream();
		assetExportService.exportCsv(actor, output);

		byte[] bytes = output.toByteArray();
		assertThat(bytes[0]).isEqualTo((byte) 0xEF);
		assertThat(bytes[1]).isEqualTo((byte) 0xBB);
		assertThat(bytes[2]).isEqualTo((byte) 0xBF);

		String csv = new String(bytes, StandardCharsets.UTF_8);
		assertThat(csv)
			.contains("'=CMD('calc')")
			.contains("'+12345")
			.contains("'-host")
			.contains("'@SUM(A1:A2)")
			.contains("'\tformula");

		ArgumentCaptor<AuditLogCommand> auditCaptor = ArgumentCaptor.forClass(AuditLogCommand.class);
		verify(auditLogService).recordInCurrentTransaction(auditCaptor.capture());
		assertThat(auditCaptor.getValue().eventType()).isEqualTo(AuditEventType.ASSET_EXPORTED);
		assertThat(auditCaptor.getValue().details()).containsEntry("format", "CSV");
		assertThat(auditCaptor.getValue().details()).containsEntry("includePersonalData", false);
	}

	@Test
	void enforcesLgpdDataMinimizationByDefaultInCsvAndResolvesCatalogNames() throws Exception {
		AuthenticatedUserPrincipal actor = orgAdmin();
		mockCatalogsAndAsset("Luciana Oliveira");

		ByteArrayOutputStream anonymizedOut = new ByteArrayOutputStream();
		assetExportService.export(
			actor,
			new AssetExportRequest(AssetExportFormat.CSV, false, "pt-BR", null, null, null, null),
			anonymizedOut
		);
		String anonymizedCsv = anonymizedOut.toString(StandardCharsets.UTF_8);
		assertThat(anonymizedCsv)
			.contains("Tag;Nome;Status;")
			.contains("Notebook")
			.contains("Dell")
			.contains("Matriz")
			.doesNotContain("Responsável")
			.doesNotContain("Luciana Oliveira");

		ByteArrayOutputStream withPiiOut = new ByteArrayOutputStream();
		assetExportService.export(
			actor,
			new AssetExportRequest(AssetExportFormat.CSV, true, "pt-BR", null, null, null, null),
			withPiiOut
		);
		String withPiiCsv = withPiiOut.toString(StandardCharsets.UTF_8);
		assertThat(withPiiCsv)
			.contains("Responsável")
			.contains("Luciana Oliveira");
	}

	@Test
	void generatesValidXlsxSpreadsheetWithResolvedNamesAndFormulaGuard() throws Exception {
		AuthenticatedUserPrincipal actor = orgAdmin();
		mockCatalogsAndAsset("Luciana Oliveira");

		ByteArrayOutputStream output = new ByteArrayOutputStream();
		assetExportService.export(
			actor,
			new AssetExportRequest(AssetExportFormat.XLSX, false, "pt-BR", null, null, null, null),
			output
		);

		Map<String, String> entries = new HashMap<>();
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(output.toByteArray()))) {
			ZipEntry entry;
			while ((entry = zip.getNextEntry()) != null) {
				entries.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
			}
		}

		assertThat(entries).containsKeys(
			"[Content_Types].xml",
			"_rels/.rels",
			"xl/workbook.xml",
			"xl/_rels/workbook.xml.rels",
			"xl/styles.xml",
			"xl/worksheets/sheet1.xml"
		);
		assertThat(entries.get("xl/worksheets/sheet1.xml"))
			.contains("AST-001")
			.contains("Notebook")
			.contains("Dell")
			.doesNotContain("Luciana Oliveira");
	}

	@Test
	void generatesReadableExecutivePdfReportAndRecordsAudit() throws Exception {
		AuthenticatedUserPrincipal actor = orgAdmin();
		mockCatalogsAndAsset("Luciana Oliveira");
		when(organizationRepository.findById(ORG_1))
			.thenReturn(Optional.of(new Organization(ORG_1, "Hebron Farmacêutica", "hebron", FIXED_CLOCK.instant(), FIXED_CLOCK.instant())));

		ByteArrayOutputStream output = new ByteArrayOutputStream();
		assetExportService.export(
			actor,
			new AssetExportRequest(AssetExportFormat.PDF, false, "pt-BR", null, null, null, null),
			output
		);

		byte[] pdfBytes = output.toByteArray();
		assertThat(new String(pdfBytes, 0, 8, StandardCharsets.US_ASCII)).isEqualTo("%PDF-1.4");
		assertThat(new String(pdfBytes, StandardCharsets.US_ASCII).trim()).endsWith("%%EOF");
		try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
			assertThat(doc.getNumberOfPages()).isGreaterThanOrEqualTo(1);
			String extractedText = new PDFTextStripper().getText(doc);
			assertThat(extractedText)
				.contains("Relatório Executivo do Parque de Ativos")
				.contains("AST-001")
				.doesNotContain("Luciana Oliveira");
		}

		ArgumentCaptor<AuditLogCommand> auditCaptor = ArgumentCaptor.forClass(AuditLogCommand.class);
		verify(auditLogService).recordInCurrentTransaction(auditCaptor.capture());
		assertThat(auditCaptor.getValue().eventType()).isEqualTo(AuditEventType.ASSET_EXPORTED);
		assertThat(auditCaptor.getValue().details()).containsEntry("format", "PDF");
	}

	@Test
	void doesNotWriteOutputBytesWhenAuditRecordingFails() {
		AuthenticatedUserPrincipal actor = orgAdmin();
		mockCatalogsAndAsset("Luciana Oliveira");
		when(organizationRepository.findById(ORG_1))
			.thenReturn(Optional.of(new Organization(ORG_1, "Hebron Farmacêutica", "hebron", FIXED_CLOCK.instant(), FIXED_CLOCK.instant())));
		doThrow(new RuntimeException("audit failed"))
			.when(auditLogService)
			.recordInCurrentTransaction(any(AuditLogCommand.class));

		ByteArrayOutputStream output = new ByteArrayOutputStream();
		assertThatThrownBy(() -> assetExportService.export(
			actor,
			new AssetExportRequest(AssetExportFormat.PDF, false, "pt-BR", null, null, null, null),
			output
		)).isInstanceOf(RuntimeException.class);

		assertThat(output.toByteArray()).isEmpty();
	}

	@Test
	void rejectsViewerFromBulkExport() {
		AuthenticatedUserPrincipal viewer = new AuthenticatedUserPrincipal(
			UUID.randomUUID(),
			ORG_1,
			"viewer@assetdock.dev",
			Set.of(UserRole.VIEWER)
		);

		assertThatThrownBy(() -> assetExportService.validateAccess(viewer))
			.isInstanceOf(AccessDeniedException.class);
	}

	@Test
	void rejectsGlobalActorWithoutOrganizationContextAsInvalidAssetRequest() {
		AuthenticatedUserPrincipal superAdmin = new AuthenticatedUserPrincipal(
			UUID.randomUUID(),
			null,
			"super@assetdock.dev",
			Set.of(UserRole.SUPER_ADMIN)
		);

		assertThatThrownBy(() -> assetExportService.validateAccess(superAdmin))
			.isInstanceOf(InvalidAssetRequestException.class);
	}

	private void mockCatalogsAndAsset(String assigneeName) {
		Instant now = FIXED_CLOCK.instant();
		when(categoryRepository.findAllByOrganizationId(ORG_1, 500))
			.thenReturn(List.of(new Category(CAT_1, ORG_1, "Notebook", null, true, now, now)));
		when(manufacturerRepository.findAllByOrganizationId(ORG_1, 500))
			.thenReturn(List.of(new Manufacturer(MFG_1, ORG_1, "Dell", null, null, true, now, now)));
		when(locationRepository.findAllByOrganizationId(ORG_1, 500))
			.thenReturn(List.of(new Location(LOC_1, ORG_1, "Matriz", null, true, now, now)));

		Asset asset = new Asset(
			ASSET_1,
			ORG_1,
			"AST-001",
			"SN-100",
			"nb-hebron-01",
			"Dell Latitude 5440",
			null,
			CAT_1,
			MFG_1,
			LOC_1,
			PERSON_1,
			assigneeName,
			AssetStatus.ASSIGNED,
			LocalDate.of(2025, 1, 15),
			LocalDate.of(2028, 1, 15),
			null,
			now,
			now
		);
		when(assetRepository.findAllPaginated(ORG_1, 500, 0, null, null, null, null))
			.thenReturn(List.of(asset));
	}

	private AuthenticatedUserPrincipal orgAdmin() {
		return new AuthenticatedUserPrincipal(
			UUID.randomUUID(),
			ORG_1,
			"admin@assetdock.dev",
			Set.of(UserRole.ORG_ADMIN)
		);
	}
}
