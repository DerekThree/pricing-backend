package com.pricing.backend.invitation;

import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "invitations")
public class InvitationEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@Getter(AccessLevel.PACKAGE)
	private UUID id;
	@Column(nullable = false, columnDefinition = "text")
	@Getter(AccessLevel.PACKAGE)
	private String reference;
	@Column(nullable = false, length = 64)
	private String tokenHash;
	@Column(nullable = false)
	@Getter(AccessLevel.PACKAGE)
	private OffsetDateTime expiresAt;
	@Column(nullable = false)
	@Getter(AccessLevel.PACKAGE)
	private boolean revoked;
	@Getter(AccessLevel.PACKAGE)
	private OffsetDateTime lastAccessedAt;

	InvitationEntity(String reference, String tokenHash, OffsetDateTime expiresAt) {
		this.reference = reference;
		this.tokenHash = tokenHash;
		this.expiresAt = expiresAt;
	}
}
