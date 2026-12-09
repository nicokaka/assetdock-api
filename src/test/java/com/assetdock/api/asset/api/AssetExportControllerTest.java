package com.assetdock.api.asset.api;

import com.assetdock.api.asset.application.AssetExecutiveReportPdfService;
import com.assetdock.api.asset.application.AssetExportService;
import com.assetdock.api.asset.domain.Asset;
import com.assetdock.api.asset.domain.AssetRepository;
import com.assetdock.api.asset.domain.AssetStatus;
import com.assetdock.api.audit.application.AuditLogCommand;
import com.assetdock.api.audit.application.AuditLogService;
import com.assetdock.api.catalog.domain.Category;
import com.assetdock.api.catalog.domain.CategoryRepository;
import com.assetdock.api.catalog.domain.Location;
import com.assetdock.api.catalog.domain.LocationRepository;
import com.assetdock.api.catalog.domain.Manufacturer;
import com.assetdock.api.catalog.domain.ManufacturerRepository;
import com.assetdock.api.common.error.GlobalExceptionHandler;
import com.assetdock.api.common.error.ProblemDetailFactory;
import com.assetdock.api.organization.domain.Organization;
import com.assetdock.api.organization.domain.OrganizationRepository;
import com.assetdock.api.security.auth.AuthenticatedUserPrincipal;
import com.assetdock.api.security.auth.TenantAccessService;
import com.assetdock.api.user.domain.UserRole;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AssetExportControllerTest {

	private static final UUID ORG_1 = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID ASSET_1 = UUID.fromString("22222222-2222-2222-2222-222222222222");
	private static final UUID CAT_1 = UUID.fromString("33333333-3333-3333-3333-333333333333");
	private static final UUID MFG_1 = UUID.fromString("44444444-4444-4444-4444-444444444444");
	private static final UUID LOC_1 = UUID.fromString("55555555-5555-5555-5555-555555555555");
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

	private MockMvc mockMvc;
	private AuthenticatedUserPrincipal currentPrincipal;

	@BeforeEach
	void setUp() {
		AssetExportService exportService = new AssetExportService(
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
		currentPrincipal = new AuthenticatedUserPrincipal(
			UUID.randomUUID(),
			ORG_1,
			"admin@assetdock.dev",
			Set.of(UserRole.ORG_ADMIN)
		);

		mockMvc = MockMvcBuilders.standaloneSetup(new AssetExportController(exportService))
			.setControllerAdvice(new GlobalExceptionHandler(new ProblemDetailFactory(FIXED_CLOCK)))
			.setCustomArgumentResolvers(new HandlerMethodArgumentResolver() {
				@Override
				public boolean supportsParameter(MethodParameter parameter) {
					return parameter.hasParameterAnnotation(AuthenticationPrincipal.class)
						&& parameter.getParameterType().equals(AuthenticatedUserPrincipal.class);
				}

				@Override
				public Object resolveArgument(
					MethodParameter parameter,
					ModelAndViewContainer mavContainer,
					NativeWebRequest webRequest,
					WebDataBinderFactory binderFactory
				) {
					return currentPrincipal;
				}
			})
			.build();
	}

	@Test
	void exportsPdfWithContentLengthAndValidPdf14Document() throws Exception {
		mockCatalogsAndAsset();
		when(organizationRepository.findById(ORG_1))
			.thenReturn(Optional.of(new Organization(ORG_1, "Hebron", "hebron", FIXED_CLOCK.instant(), FIXED_CLOCK.instant())));

		MvcResult result = mockMvc.perform(get("/assets/export")
				.param("format", "pdf")
				.param("lang", "pt-BR")
				.param("tz", "America/Sao_Paulo"))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PDF_VALUE))
			.andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"assets-report.pdf\""))
			.andReturn();

		byte[] bytes = result.getResponse().getContentAsByteArray();
		assertThat(result.getResponse().getHeader(HttpHeaders.CONTENT_LENGTH))
			.isEqualTo(String.valueOf(bytes.length));
		assertThat(new String(bytes, 0, 8, StandardCharsets.US_ASCII)).isEqualTo("%PDF-1.4");
		assertThat(new String(bytes, StandardCharsets.US_ASCII).trim()).endsWith("%%EOF");

		try (PDDocument doc = Loader.loadPDF(bytes)) {
			assertThat(doc.getNumberOfPages()).isEqualTo(1);
			String text = new PDFTextStripper().getText(doc);
			assertThat(text).contains("01/06/2026 11:30 (-03:00)");
		}
	}

	@Test
	void exportsXlsxWithContentLengthAndPkZipSignature() throws Exception {
		mockCatalogsAndAsset();

		MvcResult result = mockMvc.perform(get("/assets/export")
				.param("format", "xlsx")
				.param("lang", "pt-BR"))
			.andExpect(status().isOk())
			.andExpect(header().string(
				HttpHeaders.CONTENT_TYPE,
				"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
			))
			.andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"assets-export.xlsx\""))
			.andReturn();

		byte[] bytes = result.getResponse().getContentAsByteArray();
		assertThat(result.getResponse().getHeader(HttpHeaders.CONTENT_LENGTH))
			.isEqualTo(String.valueOf(bytes.length));
		assertThat(bytes[0]).isEqualTo((byte) 0x50);
		assertThat(bytes[1]).isEqualTo((byte) 0x4B);
	}

	@Test
	void exportsCsvWithContentLengthAndUtf8Bom() throws Exception {
		mockCatalogsAndAsset();

		MvcResult result = mockMvc.perform(get("/assets/export")
				.param("format", "csv")
				.param("lang", "pt-BR"))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"assets-export.csv\""))
			.andReturn();

		byte[] bytes = result.getResponse().getContentAsByteArray();
		assertThat(result.getResponse().getContentType()).startsWith("text/csv");
		assertThat(result.getResponse().getHeader(HttpHeaders.CONTENT_LENGTH))
			.isEqualTo(String.valueOf(bytes.length));
		assertThat(bytes[0]).isEqualTo((byte) 0xEF);
		assertThat(bytes[1]).isEqualTo((byte) 0xBB);
		assertThat(bytes[2]).isEqualTo((byte) 0xBF);
	}

	@Test
	void returnsProblemJsonErrorInsteadOfPartialPdfWhenAuditFails() throws Exception {
		mockCatalogsAndAsset();
		when(organizationRepository.findById(ORG_1))
			.thenReturn(Optional.of(new Organization(ORG_1, "Hebron", "hebron", FIXED_CLOCK.instant(), FIXED_CLOCK.instant())));
		doThrow(new IllegalStateException("audit enum missing"))
			.when(auditLogService)
			.recordInCurrentTransaction(any(AuditLogCommand.class));

		MvcResult result = mockMvc.perform(get("/assets/export")
				.param("format", "pdf")
				.param("lang", "pt-BR"))
			.andExpect(status().isInternalServerError())
			.andReturn();

		assertThat(result.getResponse().getContentType()).contains(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
		assertThat(result.getResponse().getContentAsString()).doesNotContain("%PDF-");
	}

	private void mockCatalogsAndAsset() {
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
			null,
			null,
			AssetStatus.IN_STOCK,
			LocalDate.of(2025, 1, 15),
			LocalDate.of(2028, 1, 15),
			null,
			now,
			now
		);
		when(assetRepository.findAllPaginated(ORG_1, 500, 0, null, null, null, null))
			.thenReturn(List.of(asset));
	}
}

