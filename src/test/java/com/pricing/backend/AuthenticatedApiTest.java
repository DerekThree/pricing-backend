package com.pricing.backend;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import com.pricing.invitation.InvitationAuthentication;
import jakarta.servlet.http.Cookie;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest
@AutoConfigureMockMvc
@Import(AuthenticatedApiTest.InvitationFixture.class)
@interface AuthenticatedApiTest {

	@TestConfiguration(proxyBeanMethods = false)
	class InvitationFixture {

		@Bean
		MockMvcBuilderCustomizer invitationRequests(JdbcTemplate jdbc) {
			String token = UUID.randomUUID() + "fixture";
			jdbc.update("""
					insert into invitations (id, reference, token_hash, expires_at, revoked)
					values (?, ?, ?, ?, false)
					""", UUID.randomUUID(), "Authenticated API test",
					InvitationAuthentication.hashToken(token), OffsetDateTime.now(ZoneOffset.UTC).plusDays(1));
			var cookie = new Cookie(InvitationAuthentication.COOKIE_NAME, token);
			return builder -> builder.defaultRequest(get("/").cookie(cookie));
		}
	}
}
