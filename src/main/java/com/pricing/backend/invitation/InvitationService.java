package com.pricing.backend.invitation;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class InvitationService {

	private final SecureRandom random = new SecureRandom();
	private final InvitationRepository repository;
	private final URI dashboardOrigin;

	public InvitationService(InvitationRepository repository,
			@Value("${DASHBOARD_ORIGIN:}") URI dashboardOrigin) {
		this.repository = repository;
		this.dashboardOrigin = dashboardOrigin;
	}

	public URI create(String reference) {
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		URI url = dashboardOrigin.resolve("/?invitation=" + token);
		OffsetDateTime expiresAt = OffsetDateTime.now(ZoneOffset.UTC).plusDays(90);
		repository.save(new InvitationEntity(reference, hashToken(token), expiresAt));
		return url;
	}

	private static String hashToken(String token) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256")
					.digest(token.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is unavailable", e);
		}
	}
}
