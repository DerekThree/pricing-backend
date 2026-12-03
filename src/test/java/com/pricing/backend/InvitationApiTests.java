package com.pricing.backend;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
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
		mockMvc.perform(post(PATH).cookie(new Cookie("invitation", "recruiter-token"))
				.contentType(MediaType.APPLICATION_JSON).content(REQUEST))
				.andExpect(status().isUnauthorized());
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
		for (String operation : new String[] {"create", "list", "delete", "enter"}) {
			assertThat(contract.path("paths").path("/api/v1/invitations/" + operation)
					.has("post")).isTrue();
		}
		assertThat(contract.path("paths").path(PATH).path("post").path("security")
				.get(0).has("OwnerApiKey")).isTrue();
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
