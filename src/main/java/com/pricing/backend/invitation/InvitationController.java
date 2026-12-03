package com.pricing.backend.invitation;

import java.net.URI;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class InvitationController {

	private final InvitationService service;

	public InvitationController(InvitationService service) {
		this.service = service;
	}

	@PostMapping("/api/v1/invitations/create")
	ResponseEntity<InvitationResponse> create(@Valid @RequestBody InvitationRequest request) {
		URI url = service.create(request.reference());
		return ResponseEntity.status(HttpStatus.CREATED).body(new InvitationResponse(url));
	}

	record InvitationRequest(@NotBlank String reference) {}

	record InvitationResponse(URI url) {}
}
