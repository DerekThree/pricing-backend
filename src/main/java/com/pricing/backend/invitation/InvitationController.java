package com.pricing.backend.invitation;

import java.net.URI;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import com.pricing.backend.generated.api.InvitationsApi;
import com.pricing.backend.generated.model.ErrorResponse;
import com.pricing.backend.generated.model.InvitationDeleteRequest;
import com.pricing.backend.generated.model.InvitationListItem;
import com.pricing.backend.generated.model.InvitationTokenRequest;
import com.pricing.invitation.InvitationAuthentication;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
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

	@PostMapping(InvitationsApi.PATH_LIST_INVITATIONS)
	ResponseEntity<List<InvitationListItem>> list() {
		return ResponseEntity.ok(service.list());
	}

	@PostMapping("/api/v1/invitations/delete")
	ResponseEntity<?> delete(@Valid @RequestBody InvitationDeleteRequest request) {
		if (service.delete(request.getId())) {
			return ResponseEntity.noContent().build();
		}
		return ResponseEntity.status(HttpStatus.NOT_FOUND)
				.body(new ErrorResponse("Invitation with id " + request.getId() + " was not found"));
	}

	@PostMapping("/api/v1/invitations/enter")
	ResponseEntity<?> enter(@RequestBody(required = false) InvitationTokenRequest request) {
		String token = request == null ? null : request.getToken();
		var maxAge = service.confirm(token)
				.map(expiresAt -> Duration.between(OffsetDateTime.now(ZoneOffset.UTC), expiresAt))
				.filter(remaining -> remaining.toSeconds() > 0);
		if (maxAge.isEmpty()) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
					.body(new ErrorResponse("Invitation is invalid or expired"));
		}
		ResponseCookie cookie = ResponseCookie.from(InvitationAuthentication.COOKIE_NAME, token)
				.httpOnly(true)
				.secure(true)
				.sameSite("Lax")
				.path("/api")
				.maxAge(maxAge.get())
				.build();
		return ResponseEntity.noContent()
				.cacheControl(CacheControl.noStore())
				.header(HttpHeaders.SET_COOKIE, cookie.toString())
				.build();
	}

	record InvitationRequest(@NotBlank String reference) {}

	record InvitationResponse(URI url) {}
}
