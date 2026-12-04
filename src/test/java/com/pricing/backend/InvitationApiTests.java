package com.pricing.backend;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.jayway.jsonpath.JsonPath;
import com.pricing.backend.generated.api.InvitationsApi;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
		"INVITATION_KEY=test-owner-key",
		"DASHBOARD_ORIGIN=https://dashboard.example.test"
})
@AutoConfigureMockMvc
class InvitationApiTests {

	private static final String PATH = "/api/v1/invitations/create";
	private static final String LIST_PATH = InvitationsApi.PATH_LIST_INVITATIONS;
	private static final String ENTER_PATH = "/api/v1/invitations/enter";
	private static final String BRANCHES_PATH = "/api/v1/branches";
	private static final String PRICING_PLANS_PATH = "/api/v1/pricing-plans";
	private static final String AUTHORIZATION = "Bearer test-owner-key";
	private static final String REQUEST = """
			{"reference":"Example application 1"}
			""";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void createsSeparateInvitationsAndStoresOnlyTokenHashes() throws Exception {
		Instant before = Instant.now();
		String firstToken = createInvitation("Example application 1");
		String secondToken = createInvitation("Example application 2");
		Instant after = Instant.now();

		assertThat(secondToken).isNotEqualTo(firstToken);
		UUID firstId = assertPersisted(firstToken, "Example application 1", before, after);
		UUID secondId = assertPersisted(secondToken, "Example application 2", before, after);
		assertThat(secondId).isNotEqualTo(firstId);
	}

	@Test
	void confirmsAnInvitationAndRecordsItsLatestAccess() throws Exception {
		Instant created = Instant.now();
		String reference = "Confirmed application";
		String token = createInvitation(reference);
		UUID id = assertPersisted(token, reference, created, Instant.now());
		OffsetDateTime previousAccess = OffsetDateTime.now(ZoneOffset.UTC).minusDays(1);
		OffsetDateTime expiresAt = OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(3);
		jdbc.update("update invitations set last_accessed_at = ?, expires_at = ? where id = ?",
				previousAccess, expiresAt, id);

		Instant before = Instant.now();
		var response = mockMvc.perform(post(ENTER_PATH).contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\":\"" + token + "\"}"))
				.andExpect(status().isNoContent())
				.andReturn().getResponse();

		assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).hasSize(1);
		String cookie = response.getHeader(HttpHeaders.SET_COOKIE);
		assertThat(cookie).startsWith("invitation=" + token + ";")
				.contains("Path=/api", "Secure", "HttpOnly", "SameSite=Lax")
				.doesNotContain("Domain=");
		long maxAge = Long.parseLong(cookie.split("Max-Age=")[1].split(";", 2)[0]);
		assertThat(maxAge).isBetween(1L, Duration.between(before, expiresAt.toInstant()).toSeconds());
		OffsetDateTime lastAccess = jdbc.queryForObject(
				"select last_accessed_at from invitations where id = ?", OffsetDateTime.class, id);
		assertThat(lastAccess.getOffset()).isEqualTo(ZoneOffset.UTC);
		assertThat(lastAccess.toInstant()).isBetween(before, Instant.now());
	}

	@Test
	void rejectsInvalidTokensEvenWithAnExistingCookie() throws Exception {
		Instant before = Instant.now();
		String token = createInvitation("Expired application");
		UUID id = assertPersisted(token, "Expired application", before, Instant.now());
		jdbc.update("update invitations set expires_at = ? where id = ?",
				OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1), id);
		String activeToken = createInvitation("Existing cookie");
		String[] denied = {"", "{}", "{\"token\":\"malformed\"}",
				"{\"token\":\"" + "A".repeat(43) + "\"}", "{\"token\":\"" + token + "\"}"};

		for (String request : denied) {
			var response = mockMvc.perform(post(ENTER_PATH)
					.cookie(new Cookie("invitation", activeToken))
					.contentType(MediaType.APPLICATION_JSON).content(request))
					.andExpect(status().isUnauthorized())
					.andExpect(jsonPath("$.message").value("Invitation is invalid or expired"))
					.andReturn().getResponse();
			assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).isEmpty();
		}
		assertThat(jdbc.queryForObject("select last_accessed_at from invitations where id = ?",
				OffsetDateTime.class, id)).isNull();
	}

	@Test
	void loadsPricingPlansWithTheIssuedCookie() throws Exception {
		mockMvc.perform(get(PRICING_PLANS_PATH)).andExpect(status().isUnauthorized());
		mockMvc.perform(get(PRICING_PLANS_PATH).cookie(new Cookie("invitation", "invalid")))
				.andExpect(status().isUnauthorized());

		String token = createInvitation("Pricing plan visitor");
		var response = mockMvc.perform(post(ENTER_PATH)
				.header(HttpHeaders.ORIGIN, "http://localhost:5173")
				.contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + token + "\"}"))
				.andExpect(status().isNoContent())
				.andReturn().getResponse();
		assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS))
				.isEqualTo("true");

		mockMvc.perform(get(PRICING_PLANS_PATH).cookie(response.getCookie("invitation"))
				.header(HttpHeaders.ORIGIN, "http://localhost:5173"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$").isArray())
				.andExpect(result -> assertThat(result.getResponse()
						.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS)).isEqualTo("true"));
	}

	@Test
	void requiresAnInvitationCookieOnRoutesWithoutAnException() throws Exception {
		mockMvc.perform(get(BRANCHES_PATH))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.message").value("Unauthorized"));
		mockMvc.perform(post(BRANCHES_PATH).contentType(MediaType.APPLICATION_JSON)
				.content("{}"))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(get(BRANCHES_PATH).header(HttpHeaders.AUTHORIZATION, AUTHORIZATION))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/v1/unmapped")).andExpect(status().isUnauthorized());

		var cookie = invitationCookie("Default protection");
		mockMvc.perform(get(BRANCHES_PATH).cookie(cookie)).andExpect(status().isOk());
		mockMvc.perform(get("/api/v1/unmapped").cookie(cookie)).andExpect(status().isNotFound());
		mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
	}

	@Test
	void rejectsMalformedUnknownAndExpiredCookiesOnReadsAndWrites() throws Exception {
		Instant before = Instant.now();
		String token = createInvitation("Expiring visitor");
		UUID id = assertPersisted(token, "Expiring visitor", before, Instant.now());
		mockMvc.perform(get(BRANCHES_PATH).cookie(new Cookie("invitation", token)))
				.andExpect(status().isOk());
		jdbc.update("update invitations set expires_at = ? where id = ?",
				OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1), id);

		for (String denied : new String[] {"malformed", "A".repeat(43), token}) {
			var cookie = new Cookie("invitation", denied);
			mockMvc.perform(get(BRANCHES_PATH).cookie(cookie)).andExpect(status().isUnauthorized());
			mockMvc.perform(post(BRANCHES_PATH).cookie(cookie)
					.contentType(MediaType.APPLICATION_JSON).content("{}"))
					.andExpect(status().isUnauthorized());
		}
	}

	@Test
	void sharesBranchMutationsBetweenInvitedVisitors() throws Exception {
		var editor = invitationCookie("Branch editor");
		var reader = invitationCookie("Branch reader");
		String created = mockMvc.perform(post(BRANCHES_PATH).cookie(editor)
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"branchCode":"AUTHBRANCH03","branchName":"Shared branch",
						 "state":"TX","zipCode":"73301","updatedBy":"Test"}
						"""))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		Number id = JsonPath.read(created, "$.id");

		try {
			mockMvc.perform(get(BRANCHES_PATH).cookie(reader))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$[?(@.branch == 'AUTHBRANCH03 - Shared branch')]").isNotEmpty());
		} finally {
			mockMvc.perform(delete(BRANCHES_PATH + "/{id}", id).cookie(reader))
					.andExpect(status().isNoContent());
		}
	}

	@Test
	void requiresReference() throws Exception {
		for (String invalid : new String[] {"{}", "{\"reference\":\" \"}"}) {
			mockMvc.perform(post(PATH).header(HttpHeaders.AUTHORIZATION, AUTHORIZATION)
					.contentType(MediaType.APPLICATION_JSON).content(invalid))
					.andExpect(status().isBadRequest());
		}
	}

	@Test
	void rejectsMissingAndIncorrectOwnerKeysAndRecruiterCookies() throws Exception {
		mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(REQUEST))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(post(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer wrong-key")
				.contentType(MediaType.APPLICATION_JSON).content(REQUEST))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(post(LIST_PATH)).andExpect(status().isUnauthorized());
		mockMvc.perform(post(LIST_PATH).header(HttpHeaders.AUTHORIZATION, "Bearer wrong-key"))
				.andExpect(status().isUnauthorized());
		var visitor = invitationCookie("Visitor without owner access");
		for (String path : new String[] {
				PATH, LIST_PATH, InvitationsApi.PATH_DELETE_INVITATION}) {
			mockMvc.perform(post(path).cookie(visitor)
					.contentType(MediaType.APPLICATION_JSON).content(REQUEST))
					.andExpect(status().isUnauthorized());
		}
	}

	@Test
	void listsInvitationMetadataWithUtcExpirationAndLatestAccess() throws Exception {
		Instant beforeCreation = Instant.now();
		String neverToken = createInvitation("Listed invitation awaiting a visit");
		String accessedToken = createInvitation("Listed invitation with a visit");
		Instant afterCreation = Instant.now();
		mockMvc.perform(post(ENTER_PATH).contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\":\"" + accessedToken + "\"}"))
				.andExpect(status().isNoContent());

		String response = mockMvc.perform(post(LIST_PATH).header(HttpHeaders.AUTHORIZATION,
				AUTHORIZATION)).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		assertThat(response).doesNotContain(neverToken, accessedToken, "tokenHash", "\"url\"",
				"https://dashboard.example.test");
		assertThat(new ObjectMapper().readTree(response))
				.filteredOn(item -> item.path("reference").asText().startsWith("Listed invitation "))
				.allSatisfy(item -> {
					assertThat(item.size()).isEqualTo(5);
					assertThat(UUID.fromString(item.path("id").asText())).isNotNull();
					assertThat(item.path("revoked").isBoolean()).isTrue();
					var expiresAt = OffsetDateTime.parse(item.path("expiresAt").asText());
					assertThat(expiresAt.getOffset()).isEqualTo(ZoneOffset.UTC);
					assertThat(expiresAt.toInstant()).isBetween(
							beforeCreation.plus(90, ChronoUnit.DAYS),
							afterCreation.plus(90, ChronoUnit.DAYS));
				})
				.satisfiesExactlyInAnyOrder(never -> {
					assertThat(never.path("reference").asText())
							.isEqualTo("Listed invitation awaiting a visit");
					assertThat(never.path("lastAccessedAt").isNull()).isTrue();
				}, accessed -> {
					assertThat(accessed.path("reference").asText())
							.isEqualTo("Listed invitation with a visit");
					var lastAccess = OffsetDateTime.parse(accessed.path("lastAccessedAt").asText());
					assertThat(lastAccess.getOffset()).isEqualTo(ZoneOffset.UTC);
					assertThat(lastAccess.toInstant()).isBetween(afterCreation, Instant.now());
				});
	}

	@Test
	void deletesOnlyTheSelectedInvitationAndRejectsItsLinkAndCookie() throws Exception {
		Instant before = Instant.now();
		String reference = "Example company - first application";
		String token = createInvitation(reference);
		UUID id = assertPersisted(token, reference, before, Instant.now());
		String otherToken = createInvitation("Example company - second application");
		String enterRequest = "{\"token\":\"" + token + "\"}";
		var entered = mockMvc.perform(post(ENTER_PATH).contentType(MediaType.APPLICATION_JSON)
				.content(enterRequest)).andExpect(status().isNoContent()).andReturn();
		Cookie cookie = entered.getResponse().getCookie("invitation");
		assertThat(cookie).isNotNull();
		mockMvc.perform(get(BRANCHES_PATH).cookie(cookie)).andExpect(status().isOk());

		String path = InvitationsApi.PATH_DELETE_INVITATION;
		String request = "{\"id\":\"" + id + "\"}";
		mockMvc.perform(post(path).cookie(cookie).contentType(MediaType.APPLICATION_JSON)
				.content(request)).andExpect(status().isUnauthorized());
		mockMvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, "Bearer wrong-key")
				.contentType(MediaType.APPLICATION_JSON).content(request))
				.andExpect(status().isUnauthorized());
		assertThat(jdbc.queryForObject("select count(*) from invitations where id = ?",
				Integer.class, id)).isEqualTo(1);

		mockMvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, AUTHORIZATION)
				.contentType(MediaType.APPLICATION_JSON).content(request))
				.andExpect(status().isNoContent());
		assertThat(jdbc.queryForObject("select count(*) from invitations where id = ?",
				Integer.class, id)).isZero();
		mockMvc.perform(post(LIST_PATH).header(HttpHeaders.AUTHORIZATION, AUTHORIZATION))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[?(@.id == '" + id + "')]").isEmpty())
				.andExpect(jsonPath("$[?(@.reference == 'Example company - second application')]")
						.isNotEmpty());
		mockMvc.perform(post(ENTER_PATH).contentType(MediaType.APPLICATION_JSON)
				.content(enterRequest)).andExpect(status().isUnauthorized());
		mockMvc.perform(get(BRANCHES_PATH).cookie(cookie))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(get(BRANCHES_PATH).cookie(new Cookie("invitation", otherToken)))
				.andExpect(status().isOk());
		mockMvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, AUTHORIZATION)
				.contentType(MediaType.APPLICATION_JSON).content(request))
				.andExpect(status().isNotFound());
	}

	@Test
	void includesTheOwnerEndpointInGeneratedApiDocumentation() throws Exception {
		mockMvc.perform(get("/v3/api-docs"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.paths['" + PATH + "']").exists());
	}

	@Test
	void documentsInvitationOperationsInTheServedContract() throws Exception {
		String response = mockMvc.perform(get("/openapi.yaml"))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		var contract = new ObjectMapper(new YAMLFactory()).readTree(response);
		assertThat(contract.path("security").get(0).has("InvitationCookie")).isTrue();
		var paths = contract.path("paths");
		assertThat(paths.path(BRANCHES_PATH).path("post").path("responses").path("401")
				.path("$ref").asText()).isEqualTo("#/components/responses/InvitationUnauthorized");
		for (String operation : new String[] {"create", "list", "delete", "enter"}) {
			assertThat(paths.path("/api/v1/invitations/" + operation).has("post")).isTrue();
		}
		assertThat(paths.path(PATH).path("post").path("security").get(0).has("OwnerApiKey"))
				.isTrue();
	}

	private Cookie invitationCookie(String reference) throws Exception {
		return new Cookie("invitation", createInvitation(reference));
	}

	private String createInvitation(String reference) throws Exception {
		String response = mockMvc.perform(post(PATH).header(HttpHeaders.AUTHORIZATION, AUTHORIZATION)
				.contentType(MediaType.APPLICATION_JSON)
				.content(REQUEST.replace("Example application 1", reference)))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		URI url = URI.create(JsonPath.<String>read(response, "$.url"));
		assertThat(url.getScheme()).isEqualTo("https");
		assertThat(url.getHost()).isEqualTo("dashboard.example.test");
		String token = url.getRawQuery().substring("invitation=".length());
		assertThat(Base64.getUrlDecoder().decode(token)).hasSize(32);
		return token;
	}

	private UUID assertPersisted(String token, String reference, Instant before, Instant after)
			throws Exception {
		String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
				.digest(token.getBytes(StandardCharsets.UTF_8)));
		return jdbc.queryForObject("""
				select * from invitations where token_hash = ?
				""", (result, row) -> {
			assertThat(result.getString("reference")).isEqualTo(reference);
			OffsetDateTime expiresAt = result.getObject("expires_at", OffsetDateTime.class);
			assertThat(expiresAt.getOffset()).isEqualTo(ZoneOffset.UTC);
			assertThat(expiresAt.toInstant())
					.isBetween(before.plus(90, ChronoUnit.DAYS), after.plus(90, ChronoUnit.DAYS));
			assertThat(result.getBoolean("revoked")).isFalse();
			assertThat(result.getObject("last_accessed_at")).isNull();
			return result.getObject("id", UUID.class);
		}, hash);
	}
}
