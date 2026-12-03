package com.assetdock.api.search.application;

import com.assetdock.api.asset.domain.Asset;
import com.assetdock.api.asset.domain.AssetRepository;
import com.assetdock.api.asset.domain.AssetStatus;
import com.assetdock.api.person.domain.Person;
import com.assetdock.api.person.domain.PersonRepository;
import com.assetdock.api.security.auth.AuthenticatedUserPrincipal;
import com.assetdock.api.security.auth.TenantAccessService;
import com.assetdock.api.user.domain.User;
import com.assetdock.api.user.domain.UserRepository;
import com.assetdock.api.user.domain.UserRole;
import com.assetdock.api.user.domain.UserStatus;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SearchQueryServiceTest {

	private static final UUID ORG_1 = UUID.fromString("11111111-1111-1111-1111-111111111111");

	@Mock
	private AssetRepository assetRepository;

	@Mock
	private PersonRepository personRepository;

	@Mock
	private UserRepository userRepository;

	private SearchQueryService searchQueryService;

	@BeforeEach
	void setUp() {
		searchQueryService = new SearchQueryService(
			assetRepository,
			personRepository,
			userRepository,
			new TenantAccessService()
		);
	}

	@Test
	void returnsAssetsPeopleAndUsersWithStructuredStatusesForOrgAdmin() {
		AuthenticatedUserPrincipal admin = new AuthenticatedUserPrincipal(
			UUID.randomUUID(),
			ORG_1,
			"admin@assetdock.dev",
			Set.of(UserRole.ORG_ADMIN)
		);
		Instant now = Instant.parse("2026-06-01T12:00:00Z");
		Asset asset = new Asset(
			UUID.randomUUID(),
			ORG_1,
			"AST-001",
			"SN-900",
			"nb-01",
			"MacBook Pro 14",
			null,
			null,
			null,
			null,
			UUID.randomUUID(),
			"Luciana Oliveira",
			AssetStatus.ASSIGNED,
			null,
			null,
			null,
			now,
			now
		);
		Person person = new Person(
			UUID.randomUUID(),
			ORG_1,
			"Luciana Oliveira",
			"luciana@hebron.com.br",
			"TI",
			true,
			now,
			now
		);
		User user = new User(
			UUID.randomUUID(),
			ORG_1,
			"nicolas@hebron.com.br",
			"Nicolas Oliveira",
			"hash",
			UserStatus.ACTIVE,
			Set.of(UserRole.ORG_ADMIN),
			0,
			null,
			now,
			now
		);

		when(assetRepository.findAllPaginated(ORG_1, 10, 0, null, "oli", null, null))
			.thenReturn(List.of(asset));
		when(personRepository.findAllPaginated(ORG_1, 10, 0, "oli", null))
			.thenReturn(List.of(person));
		when(userRepository.findAllPaginated(ORG_1, 10, 0, "oli", null, null))
			.thenReturn(List.of(user));

		GlobalSearchResult result = searchQueryService.search(admin, " oli ", 10);

		assertThat(result.assets()).hasSize(1);
		assertThat(result.assets().get(0).subtitle()).isEqualTo("AST-001 • Luciana Oliveira");
		assertThat(result.assets().get(0).status()).isEqualTo("ASSIGNED");

		assertThat(result.people()).hasSize(1);
		assertThat(result.people().get(0).subtitle()).isEqualTo("TI • luciana@hebron.com.br");
		assertThat(result.people().get(0).status()).isEqualTo("ACTIVE");
		assertThat(result.people().get(0).urlPath()).startsWith("/app/people/");

		assertThat(result.users()).hasSize(1);
		assertThat(result.users().get(0).subtitle()).isEqualTo("nicolas@hebron.com.br");
		assertThat(result.users().get(0).status()).isEqualTo("ACTIVE");
	}

	@Test
	void omitsUsersForAssetManagerWithoutUserReadPermission() {
		AuthenticatedUserPrincipal manager = new AuthenticatedUserPrincipal(
			UUID.randomUUID(),
			ORG_1,
			"manager@assetdock.dev",
			Set.of(UserRole.ASSET_MANAGER)
		);

		when(assetRepository.findAllPaginated(ORG_1, 10, 0, null, "mac", null, null))
			.thenReturn(List.of());
		when(personRepository.findAllPaginated(ORG_1, 10, 0, "mac", null))
			.thenReturn(List.of());

		GlobalSearchResult result = searchQueryService.search(manager, "mac", 10);

		assertThat(result.assets()).isEmpty();
		assertThat(result.people()).isEmpty();
		assertThat(result.users()).isEmpty();
		verifyNoInteractions(userRepository);
	}
}
