package com.pricing.backend.invitation;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface InvitationRepository extends JpaRepository<InvitationEntity, UUID> {

	@Modifying
	@Query("delete from InvitationEntity where id = :id")
	int deleteInvitation(UUID id);

	@Modifying
	@Query("""
			update InvitationEntity
			set lastAccessedAt = :now
			where id = :id
			""")
	int recordAccess(UUID id, OffsetDateTime now);
}
