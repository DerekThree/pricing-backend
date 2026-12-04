package com.pricing.backend.invitation;

import java.net.URI;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import com.pricing.invitation.InvitationAuthentication;
import com.pricing.invitation.InvitationAuthentication.Invitation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InvitationService {

	private final SecureRandom random = new SecureRandom();
	private final InvitationRepository repository;
	private final InvitationAuthentication authentication;
	private final URI dashboardOrigin;

	public InvitationService(InvitationRepository repository,
			InvitationAuthentication authentication,
			@Value("${DASHBOARD_ORIGIN:}") URI dashboardOrigin) {
		this.repository = repository;
		this.authentication = authentication;
		this.dashboardOrigin = dashboardOrigin;
	}

	public URI create(String reference) {
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		URI url = dashboardOrigin.resolve("/?invitation=" + token);
		OffsetDateTime expiresAt = OffsetDateTime.now(ZoneOffset.UTC).plusDays(90);
		repository.save(new InvitationEntity(reference,
				InvitationAuthentication.hashToken(token), expiresAt));
		return url;
	}

	@Transactional
	public boolean delete(UUID id) {
		return repository.deleteInvitation(id) == 1;
	}

	@Transactional
	public Optional<OffsetDateTime> confirm(String token) {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		return authentication.findValidInvitation(token, now)
				.filter(invitation -> repository.recordAccess(invitation.id(), now) == 1)
				.map(Invitation::expiresAt);
	}
}
