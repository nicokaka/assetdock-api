package com.assetdock.api.organization.application;

import com.assetdock.api.organization.domain.Organization;
import com.assetdock.api.organization.domain.OrganizationRepository;
import com.assetdock.api.security.auth.AuthenticatedUserPrincipal;
import com.assetdock.api.security.auth.TenantAccessService;
import com.assetdock.api.user.domain.UserRole;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrganizationQueryServiceTest {

	private static final UUID ORG_1 = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID ORG_2 = UUID.fromString("22222222-2222-2222-2222-222222222222");

	@Mock
	private OrganizationRepository organizationRepository;

	private OrganizationQueryService organizationQueryService;

	@BeforeEach
	void setUp() {
		organizationQueryService = new OrganizationQueryService(organizationRepository, new TenantAccessService());
	}

	@Test
	void crossTenantActorIsDeniedBeforeQueryingRepository() {
		AuthenticatedUserPrincipal actor = new AuthenticatedUserPrincipal(
			UUID.randomUUID(),
			ORG_1,
			"viewer@org1.com",
			Set.of(UserRole.VIEWER)
		);

		assertThatThrownBy(() -> organizationQueryService.getOrganization(actor, ORG_2))
			.isInstanceOf(AccessDeniedException.class);

		verifyNoInteractions(organizationRepository);
	}

	@Test
	void sameOrganizationActorGetsOrganizationView() {
		AuthenticatedUserPrincipal actor = new AuthenticatedUserPrincipal(
			UUID.randomUUID(),
			ORG_1,
			"viewer@org1.com",
			Set.of(UserRole.VIEWER)
		);
		Instant now = Instant.parse("2026-12-01T10:00:00Z");
		when(organizationRepository.findById(ORG_1)).thenReturn(Optional.of(
			new Organization(ORG_1, "Hebron", "hebron", now, now)
		));

		OrganizationView view = organizationQueryService.getOrganization(actor, ORG_1);

		assertThat(view.id()).isEqualTo(ORG_1);
		assertThat(view.name()).isEqualTo("Hebron");
	}

	@Test
	void superAdminReadsAnyOrganizationOrReceivesNotFound() {
		AuthenticatedUserPrincipal superAdmin = new AuthenticatedUserPrincipal(
			UUID.randomUUID(),
			null,
			"super@assetdock.dev",
			Set.of(UserRole.SUPER_ADMIN)
		);
		when(organizationRepository.findById(ORG_2)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> organizationQueryService.getOrganization(superAdmin, ORG_2))
			.isInstanceOf(OrganizationNotFoundException.class);
	}
}
