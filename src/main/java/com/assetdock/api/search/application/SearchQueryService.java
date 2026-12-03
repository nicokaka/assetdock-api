package com.assetdock.api.search.application;

import com.assetdock.api.asset.domain.Asset;
import com.assetdock.api.asset.domain.AssetRepository;
import com.assetdock.api.person.domain.Person;
import com.assetdock.api.person.domain.PersonRepository;
import com.assetdock.api.security.auth.AuthenticatedUserPrincipal;
import com.assetdock.api.security.auth.TenantAccessService;
import com.assetdock.api.user.domain.User;
import com.assetdock.api.user.domain.UserRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SearchQueryService {

	private final AssetRepository assetRepository;
	private final PersonRepository personRepository;
	private final UserRepository userRepository;
	private final TenantAccessService tenantAccessService;

	public SearchQueryService(
		AssetRepository assetRepository,
		PersonRepository personRepository,
		UserRepository userRepository,
		TenantAccessService tenantAccessService
	) {
		this.assetRepository = assetRepository;
		this.personRepository = personRepository;
		this.userRepository = userRepository;
		this.tenantAccessService = tenantAccessService;
	}

	@Transactional(readOnly = true)
	public GlobalSearchResult search(AuthenticatedUserPrincipal actor, String query, int limit) {
		if (actor.isSuperAdmin() || actor.organizationId() == null) {
			return new GlobalSearchResult(List.of(), List.of(), List.of());
		}

		UUID orgId = actor.organizationId();
		tenantAccessService.requireAssetReadAccess(actor, orgId);

		String sanitizedQuery = query != null ? query.trim() : "";
		if (sanitizedQuery.length() < 2) {
			return new GlobalSearchResult(List.of(), List.of(), List.of());
		}

		List<Asset> assets = assetRepository.findAllPaginated(orgId, limit, 0, null, sanitizedQuery, null, null);
		List<Person> people = personRepository.findAllPaginated(orgId, limit, 0, sanitizedQuery, null);

		boolean canReadUsers = false;
		try {
			tenantAccessService.requireUserReadAccess(actor, orgId);
			canReadUsers = true;
		} catch (Exception ignored) {
		}

		List<User> users = canReadUsers
			? userRepository.findAllPaginated(orgId, limit, 0, sanitizedQuery, null, null)
			: List.of();

		return new GlobalSearchResult(
			assets.stream().map(a -> new GlobalSearchResult.SearchResultItem(
				a.id().toString(),
				a.displayName() != null && !a.displayName().isBlank() ? a.displayName() : a.assetTag(),
				buildAssetSubtitle(a),
				a.status().name(),
				"/app/assets/" + a.id()
			)).toList(),
			people.stream().map(p -> new GlobalSearchResult.SearchResultItem(
				p.id().toString(),
				p.fullName(),
				buildPersonSubtitle(p),
				p.active() ? "ACTIVE" : "INACTIVE",
				"/app/people/" + p.id()
			)).toList(),
			users.stream().map(u -> new GlobalSearchResult.SearchResultItem(
				u.id().toString(),
				u.fullName(),
				u.email(),
				u.status().name(),
				"/app/users/" + u.id()
			)).toList()
		);
	}

	private String buildAssetSubtitle(Asset asset) {
		if (asset.currentAssignedPersonName() != null && !asset.currentAssignedPersonName().isBlank()) {
			return asset.assetTag() + " • " + asset.currentAssignedPersonName();
		}
		if (asset.serialNumber() != null && !asset.serialNumber().isBlank()) {
			return asset.assetTag() + " • " + asset.serialNumber();
		}
		return asset.assetTag();
	}

	private String buildPersonSubtitle(Person person) {
		String dept = person.department() != null && !person.department().isBlank() ? person.department().trim() : null;
		String email = person.email() != null && !person.email().isBlank() ? person.email().trim() : null;
		if (dept != null && email != null) {
			return dept + " • " + email;
		}
		return email != null ? email : (dept != null ? dept : "");
	}
}
