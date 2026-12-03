package com.pricing.invitation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.simple.JdbcClient;

public final class InvitationAuthentication {

	public static final String COOKIE_NAME = "invitation";
	private static final Pattern TOKEN_FORMAT = Pattern.compile("[A-Za-z0-9_-]{43}");

	private final JdbcClient jdbc;

	public InvitationAuthentication(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<Invitation> findValidInvitation(String token, OffsetDateTime now) {
		if (token == null || !TOKEN_FORMAT.matcher(token).matches()) {
			return Optional.empty();
		}
		return jdbc.sql("""
				select id, expires_at from invitations
				where token_hash = :hash and expires_at > :now
				""")
				.param("hash", hashToken(token))
				.param("now", now)
				.query((row, index) -> new Invitation(row.getObject("id", UUID.class),
						row.getObject("expires_at", OffsetDateTime.class)))
				.optional();
	}

	public static String hashToken(String token) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256")
					.digest(token.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is unavailable", e);
		}
	}

	public record Invitation(UUID id, OffsetDateTime expiresAt) {}
}
